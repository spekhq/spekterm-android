package com.spekterm.android.service

/**
 * Whether the default network becoming [newDefault] ends the connection in use (`desktop-connection`, "Reconnect with
 * backoff"; `hotspot-scan` D5): a connection made on another default network dies with it, but one over the phone's
 * hotspot ([overHotspot]) does not go through the default network at all. [connected] is the default network at the
 * connection's round, `null` when none was known. Generic, so it is tested without `android.net.Network`.
 */
fun <N> cancelsOnDefaultChange(connected: N?, overHotspot: Boolean, newDefault: N): Boolean =
    !overHotspot && connected != null && connected != newDefault
