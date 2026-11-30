package com.spekterm.android.store

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.util.AtomicFile
import com.spekterm.android.net.Frames
import com.spekterm.android.net.Position
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import java.io.IOException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

/** The Keystore or the file could not be read right now; not the same as "not paired". */
class StoreUnavailableException(cause: Throwable) : IOException("the pairing store is unavailable", cause)

/** The one paired desktop (`device-pairing`). */
@Serializable
data class Pairing(
    val desktopName: String,
    val addresses: List<String>,
    val port: Int,
    val fingerprint: String,
    val deviceId: String,
    val deviceSecret: String,
    /** The address that last authenticated; tried first (design D6). */
    val lastAddress: String? = null,
    /**
     * The latest list the desktop sent (`pair`, `hello`, `addresses.changed`), kept beside the link's [addresses],
     * never replacing them (`addresses-and-mid-turn-replies` D1). Empty when the desktop never sent one.
     */
    val latestAddresses: List<String> = emptyList(),
    /**
     * The single grant stored before `relay-failover`; read only so such a file still decodes, and turned into [relays]
     * by [migrated], which [CredentialStore.load] applies, so nothing else ever sees it.
     */
    val relay: RelayGrant? = null,
    /**
     * The relay grants the desktop gave this phone, one per team server, in the desktop's order (`relay-failover` D1).
     * Replaced as a whole by each `hello` answer and `relay.changed`.
     */
    val relays: List<RelayGrant> = emptyList(),
) {
    override fun toString(): String =
        "Pairing(desktopName=$desktopName, addresses=$addresses, port=$port, deviceId=$deviceId, deviceSecret=<redacted>, " +
            "lastAddress=$lastAddress, latestAddresses=$latestAddresses, relays=${relays.map { it.host }})"

    /** A pairing stored with a single grant, as a list of that one (`relay-failover` D1); the legacy field dropped. */
    fun migrated(): Pairing = when {
        relay == null -> this
        relays.isEmpty() -> copy(relay = null, relays = listOf(relay))
        else -> copy(relay = null)
    }

    /** With the desktop's current grants; empty when it holds none for this phone. */
    fun withRelays(grants: List<RelayGrant>): Pairing = copy(relays = grants)

    /** Without [grant], if it is still listed: the desktop may have replaced it meanwhile (`relay-failover` D5). */
    fun withoutRelay(grant: RelayGrant): Pairing = if (grant in relays) copy(relays = relays - grant) else this

    /**
     * Last-good first while the desktop still lists it (or has sent no list), then the desktop's latest list, then
     * the link's, then last-good if not placed yet; each address once (D2).
     */
    fun addressOrder(): List<String> {
        val last = lastAddress
        val lastFirst = last != null && (latestAddresses.isEmpty() || last in latestAddresses)
        return (listOfNotNull(last.takeIf { lastFirst }) + latestAddresses + addresses + listOfNotNull(last)).distinct()
    }

    /** With the desktop's latest list; `null` (an answer or event without one) keeps the stored list. */
    fun withLatest(list: List<String>?): Pairing = if (list == null) this else copy(latestAddresses = list)

    /** Authenticated at [address], the `hello` answer carrying [list]. */
    fun authenticated(address: String, list: List<String>?): Pairing = copy(lastAddress = address).withLatest(list)
}

/**
 * A relay grant (`phone-relay` D5): the team server's address [url] (`wss://host[:port]`, no path), its certificate
 * fingerprint [fp] when the desktop's membership is pinned, the grant's id and its [secret]. Kept, encrypted, with the
 * pairing; the secret never leaves it except in `relay.open`.
 */
@Serializable
data class RelayGrant(val url: String, val fp: String? = null, val grant: String, val secret: String) {
    /** The team server's host, for the status screen and the log. */
    val host: String get() = url.removePrefix("wss://").substringBefore('/').let { hostPort ->
        if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
    }

    /** The port, written out (443 when the URL has none). */
    val port: Int get() = url.removePrefix("wss://").let { hostPort ->
        val afterHost = if (hostPort.startsWith("[")) hostPort.substringAfter(']') else hostPort.substringAfter(':', "")
        afterHost.removePrefix(":").toIntOrNull() ?: 443
    }

    /** The URL with an explicit default port dropped, for telling two grants' servers apart (`relay-failover` D2). */
    val server: String get() = if (url.endsWith(":443")) url.removeSuffix(":443") else url

    override fun toString(): String = "RelayGrant(url=$url, fp=$fp, grant=$grant, secret=<redacted>)"

    companion object {
        /**
         * Each grant's name for the status screen and the log (`relay-failover` D7): its host, plus `:port` (443 written
         * out) when another of [grants] has the same host. Keyed by URL.
         */
        fun displayNames(grants: List<RelayGrant>): Map<String, String> {
            val hosts = grants.groupingBy { it.host }.eachCount()
            return grants.associate { it.url to if ((hosts[it.host] ?: 0) > 1) "${it.host}:${it.port}" else it.host }
        }
    }
}

/**
 * The pairing, encrypted with an AES-256-GCM key that never leaves Android Keystore (design D3), in
 * `noBackupFilesDir`. The key requires no user authentication and no unlocked device: the service reads it
 * while the phone is locked.
 */
class CredentialStore(context: Context, private val onChange: () -> Unit = {}) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "pairing.bin"))

    /**
     * The pairing, or `null` when there is none: no file, no key, or a file the key cannot open (a key lost with
     * a restore, a corrupt file). Any other failure — a Keystore that is momentarily unavailable — throws
     * [StoreUnavailableException], so a transient error is never mistaken for "not paired".
     */
    @Synchronized
    fun load(): Pairing? {
        if (!file.baseFile.exists()) return null
        try {
            val key = existingKey() ?: return null
            val bytes = file.readFully()
            val ivSize = bytes.firstOrNull()?.toInt() ?: return null
            if (ivSize <= 0 || bytes.size <= 1 + ivSize) return null
            val iv = bytes.copyOfRange(1, 1 + ivSize)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(bytes, 1 + ivSize, bytes.size - 1 - ivSize).decodeToString()
            return Frames.json.decodeFromString(Pairing.serializer(), plain).migrated()
        } catch (_: AEADBadTagException) {
            return null
        } catch (_: KeyPermanentlyInvalidatedException) {
            return null
        } catch (_: UnrecoverableKeyException) {
            return null
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (e: Exception) {
            throw StoreUnavailableException(e)
        }
    }

    /**
     * Rewrites the pairing only if it is still the one with [deviceId]: a service that is stopping must never
     * overwrite a pairing that replaced its own, nor bring back one the user removed. Writes only a change, and
     * returns whether it wrote.
     */
    @Synchronized
    fun updateIf(deviceId: String, change: (Pairing) -> Pairing): Boolean {
        val current = load() ?: return false
        if (current.deviceId != deviceId) return false
        val next = change(current)
        if (next == current) return false
        save(next)
        return true
    }

    /** Deletes the pairing only if it is still the one with [deviceId]. Returns whether it did. */
    @Synchronized
    fun deleteIf(deviceId: String): Boolean {
        val current = try {
            load()
        } catch (_: StoreUnavailableException) {
            null
        }
        if (current?.deviceId != deviceId) return false
        delete()
        return true
    }

    @Synchronized
    fun save(pairing: Pairing) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val sealed = cipher.doFinal(Frames.json.encodeToString(Pairing.serializer(), pairing).encodeToByteArray())
        val out = file.startWrite()
        try {
            out.write(byteArrayOf(iv.size.toByte()))
            out.write(iv)
            out.write(sealed)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        onChange()
    }

    @Synchronized
    fun delete() {
        file.delete()
        onChange()
    }

    private fun existingKey(): SecretKey? =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "pairing"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** A small JSON file written atomically. Not secret. */
private class JsonFile<T>(private val file: AtomicFile, private val serializer: kotlinx.serialization.KSerializer<T>) {
    fun read(): T? = try {
        if (file.baseFile.exists()) Frames.json.decodeFromString(serializer, file.readFully().decodeToString()) else null
    } catch (_: Exception) {
        null
    }

    fun write(value: T) {
        val out = file.startWrite()
        try {
            out.write(Frames.json.encodeToString(serializer, value).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun delete() = file.delete()
}

@Serializable
private data class StoredPosition(val deviceId: String, val position: Position)

/**
 * The position of the last attention event handled (`attention-notifications`), bound to the pairing it belongs
 * to: a position written late by a service of an older pairing is never read as the new pairing's.
 */
class PositionStore(context: Context) {
    private val file = JsonFile(AtomicFile(File(context.noBackupFilesDir, "position.json")), StoredPosition.serializer())

    @Synchronized fun load(deviceId: String): Position? = file.read()?.takeIf { it.deviceId == deviceId }?.position
    @Synchronized fun save(deviceId: String, position: Position) = file.write(StoredPosition(deviceId, position))
    @Synchronized fun delete() = file.delete()
}

@Serializable
private data class StoredCollapsed(val deviceId: String, val keys: List<String>)

/**
 * The session list's collapsed groups (`session-list`, design D3), bound to the pairing like positions; keys of
 * folders that went away are kept, so a folder that comes back is still collapsed.
 */
class CollapsedStore(context: Context) {
    private val file = JsonFile(AtomicFile(File(context.noBackupFilesDir, "collapsed.json")), StoredCollapsed.serializer())

    @Synchronized fun load(deviceId: String): Set<String> = file.read()?.takeIf { it.deviceId == deviceId }?.keys?.toSet() ?: emptySet()
    @Synchronized fun save(deviceId: String, keys: Set<String>) = file.write(StoredCollapsed(deviceId, keys.sorted()))
    @Synchronized fun delete() = file.delete()
}

/**
 * States the app announces with a notification, kept on disk so the status screen shows them even when the
 * notification permission is denied or the process ended (design D5), and whether the user paused.
 */
@Serializable
data class Announcements(
    val paused: Boolean = false,
    val pairAgain: Boolean = false,
    val identityChanged: Boolean = false,
    val connectionStopped: Boolean = false,
    /** `UPDATE_APP`, `UPDATE_DESKTOP` or `UNKNOWN` when the versions do not overlap; null otherwise. */
    val unsupported: String? = null,
)

class AnnouncementStore(context: Context, private val onChange: () -> Unit = {}) {
    private val file = JsonFile(AtomicFile(File(context.noBackupFilesDir, "announcements.json")), Announcements.serializer())

    @Synchronized fun load(): Announcements = file.read() ?: Announcements()

    @Synchronized fun update(change: (Announcements) -> Announcements): Announcements {
        val next = change(load())
        file.write(next)
        onChange()
        return next
    }
}

/** Light or dark: as the phone is set, or fixed by the user (`app-appearance`, `ui-polish` D13). */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

@Serializable
private data class StoredTheme(val choice: String)

/** The app's appearance choice; the app's setting, not the pairing's, so nothing that ends a pairing deletes it. */
class ThemeStore(context: Context) {
    private val file = JsonFile(AtomicFile(File(context.noBackupFilesDir, "theme.json")), StoredTheme.serializer())

    /** [ThemeChoice.SYSTEM] when nothing, something unreadable, or a value this version does not know is stored. */
    @Synchronized fun load(): ThemeChoice = file.read()?.let { stored -> ThemeChoice.entries.firstOrNull { it.name == stored.choice } } ?: ThemeChoice.SYSTEM
    @Synchronized fun save(choice: ThemeChoice) = file.write(StoredTheme(choice.name))
    @Synchronized fun delete() = file.delete()
}

/**
 * The phone's quick replies (`quick-replies` D2): an app setting, kept across unpairing. The rules are
 * [com.spekterm.android.desktop.QuickReplies]'; this only keeps the file.
 */
class QuickReplyStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "quick-replies.json"))

    /** `null` when not set: nothing, something unreadable, or a list breaking a rule is stored. */
    @Synchronized fun load(): List<String>? = try {
        if (file.baseFile.exists()) com.spekterm.android.desktop.QuickReplies.parse(file.readFully().decodeToString()) else null
    } catch (_: Exception) {
        null
    }

    /** Writes exactly [list] (`[]` too), trimmed. */
    @Synchronized fun save(list: List<String>) {
        val out = file.startWrite()
        try {
            out.write(com.spekterm.android.desktop.QuickReplies.encode(list).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Back to the defaults. */
    @Synchronized fun reset() = file.delete()
}
