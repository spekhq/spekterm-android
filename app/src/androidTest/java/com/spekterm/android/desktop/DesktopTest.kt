package com.spekterm.android.desktop

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spekterm.android.net.BackgroundTask
import com.spekterm.android.net.Fixture
import com.spekterm.android.net.Frames
import com.spekterm.android.net.Operations
import com.spekterm.android.net.RemoteClient
import com.spekterm.android.net.RemoteConnection
import com.spekterm.android.net.WaitState
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** `Desktop` over a real pinned connection to a scripted desktop on loopback (design D9). */
@RunWith(AndroidJUnit4::class)
class DesktopTest {
    private val server = Fixture.server()
    private val pump = CoroutineScope(Dispatchers.IO + Job())

    /** A desktop whose answers the test scripts per method; records every request. */
    private class Scripted : WebSocketListener() {
        data class Req(val id: Long, val method: String, val params: JsonObject)

        @Volatile var socket: WebSocket? = null
        val requests = CopyOnWriteArrayList<Req>()
        var handle: (Req, WebSocket) -> Unit = { req, ws -> ws.send(ok(req.id, "{}")) }

        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            socket = webSocket
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = Frames.json.parseToJsonElement(text).jsonObject
            val req = Req((frame["id"] as JsonPrimitive).content.toLong(), (frame["m"] as JsonPrimitive).content, frame["p"]!!.jsonObject)
            requests += req
            handle(req, webSocket)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        fun response(): MockResponse = MockResponse.Builder().webSocketUpgrade(this).build()

        fun count(method: String) = requests.count { it.method == method }
    }

    companion object {
        fun ok(id: Long, result: String) = """{"t":"res","id":$id,"ok":true,"r":$result}"""
        fun err(id: Long, code: String) = """{"t":"res","id":$id,"ok":false,"e":{"code":"$code","message":"m"}}"""
        fun evt(kind: String, data: String) = """{"t":"evt","k":"$kind","d":$data}"""
        fun list(running: Boolean = true, window: Boolean = true, present: Boolean = true): String {
            val sessions = if (present && window) """[{"id":"s1","folderId":null,"target":"claude","label":"A","running":$running,"wait":"ready"}]""" else "[]"
            return """{"window":$window,"folders":[],"sessions":$sessions}"""
        }
        fun user(uuid: String, text: String) = """{"kind":"user","uuid":"$uuid","at":1,"text":"$text","meta":false}"""
        fun update(vararg entries: String, reset: Boolean) =
            evt("conversation.update", """{"sessionId":"s1","status":"ok","events":[${entries.joinToString(",")}],"truncated":false,"reset":$reset}""")
        fun wait(state: String) = evt("conversation.wait", """{"sessionId":"s1","state":"$state","pending":null}""")
    }

    @Before fun start() = runBlocking {
        Desktop.resetForTest()
        server.start()
    }

    @After fun stop() {
        pump.cancel()
        server.close()
    }

    /** Connects to the scripted desktop and feeds Desktop as the service does. */
    private suspend fun connect(desktop: Scripted, operations: Set<String> = emptySet()): RemoteConnection {
        server.enqueue(desktop.response())
        val connection = (RemoteClient.open("127.0.0.1", server.port, Fixture.fingerprint) as RemoteClient.OpenResult.Open).connection
        Desktop.attach(connection, operations)
        pump.launch {
            for (event in connection.events) Desktop.onEvent(connection, event)
            Desktop.detach(connection)
        }
        return connection
    }

    private suspend fun until(predicate: (Conversation) -> Boolean): Conversation =
        withTimeout(5_000) { Desktop.conversation.first { it != null && predicate(it) }!! }

    private fun Scripted.standard(onWatch: (Scripted.Req, WebSocket) -> Unit = { req, ws -> ws.send(wait("ready")); ws.send(update(user("u1", "hi"), reset = true)); ws.send(ok(req.id, """{"sessionId":"s1"}""")) }) {
        handle = { req, ws ->
            when (req.method) {
                "sessions.list" -> ws.send(ok(req.id, list()))
                "conversation.watch" -> onWatch(req, ws)
                else -> ws.send(ok(req.id, "{}"))
            }
        }
    }

    @Test
    fun eventsSentBeforeTheWatchAnswerAreApplied() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        val c = until { it.watch == Watch.Watching && it.entries.isNotEmpty() }
        assertEquals(WaitState.READY, c.wait)
        assertEquals(listOf("u1"), c.entries.map { it.uuid })
    }

    @Test
    fun aDraftOutlivesOpeningAnotherSession() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        Desktop.setDraft("s1", "half a reply")
        until { it.draft == "half a reply" }
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o1")
        assertEquals("", until { it.sessionId == "s2" }.draft)
        Desktop.focus("o3", "s1")
        Desktop.unfocus("o2")
        assertEquals("half a reply", until { it.sessionId == "s1" }.draft)
    }

    @Test
    fun usageAndSkillsBeforeTheWatchAnswerAreHeldAndOtherSessionsIgnored() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard { req, ws ->
                ws.send(evt("conversation.status", """{"sessionId":"s1","model":"Opus 5.5"}"""))
                ws.send(evt("conversation.skills", """{"sessionId":"s1","skills":[{"name":"simplify","description":null}]}"""))
                ws.send(evt("conversation.status", """{"sessionId":"s2","model":"Other"}"""))
                ws.send(evt("conversation.skills", """{"sessionId":"s2","skills":null}"""))
                ws.send(wait("ready"))
                ws.send(update(user("u1", "hi"), reset = true))
                ws.send(ok(req.id, """{"sessionId":"s1"}"""))
            }
        }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.entries.isNotEmpty() }
        delay(300)
        val c = Desktop.conversation.value!!
        assertEquals("Opus 5.5", c.usage?.model)
        assertEquals(Skills.Known(listOf(com.spekterm.android.net.Skill("simplify"))), c.skills)
    }

    @Test
    fun aReWatchAfterAReconnectStartsWithoutUsageOrSkills() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard { req, ws ->
                ws.send(evt("conversation.status", """{"sessionId":"s1","model":"Opus 5.5"}"""))
                ws.send(evt("conversation.skills", """{"sessionId":"s1","skills":null}"""))
                ws.send(wait("ready"))
                ws.send(ok(req.id, """{"sessionId":"s1"}"""))
            }
        }
        val connection = connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.skills == Skills.Unknown && it.usage != null }
        connection.cancel()
        until { it.phase == Phase.DISCONNECTED && it.usage == null && it.skills == null }
        val again = Scripted().apply { standard { req, ws -> ws.send(wait("ready")); ws.send(ok(req.id, """{"sessionId":"s1"}""")) } }
        connect(again)
        val c = until { it.watch == Watch.Watching }
        delay(300)
        assertNull(Desktop.conversation.value!!.usage)
        assertNull(c.skills)
    }

    @Test
    fun anOldUpdateRedeliveringHeldEntriesShowsNoDuplicates() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.entries.isNotEmpty() }
        desktop.socket!!.send(update(user("u1", "hi"), user("u2", "more"), reset = false))
        val c = until { it.entries.size >= 2 }
        delay(300)
        assertEquals(listOf("u1", "u2"), Desktop.conversation.value!!.entries.map { it.uuid })
        assertEquals(c.entries.size, Desktop.conversation.value!!.entries.size)
    }

    @Test
    fun aListBeforeTheWatchAnswerSendsNoSecondWatch() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard { req, ws ->
                ws.send(evt("sessions.changed", list()))
                ws.send(wait("busy"))
                Thread.sleep(300)
                ws.send(ok(req.id, """{"sessionId":"s1"}"""))
            }
        }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        delay(300)
        assertEquals(1, desktop.count("conversation.watch"))
    }

    @Test
    fun aReconnectAppliesTheNewListAndResumesFromTheLastEntry() = runBlocking<Unit> {
        val first = Scripted().apply { standard() }
        val connection = connect(first)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.entries.isNotEmpty() }
        connection.cancel()
        until { it.phase == Phase.DISCONNECTED }
        val second = Scripted().apply {
            standard { req, ws ->
                ws.send(wait("ready"))
                ws.send(update(user("u2", "new"), reset = false))
                ws.send(ok(req.id, """{"sessionId":"s1"}"""))
            }
        }
        connect(second)
        val c = until { it.watch == Watch.Watching && it.entries.size == 2 }
        assertEquals("u1", (second.requests.first { it.method == "conversation.watch" }.params["afterUuid"] as JsonPrimitive).content)
        assertEquals(listOf("u1", "u2"), c.entries.map { it.uuid })
        assertTrue(Desktop.sessions.value.current)
    }

    @Test
    fun sendOutcomesReachTheReplyState() = runBlocking<Unit> {
        var answer = """{"outcome":"submitted"}"""
        var error: String? = null
        val desktop = Scripted().apply {
            standard()
            val watchHandle = handle
            handle = { req, ws ->
                if (req.method == "conversation.send") ws.send(error?.let { err(req.id, it) } ?: ok(req.id, answer)) else watchHandle(req, ws)
            }
        }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        assertTrue(Desktop.send("s1", "hello"))
        until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        desktop.socket!!.send(update(user("u9", "hello"), reset = false))
        until { it.replies.isEmpty() }

        answer = """{"outcome":"filled-not-submitted"}"""
        assertTrue(Desktop.send("s1", "typed"))
        until { it.replies.singleOrNull()?.state == Reply.State.NOT_SUBMITTED }

        error = "WAIT_STATE"
        assertTrue(Desktop.send("s1", "refused"))
        val c = until { it.draft == "refused" }
        assertEquals(1, c.replies.size)

        error = "INTERNAL"
        assertTrue(Desktop.send("s1", "unknown"))
        until { it.replies.any { r -> r.state == Reply.State.MAY_NOT_HAVE_BEEN_SENT } }
    }

    @Test
    fun theWindowEndingThenComingBackRewatchesOrShowsDormant() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        desktop.socket!!.send(evt("conversation.ended", """{"sessionId":"s1","reason":"window"}"""))
        desktop.socket!!.send(evt("sessions.changed", list(window = false)))
        until { it.phase == Phase.WINDOW_GONE }
        // The window is back, and the reload stopped the session: dormant, not "no window".
        desktop.socket!!.send(evt("sessions.changed", list(running = false)))
        val dormant = until { it.phase != Phase.WINDOW_GONE }
        assertEquals(Screen.Dormant, Screen.of(true, false, Desktop.sessions.value, dormant, "s1"))
        // Woken on the desktop: watched again.
        desktop.socket!!.send(evt("sessions.changed", list(running = true)))
        until { it.watch == Watch.Watching }
        assertEquals(2, desktop.count("conversation.watch"))
    }

    @Test
    fun aSessionStoppingUnwatchesAndStartingRewatches() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        desktop.socket!!.send(evt("sessions.changed", list(running = false)))
        until { it.watch == Watch.Idle }
        withTimeout(5_000) { while (desktop.count("conversation.unwatch") == 0) delay(20) }
        desktop.socket!!.send(evt("sessions.changed", list(running = true)))
        until { it.watch == Watch.Watching }
        assertEquals(2, desktop.count("conversation.watch"))
    }

    @Test
    fun onlyTheOwnerUnfocusesAndLeavingUnwatches() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("old", "s1")
        Desktop.focus("new", "s1")
        until { it.watch == Watch.Watching }
        Desktop.unfocus("old")
        delay(300)
        assertEquals(0, desktop.count("conversation.unwatch"))
        assertEquals("s1", Desktop.visibleSession)
        Desktop.unfocus("new")
        withTimeout(5_000) { while (desktop.count("conversation.unwatch") == 0) delay(20) }
        assertNull(Desktop.visibleSession)
    }

    @Test
    fun twoScreensOnOneSessionKeepTheWatchWhicheverLeavesFirst() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        Desktop.focus("o2", "s1")
        until { it.watch == Watch.Watching }
        Desktop.unfocus("o2")
        delay(300)
        assertEquals(0, desktop.count("conversation.unwatch"))
        // A back gesture started and cancelled on o1's screen: o2 peeks, then stops.
        Desktop.focus("o2", "s1")
        Desktop.unfocus("o2")
        delay(300)
        assertEquals(0, desktop.count("conversation.unwatch"))
        assertEquals("s1", Desktop.visibleSession)
        Desktop.unfocus("o1")
        withTimeout(5_000) { while (desktop.count("conversation.unwatch") == 0) delay(20) }
        assertNull(Desktop.visibleSession)
    }

    @Test
    fun aScreenThatStopsBeforeTheNextStartsHandsTheWatchOver() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        // As measured on the emulator: the leaving screen stops before the entering one starts.
        Desktop.unfocus("o1")
        delay(100)
        Desktop.focus("o2", "s1")
        delay(Desktop.focusLingerMs + 300)
        assertEquals(0, desktop.count("conversation.unwatch"))
        assertEquals(1, desktop.count("conversation.watch"))
    }

    @Test
    fun anotherSessionIsHeldOnlyOnceTheFirstScreenLeaves() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        Desktop.focus("o2", "s2")
        delay(300)
        assertEquals("s1", Desktop.conversation.value?.sessionId)
        assertEquals("s1", Desktop.visibleSession)
        Desktop.unfocus("o1")
        until { it.sessionId == "s2" }
        assertEquals("s2", Desktop.visibleSession)
    }

    @Test
    fun anEventOfAnEndedConnectionIsIgnored() = runBlocking<Unit> {
        val first = Scripted().apply { standard() }
        val old = connect(first)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        val second = Scripted().apply { standard() }
        connect(second)
        // The old connection's late frame must not change what the new one shows.
        Desktop.onEvent(old, com.spekterm.android.net.ServerFrame.Event("sessions.changed", Frames.json.parseToJsonElement(list(present = false)), seq = 99))
        delay(300)
        assertTrue(Desktop.sessions.value.list!!.sessions.any { it.id == "s1" })
    }

    // ---- Starting a session (`folders-and-new-sessions` design D6–D7) ----

    private fun listWith(id: String, running: Boolean) =
        """{"window":true,"folders":[],"sessions":[{"id":"$id","folderId":null,"target":"claude","label":"N","running":$running}]}"""

    /** A desktop that lists nothing and answers `sessions.create` with [onCreate]. */
    private fun creating(onCreate: (Scripted.Req, WebSocket) -> Unit) = Scripted().apply {
        handle = { req, ws ->
            when (req.method) {
                "sessions.list" -> ws.send(ok(req.id, """{"window":true,"folders":[],"sessions":[]}"""))
                "sessions.create" -> onCreate(req, ws)
                else -> ws.send(ok(req.id, "{}"))
            }
        }
    }

    private suspend fun creationUntil(predicate: (Creation?) -> Boolean): Creation? =
        withTimeout(5_000) { Desktop.creation.first(predicate) }

    @Test
    fun anAnswerThenAListHoldingItRunningOpensIt() = runBlocking<Unit> {
        val desktop = creating { req, ws ->
            ws.send(ok(req.id, """{"sessionId":"n1"}"""))
            pump.launch {
                delay(200)
                ws.send(evt("sessions.changed", listWith("n1", running = true)))
            }
        }
        connect(desktop)
        Desktop.setListOnScreen(true)
        Desktop.create(null, "Global")
        assertEquals(Creation.Opened("n1", "Global", autoOpen = true), creationUntil { it is Creation.Opened })
        val sent = desktop.requests.single { it.method == "sessions.create" }.params
        assertEquals(kotlinx.serialization.json.JsonNull, sent["folderId"])
        assertEquals("claude", (sent["target"] as JsonPrimitive).content)
    }

    @Test
    fun aListBeforeTheAnswerOpensItWithoutWaiting() = runBlocking<Unit> {
        val desktop = creating { req, ws ->
            ws.send(evt("sessions.changed", listWith("n1", running = true)))
            ws.send(ok(req.id, """{"sessionId":"n1"}"""))
        }
        connect(desktop)
        Desktop.createWaitMs = 60_000
        Desktop.create("f1", "alpha")
        assertEquals(Creation.Opened("n1", "alpha", autoOpen = false), creationUntil { it is Creation.Opened })
    }

    @Test
    fun aListedButNotRunningSessionOpensOnlyOnceRunning() = runBlocking<Unit> {
        val desktop = creating { req, ws ->
            ws.send(evt("sessions.changed", listWith("n1", running = false)))
            ws.send(ok(req.id, """{"sessionId":"n1"}"""))
        }
        connect(desktop)
        Desktop.create("f1", "alpha")
        delay(500)
        // Waiting for its list is not a failure.
        assertEquals(Creation.Starting("alpha"), Desktop.creation.value)
        desktop.socket!!.send(evt("sessions.changed", listWith("n1", running = true)))
        assertTrue(creationUntil { it is Creation.Opened } is Creation.Opened)
    }

    @Test
    fun noListInTimeIsUnlisted() = runBlocking<Unit> {
        val desktop = creating { req, ws -> ws.send(ok(req.id, """{"sessionId":"n1"}""")) }
        connect(desktop)
        Desktop.createWaitMs = 500
        Desktop.create("f1", "alpha")
        assertEquals(Creation.Unlisted("alpha"), creationUntil { it is Creation.Unlisted })
    }

    @Test
    fun aDetachWhileWaitingIsUnlisted() = runBlocking<Unit> {
        val desktop = creating { req, ws -> ws.send(ok(req.id, """{"sessionId":"n1"}""")) }
        val connection = connect(desktop)
        Desktop.createWaitMs = 60_000
        Desktop.create("f1", "alpha")
        creationUntil { it is Creation.Starting }
        delay(300)
        connection.cancel()
        assertEquals(Creation.Unlisted("alpha"), creationUntil { it is Creation.Unlisted })
    }

    @Test
    fun aDetachBeforeTheAnswerIsUnknownAndNotRetried() = runBlocking<Unit> {
        val first = creating { _, _ -> }
        val connection = connect(first)
        Desktop.create("f1", "alpha")
        withTimeout(5_000) { while (first.count("sessions.create") == 0) delay(20) }
        connection.cancel()
        assertEquals(Creation.Failed("alpha", Creation.Reason.UNKNOWN), creationUntil { it is Creation.Failed })
        val second = creating { req, ws -> ws.send(ok(req.id, """{"sessionId":"n2"}""")) }
        connect(second)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        delay(500)
        assertEquals(0, second.count("sessions.create"))
    }

    @Test
    fun aSecondCreateWhileStartingSendsNothing() = runBlocking<Unit> {
        val desktop = creating { _, _ -> }
        connect(desktop)
        Desktop.create("f1", "alpha")
        creationUntil { it is Creation.Starting }
        Desktop.create("f2", "beta")
        delay(500)
        assertEquals(1, desktop.count("sessions.create"))
        assertEquals(Creation.Starting("alpha"), Desktop.creation.value)
    }

    @Test
    fun clearingDuringACreateWritesNothingAfterwards() = runBlocking<Unit> {
        var answer: (() -> Unit)? = null
        val desktop = creating { req, ws -> answer = { ws.send(ok(req.id, """{"sessionId":"n1"}""")) } }
        connect(desktop)
        Desktop.create("f1", "alpha")
        withTimeout(5_000) { while (answer == null) delay(20) }
        Desktop.clear()
        delay(300)
        answer!!()
        delay(500)
        assertNull(Desktop.creation.value)
    }

    @Test
    fun theDesktopsRefusalIsShownWithItsReason() = runBlocking<Unit> {
        val desktop = creating { req, ws -> ws.send("""{"t":"res","id":${req.id},"ok":false,"e":{"code":"CREATE_FAILED","message":"folder gone"}}""") }
        connect(desktop)
        Desktop.create("f1", "alpha")
        assertEquals(Creation.Failed("alpha", Creation.Reason.CREATE_FAILED, "folder gone"), creationUntil { it is Creation.Failed })
    }

    // ---- `prompts-attachments-rename` ----

    private val all = setOf(
        Operations.ANSWER, Operations.ATTACH, Operations.RENAME, Operations.HIBERNATE, Operations.CLOSE, Operations.WAKE,
    )

    private fun promptWait(id: String) = evt(
        "conversation.wait",
        """{"sessionId":"s1","state":"awaiting-choice","pending":{"tool":"Bash","arg":"ls"},"prompt":{"id":"$id","kind":"question","answerable":true,"open":1,"questions":[{"question":"q","header":"h","multiSelect":true,"options":[{"label":"a"},{"label":"b"}]}]}}""",
    )

    /** A standard desktop that answers [method] with [answer] (or nothing when it returns null). */
    private fun Scripted.answering(method: String, answer: (Scripted.Req, WebSocket) -> Unit) {
        standard { req, ws ->
            ws.send(promptWait("p1"))
            ws.send(update(user("u1", "hi"), reset = true))
            ws.send(ok(req.id, """{"sessionId":"s1"}"""))
        }
        val base = handle
        handle = { req, ws -> if (req.method == method) answer(req, ws) else base(req, ws) }
    }

    @Test
    fun operationsAreKeptAcrossADetachAndForgottenByClear() = runBlocking<Unit> {
        val connection = connect(Scripted().apply { standard() }, all)
        assertEquals(all, Desktop.operations.value)
        connection.cancel()
        withTimeout(5_000) { Desktop.connected.first { !it } }
        assertEquals(all, Desktop.operations.value)
        Desktop.clear()
        withTimeout(5_000) { Desktop.operations.first { it.isEmpty() } }
    }

    @Test
    fun anAnswerNamesThePromptAndRecordsItsOutcome() = runBlocking<Unit> {
        var reply: (() -> Unit)? = null
        val desktop = Scripted().apply { answering("conversation.answer") { req, ws -> reply = { ws.send(ok(req.id, """{"outcome":"partial"}""")) } } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.prompt?.id == "p1" }
        assertFalse("another prompt id sends nothing", Desktop.answer("s1", "p9", "deny"))
        assertTrue(Desktop.answer("s1", "p1", "answer", listOf(listOf(0, 1))))
        assertFalse("one answer in flight per prompt", Desktop.answer("s1", "p1", "deny"))
        withTimeout(5_000) { while (reply == null) delay(20) }
        val sent = desktop.requests.single { it.method == "conversation.answer" }.params
        assertEquals("p1", (sent["promptId"] as JsonPrimitive).content)
        assertEquals("answer", (sent["decision"] as JsonPrimitive).content)
        assertEquals("[[0,1]]", sent["selections"].toString())
        assertFalse("a plain answer sends no despiteTyped", "despiteTyped" in sent.keys)
        reply!!()
        until { it.answer?.outcome == AnswerOutcome.Partial }
    }

    /** `answer-despite-typed` D6: the flag reaches the frame, and a `sent` despite typing is unchecked. */
    @Test
    fun anAnswerDespiteTypingSendsTheFlagAndASentIsUnchecked() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("conversation.answer") { req, ws -> ws.send(ok(req.id, """{"outcome":"sent"}""")) } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.prompt?.id == "p1" }
        assertTrue(Desktop.answer("s1", "p1", "answer", listOf(listOf(0, 1)), despiteTyped = true))
        until { it.answer?.outcome == AnswerOutcome.Unchecked }
        val sent = desktop.requests.single { it.method == "conversation.answer" }.params
        assertEquals("true", (sent["despiteTyped"] as JsonPrimitive).content)
        assertTrue(Desktop.conversation.value!!.answer!!.despiteTyped)
    }

    @Test
    fun aDetachDuringAnAnswerIsUnknown() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("conversation.answer") { _, _ -> } }
        val connection = connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.prompt?.id == "p1" && it.watch == Watch.Watching }
        assertTrue(Desktop.answer("s1", "p1", "deny"))
        withTimeout(5_000) { while (desktop.count("conversation.answer") == 0) delay(20) }
        connection.cancel()
        until { it.answer?.outcome == AnswerOutcome.Unknown }
    }

    @Test
    fun leavingWhileAnAnswerIsInFlightStillRecordsItsOutcome() = runBlocking<Unit> {
        var reply: (() -> Unit)? = null
        val desktop = Scripted().apply { answering("conversation.answer") { req, ws -> reply = { ws.send(ok(req.id, """{"outcome":"sent"}""")) } } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.prompt?.id == "p1" && it.watch == Watch.Watching }
        assertTrue(Desktop.answer("s1", "p1", "deny"))
        withTimeout(5_000) { while (reply == null) delay(20) }
        Desktop.unfocus("o1")
        until { it.watch == Watch.Idle }
        reply!!()
        until { it.answer?.outcome == AnswerOutcome.Done }
        // Back on screen with a new prompt: it can be answered.
        desktop.handle.let { base -> desktop.handle = { req, ws -> if (req.method == "conversation.watch") { ws.send(promptWait("p2")); ws.send(ok(req.id, """{"sessionId":"s1"}""")) } else base(req, ws) } }
        Desktop.focus("o2", "s1")
        until { it.prompt?.id == "p2" && it.watch == Watch.Watching }
        assertTrue(Desktop.answer("s1", "p2", "deny"))
    }

    // ---- Attachments ----

    private val context get() = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext

    private fun fileOf(bytes: Int): File = File(context.cacheDir, "test-" + System.nanoTime()).apply { writeBytes(ByteArray(bytes) { (it % 251).toByte() }) }

    private fun Scripted.Req.long(key: String) = (params[key] as JsonPrimitive).content.toLong()

    private fun Scripted.Req.decoded() = java.util.Base64.getDecoder().decode((params["data"] as JsonPrimitive).content).size

    /** Answers chunks as a desktop holding upload "a1" would. */
    private fun putOk(req: Scripted.Req): String {
        val received = req.long("offset") + req.decoded()
        return ok(req.id, """{"attachmentId":"a1","received":$received,"complete":${received == req.long("size")}}""")
    }

    private suspend fun attach(file: File, name: String = "a.bin"): Long {
        val id = Desktop.addAttachments("s1", listOf(name)).single()
        Desktop.prepared(id, file, name, file.length(), converted = false)
        return id
    }

    @Test
    fun aFileUploadsInChunksWithTheIdFromTheSecondOn() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("attachments.put") { req, ws -> ws.send(putOk(req)) } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        attach(fileOf(150 * 1024))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        val puts = desktop.requests.filter { it.method == "attachments.put" }
        assertEquals(listOf(0L, 65536L, 131072L), puts.map { it.long("offset") })
        assertEquals(listOf(65536, 65536, 22528), puts.map { it.decoded() })
        assertNull(puts[0].params["attachmentId"])
        assertEquals(listOf("a1", "a1"), puts.drop(1).map { (it.params["attachmentId"] as JsonPrimitive).content })
    }

    @Test
    fun anUploadResumesFromWhereTheDesktopSaysAfterAReconnect() = runBlocking<Unit> {
        var drop = true
        val first = Scripted().apply {
            answering("attachments.put") { req, ws ->
                // Takes the first chunk, then the connection drops before the second is answered.
                if (req.long("offset") == 0L) ws.send(putOk(req)) else if (drop) { drop = false; ws.cancel() }
            }
        }
        connect(first, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        attach(fileOf(150 * 1024))
        until { (it.attachments.single().state as? AttachmentState.Uploading)?.unanswered == 1 }
        val second = Scripted().apply {
            answering("attachments.put") { req, ws ->
                if (req.long("offset") == 65536L) {
                    ws.send("""{"t":"res","id":${req.id},"ok":false,"e":{"code":"BAD_PARAMS","message":"m","detail":{"received":131072}}}""")
                } else {
                    ws.send(putOk(req))
                }
            }
        }
        connect(second, all)
        until { it.attachments.single().state is AttachmentState.Ready }
        assertEquals(listOf(65536L, 131072L), second.requests.filter { it.method == "attachments.put" }.map { it.long("offset") })
    }

    @Test
    fun notFoundMidUploadStartsAgainWithoutAnId() = runBlocking<Unit> {
        var lost = false
        val desktop = Scripted().apply {
            answering("attachments.put") { req, ws ->
                if (req.long("offset") == 65536L && !lost) {
                    lost = true
                    ws.send(err(req.id, "NOT_FOUND"))
                } else {
                    ws.send(putOk(req))
                }
            }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        attach(fileOf(150 * 1024))
        until { it.attachments.single().state is AttachmentState.Ready }
        val puts = desktop.requests.filter { it.method == "attachments.put" }
        assertEquals(listOf(0L, 65536L, 0L, 65536L, 131072L), puts.map { it.long("offset") })
        assertNull(puts[2].params["attachmentId"])
    }

    @Test
    fun tooManyFailsWithTheLimit() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            answering("attachments.put") { req, ws -> ws.send("""{"t":"res","id":${req.id},"ok":false,"e":{"code":"TOO_MANY","message":"m","detail":{"limit":10}}}""") }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        attach(fileOf(10))
        assertEquals(AttachmentState.Failed("TOO_MANY", 10), until { it.attachments.single().state is AttachmentState.Failed }.attachments.single().state)
    }

    @Test
    fun focusingAnotherSessionDropsTheAttachmentAndItsFile() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("attachments.put") { _, _ -> } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        val file = fileOf(10)
        attach(file)
        until { it.attachments.isNotEmpty() }
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o1")
        withTimeout(5_000) { while (file.exists()) delay(20) }
    }

    @Test
    fun aCancelledPeekAtAnotherSessionKeepsTheAttachmentAndTheWatch() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("attachments.put") { _, _ -> } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        attach(fileOf(10))
        until { it.attachments.isNotEmpty() }
        // A back gesture on s1's screen starts s2's screen below it, then is cancelled.
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o2")
        delay(300)
        val c = Desktop.conversation.value!!
        assertEquals("s1", c.sessionId)
        assertEquals(1, c.attachments.size)
        assertEquals(Watch.Watching, c.watch)
        assertEquals(0, desktop.count("conversation.unwatch"))
    }

    @Test
    fun aSendCarriesTheIdsAndIsConfirmedByWhatTheDesktopWrote() = runBlocking<Unit> {
        // Kept free of newlines and quotes, which the scripted frames do not escape.
        val written = "look (The user attached 1 file from their phone; read it with the Read tool: `/s/a1-a.bin`)"
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "attachments.put" -> ws.send(putOk(req))
                    "conversation.send" -> ws.send(ok(req.id, """{"outcome":"submitted","text":"$written"}"""))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        val file = fileOf(10)
        attach(file)
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        assertTrue(Desktop.send("s1", "look"))
        until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        val sent = desktop.requests.single { it.method == "conversation.send" }.params
        assertEquals("[\"a1\"]", sent["attachments"].toString())
        withTimeout(5_000) { while (file.exists()) delay(20) }
        desktop.socket!!.send(update(user("u9", written), reset = false))
        until { it.replies.isEmpty() }
    }

    // ---- `run-shell-commands` (D1, D3, D6) ----

    @Test
    fun aCommandIsSentWithItsBangAndNoAttachments() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "attachments.put" -> ws.send(putOk(req))
                    "conversation.send" -> ws.send(ok(req.id, """{"outcome":"submitted","text":"!ls -la"}"""))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        attach(fileOf(10))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        Desktop.setDraft("s1", "half a reply")
        Desktop.setCommandMode("s1", true)
        until { it.commandMode && it.draft == "half a reply" }
        assertTrue(Desktop.runCommand("s1", "ls -la"))
        val c = until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        assertTrue(c.replies.single().command)
        assertFalse(c.commandMode)
        assertEquals("half a reply", c.draft)
        assertEquals(1, c.attachments.size)
        val sent = desktop.requests.single { it.method == "conversation.send" }
        assertEquals("!ls -la", sent.text("text"))
        assertNull(sent.params["attachments"])
        desktop.socket!!.send(update(user("u9", "<bash-input>ls -la</bash-input>"), reset = false))
        until { it.replies.isEmpty() }
    }

    // ---- `quick-replies` (D1) ----

    @Test
    fun aQuickReplyIsSentAloneAndLeavesTheDraftAndTheAttachment() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "attachments.put" -> ws.send(putOk(req))
                    "conversation.send" -> ws.send(ok(req.id, """{"outcome":"submitted","text":"Can this session be closed now?"}"""))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        attach(fileOf(10))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        Desktop.setDraft("s1", "half a reply")
        until { it.draft == "half a reply" }
        assertTrue(Desktop.sendQuick("s1", "Can this session be closed now?"))
        val c = until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        assertTrue(c.replies.single().quick)
        assertTrue(c.replies.single().attachments.isEmpty())
        assertEquals("half a reply", c.draft)
        assertEquals(1, c.attachments.size)
        assertTrue(c.attachments.single().state is AttachmentState.Ready)
        val sent = desktop.requests.single { it.method == "conversation.send" }
        assertEquals(setOf("sessionId", "text"), sent.params.keys)
        assertEquals("Can this session be closed now?", (sent.params["text"] as JsonPrimitive).content)
        desktop.socket!!.send(update(user("u9", "Can this session be closed now?"), reset = false))
        until { it.replies.isEmpty() }
        assertEquals("half a reply", Desktop.conversation.value!!.draft)
        // The inbox hold the composer read refuses it before anything is sent.
        assertFalse(Desktop.sendQuick("s1", "again", inboxPrompt = true))
        assertEquals(1, desktop.count("conversation.send"))
    }

    @Test
    fun aRefusedQuickReplyLeavesTheFieldAndIsSaid() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "attachments.put" -> ws.send(putOk(req))
                    "conversation.send" -> ws.send(err(req.id, "PREFILL_PENDING"))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        attach(fileOf(10))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        Desktop.setDraft("s1", "half a reply")
        until { it.draft == "half a reply" }
        assertTrue(Desktop.sendQuick("s1", "Can this session be closed now?"))
        val c = until { it.quickRefused != null }
        assertEquals("PREFILL_PENDING", c.quickRefused)
        assertTrue(c.replies.isEmpty())
        assertEquals("half a reply", c.draft)
        assertEquals(0, c.draftReturns)
        assertFalse(c.prefillRefused)
        assertEquals(1, c.attachments.size)
        assertTrue(c.attachments.single().state is AttachmentState.Ready)
    }

    @Test
    fun commandModeAndItsDraftOutliveOpeningAnotherSession() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        Desktop.setDraft("s1", "a reply")
        Desktop.setCommandMode("s1", true)
        Desktop.setCommandDraft("s1", "npm test")
        until { it.commandMode && it.commandDraft == "npm test" }
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o1")
        val other = until { it.sessionId == "s2" }
        assertFalse(other.commandMode)
        assertEquals("", other.commandDraft)
        // Mode on with an empty command is kept too.
        Desktop.setCommandMode("s2", true)
        until { it.sessionId == "s2" && it.commandMode }
        Desktop.focus("o3", "s1")
        Desktop.unfocus("o2")
        val back = until { it.sessionId == "s1" }
        assertTrue(back.commandMode)
        assertEquals("npm test", back.commandDraft)
        assertEquals("a reply", back.draft)
        Desktop.focus("o4", "s2")
        Desktop.unfocus("o3")
        assertTrue(until { it.sessionId == "s2" }.commandMode)
    }

    @Test
    fun putCommandReplacesTheCommandAndKeepsTheReply() = runBlocking<Unit> {
        val desktop = Scripted().apply { standard() }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        Desktop.setDraft("s1", "a reply")
        Desktop.setCommandDraft("s1", "old")
        until { it.commandDraft == "old" }
        Desktop.putCommand("s1", "git push origin master")
        val c = until { it.commandDraft == "git push origin master" }
        assertTrue(c.commandMode)
        assertEquals(1, c.commandReturns)
        assertEquals("a reply", c.draft)
        assertTrue(desktop.requests.none { it.method == "conversation.send" })
    }

    @Test
    fun aRefusedCommandWaitsAsideUntilTheUserGoesBackToIt() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws -> if (req.method == "conversation.send") ws.send(err(req.id, "WAIT_STATE")) else base(req, ws) }
        }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        assertTrue(Desktop.runCommand("s1", "cmd1"))
        // Typed into the command field meanwhile.
        Desktop.setCommandDraft("s1", "cmd3")
        val refused = until { it.commandRefused != null && it.replies.isEmpty() }
        assertFalse(refused.commandMode)
        assertEquals("cmd3", refused.commandDraft)
        Desktop.backToCommand("s1")
        val back = until { it.commandRefused == null }
        assertTrue(back.commandMode)
        assertEquals("cmd1\ncmd3", back.commandDraft)
        assertEquals(1, back.commandReturns)
    }

    @Test
    fun aWithheldCommandBlocksEverySendUntilCleared() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws -> if (req.method == "conversation.send") ws.send(ok(req.id, """{"outcome":"filled-not-submitted"}""")) else base(req, ws) }
        }
        connect(desktop)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching && it.wait == WaitState.READY }
        assertTrue(Desktop.runCommand("s1", "npm test"))
        until { it.replies.singleOrNull()?.state == Reply.State.NOT_SUBMITTED }
        assertFalse(Desktop.send("s1", "hi"))
        assertFalse(Desktop.runCommand("s1", "ls"))
        assertEquals(1, desktop.count("conversation.send"))
        Desktop.clearedWithheld("s1")
        until { it.replies.single().cleared }
        assertTrue(Desktop.send("s1", "hi"))
    }

    // ---- The session menu ----

    @Test
    fun renameHibernateAndCloseSendTheirPayloads() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "sessions.rename" -> ws.send(err(req.id, "NO_WINDOW"))
                    "sessions.hibernate" -> ws.send(
                        if (req.params["force"] == null) """{"t":"res","id":${req.id},"ok":false,"e":{"code":"SESSION_BUSY","message":"m","detail":{"reason":"working"}}}""" else ok(req.id, """{"sessionId":"s1"}"""),
                    )
                    "sessions.close" -> ws.send(ok(req.id, """{"sessionId":"s1"}"""))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        assertEquals("NO_WINDOW", Desktop.rename("s1", "")!!.code)
        assertEquals("", (desktop.requests.single { it.method == "sessions.rename" }.params["name"] as JsonPrimitive).content)
        val busy = Desktop.hibernate("s1", force = false)!!
        assertEquals("SESSION_BUSY", busy.code)
        assertEquals("working", busy.detailString("reason"))
        assertNull(Desktop.hibernate("s1", force = true))
        val hibernates = desktop.requests.filter { it.method == "sessions.hibernate" }.map { it.params.keys }
        assertEquals(listOf(setOf("sessionId"), setOf("sessionId", "force")), hibernates)
        assertNull(Desktop.close("s1", force = false))
        assertEquals(setOf("sessionId"), desktop.requests.single { it.method == "sessions.close" }.params.keys)
    }

    // ---- `close-offer` ----

    @Test
    fun keepSendsItsPayloadAndTheOfferFollowsTheList() = runBlocking<Unit> {
        assertEquals(Desktop.NOT_CONNECTED, Desktop.keep("s1")!!.code)
        var refuse = false
        val desktop = Scripted().apply {
            standard()
            val base = handle
            handle = { req, ws ->
                when (req.method) {
                    "sessions.keep" -> ws.send(if (refuse) err(req.id, "TIMEOUT") else ok(req.id, """{"sessionId":"s1"}"""))
                    else -> base(req, ws)
                }
            }
        }
        connect(desktop, all + Operations.KEEP)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        val offered = """{"window":true,"folders":[],"sessions":[{"id":"s1","folderId":null,"target":"claude","label":"A","running":true,"wait":"ready","closeOffered":true}]}"""
        desktop.socket!!.send(evt("sessions.changed", offered))
        withTimeout(5_000) { Desktop.sessions.first { it.list?.sessions?.singleOrNull()?.closeOffered == true } }
        assertNull(Desktop.keep("s1"))
        assertEquals(setOf("sessionId"), desktop.requests.single { it.method == "sessions.keep" }.params.keys)
        // Keeping changes nothing held: the list that drops the mark does.
        assertTrue(Desktop.sessions.value.list!!.sessions.single().closeOffered)
        desktop.socket!!.send(evt("sessions.changed", list()))
        withTimeout(5_000) { Desktop.sessions.first { it.list?.sessions?.singleOrNull()?.closeOffered == false } }
        refuse = true
        assertEquals("TIMEOUT", Desktop.keep("s1")!!.code)
    }

    @Test
    fun hibernatedIsDormantNotWindowGoneAndClosedDropsTheAttachments() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("attachments.put") { req, ws -> ws.send(putOk(req)) } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        desktop.socket!!.send(evt("conversation.ended", """{"sessionId":"s1","reason":"hibernated"}"""))
        val hibernated = until { it.watch == Watch.Idle }
        assertTrue(hibernated.notRunning)
        assertEquals(Phase.IDLE, hibernated.phase)

        val file = fileOf(10)
        attach(file)
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        // A list without the session arrives before the end: the attachments go all the same.
        desktop.socket!!.send(evt("sessions.changed", list(present = false)))
        until { it.closed && it.attachments.isEmpty() }
        withTimeout(5_000) { while (file.exists()) delay(20) }
    }

    @Test
    fun closedEndsTheWatchAndDropsTheAttachments() = runBlocking<Unit> {
        val desktop = Scripted().apply { answering("attachments.put") { req, ws -> ws.send(putOk(req)) } }
        connect(desktop, all)
        Desktop.focus("o1", "s1")
        until { it.watch == Watch.Watching }
        val file = fileOf(10)
        attach(file)
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        desktop.socket!!.send(evt("conversation.ended", """{"sessionId":"s1","reason":"closed"}"""))
        val closed = until { it.closed }
        assertEquals(Screen.Closed, Screen.of(true, false, Desktop.sessions.value, closed, "s1"))
        withTimeout(5_000) { while (file.exists()) delay(20) }
    }

    // ---- OpenSpec (`openspec-browse`) ----

    private val openspec = setOf(
        Operations.OPENSPEC_CHANGES, Operations.OPENSPEC_CHANGE, Operations.OPENSPEC_SPECS, Operations.OPENSPEC_SPEC, Operations.OPENSPEC_WATCH,
    )

    private val detail = """{"slug":"x","status":"active","createdDate":null,"archivedDate":null,"artifacts":[{"id":"proposal","title":"Proposal","kind":"markdown","content":"# Why"}]}"""

    /** A desktop answering the OpenSpec reads; [watchGate] holds watch answers until it is released. */
    private fun Scripted.openspec(changeAnswer: (Scripted.Req) -> String = { ok(it.id, detail) }, watchGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null) {
        handle = { req, ws ->
            when (req.method) {
                "sessions.list" -> ws.send(ok(req.id, list()))
                "openspec.watch" -> if (watchGate == null) ws.send(ok(req.id, "{}")) else pump.launch { watchGate.await(); ws.send(ok(req.id, "{}")) }
                "openspec.change" -> ws.send(changeAnswer(req))
                "openspec.changes" -> ws.send(ok(req.id, """{"active":[],"archived":[{"slug":"2026-10-17-x","status":"archived","description":"x","createdDate":null,"archivedDate":"2026-10-17","timestamp":null,"taskStats":null}]}"""))
                else -> ws.send(ok(req.id, "{}"))
            }
        }
    }

    private suspend fun loaded(target: OpenSpecTarget, predicate: (OpenSpecLoaded) -> Boolean): OpenSpecLoaded =
        withTimeout(5_000) { Desktop.openspec.first { map -> map[target]?.let(predicate) == true }[target]!! }

    private suspend fun Scripted.awaitCount(method: String, n: Int) = withTimeout(5_000) { while (count(method) < n) delay(20) }

    @Test
    fun openspecWatchesBeforeItReadsAndReadsAgainOnEachChange() = runBlocking<Unit> {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val desktop = Scripted().apply { openspec(watchGate = gate) }
        connect(desktop, openspec)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        desktop.awaitCount("openspec.watch", 1)
        assertEquals("""{"folderId":"f"}""", desktop.requests.single { it.method == "openspec.watch" }.params.toString())
        delay(300)
        assertEquals("no read before the watch answers", 0, desktop.count("openspec.change"))
        assertTrue(Desktop.openspec.value[target]!!.pending)
        gate.complete(Unit)
        val first = loaded(target) { it.value != null && !it.pending }
        assertEquals("x", (first.value as com.spekterm.android.net.OsChangeDetail).slug)
        desktop.socket!!.send(evt("openspec.changed", """{"folderId":"f"}"""))
        desktop.awaitCount("openspec.change", 2)
        delay(300)
        assertEquals(2, desktop.count("openspec.change"))
        // Another folder's event reads nothing.
        desktop.socket!!.send(evt("openspec.changed", """{"folderId":"g"}"""))
        delay(300)
        assertEquals(2, desktop.count("openspec.change"))
    }

    @Test
    fun openspecWatchesAgainAfterAReconnect() = runBlocking<Unit> {
        val first = Scripted().apply { openspec() }
        val connection = connect(first, openspec)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        loaded(target) { it.value != null && !it.pending }
        connection.cancel()
        withTimeout(5_000) { Desktop.connected.first { !it } }
        assertFalse(Desktop.openspec.value[target]!!.pending)
        val second = Scripted().apply { openspec() }
        connect(second, openspec)
        second.awaitCount("openspec.change", 1)
        assertEquals(listOf("openspec.watch", "openspec.change"), second.requests.map { it.method }.filter { it.startsWith("openspec.") })
    }

    @Test
    fun anOlderDesktopIsReadWithoutAWatchAndRefreshReads() = runBlocking<Unit> {
        val desktop = Scripted().apply { openspec() }
        connect(desktop, openspec - Operations.OPENSPEC_WATCH)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        loaded(target) { it.value != null && !it.pending }
        Desktop.openspecRefresh()
        desktop.awaitCount("openspec.change", 2)
        assertEquals(0, desktop.count("openspec.watch"))
    }

    @Test
    fun leavingStopsTheWatchAfterTheLingerUnlessAScreenReturns() = runBlocking<Unit> {
        Desktop.openspecLingerMs = 500
        val desktop = Scripted().apply { openspec() }
        connect(desktop, openspec)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        loaded(target) { it.value != null && !it.pending }
        Desktop.openspecUnfocus("o1")
        delay(200)
        Desktop.openspecFocus("o2", target)
        delay(600)
        assertEquals("a focus within the linger keeps the watch", 1, desktop.count("openspec.watch"))
        Desktop.openspecUnfocus("o2")
        delay(200)
        assertEquals(1, desktop.count("openspec.watch"))
        desktop.awaitCount("openspec.watch", 2)
        assertEquals("""{"folderId":null}""", desktop.requests.filter { it.method == "openspec.watch" }[1].params.toString())
    }

    @Test
    fun aVanishedChangeIsLookedUpInTheArchiveAndClearForgetsEverything() = runBlocking<Unit> {
        val desktop = Scripted().apply { openspec(changeAnswer = { err(it.id, "NOT_FOUND") }) }
        connect(desktop, openspec)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        val gone = loaded(target) { it.archivedAs != null }
        assertEquals("NOT_FOUND", gone.error?.code)
        assertEquals("2026-10-17-x", gone.archivedAs?.slug)
        Desktop.clear()
        withTimeout(5_000) { Desktop.openspec.first { it.isEmpty() } }
    }

    @Test
    fun aRefusedWatchMarksTheTargetNotLive() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            openspec()
            val base = handle
            handle = { req, ws -> if (req.method == "openspec.watch" && req.params["folderId"] is JsonPrimitive && (req.params["folderId"] as JsonPrimitive).isString) ws.send(err(req.id, "INTERNAL")) else base(req, ws) }
        }
        connect(desktop, openspec)
        val target = OpenSpecTarget.Change("f", "x")
        Desktop.openspecFocus("o1", target)
        val shown = loaded(target) { it.value != null && !it.pending }
        assertTrue(shown.notLive)
    }

    @Test
    fun theHandoffListIsAskedOnlyWhenOfferedAndFollowsItsEvents() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            handle = { req, ws ->
                when (req.method) {
                    "sessions.list" -> ws.send(ok(req.id, list()))
                    "handoffs.list" -> ws.send(ok(req.id, """[{"sessionId":"s1","state":"working"}]"""))
                    else -> ws.send(ok(req.id, "{}"))
                }
            }
        }
        val first = connect(desktop)
        delay(500)
        assertEquals(0, desktop.count("handoffs.list"))
        first.close()
        withTimeout(5_000) { Desktop.connected.first { !it } }

        connect(desktop, setOf(Operations.HANDOFFS_LIST))
        withTimeout(5_000) { Desktop.handoffs.first { it.current && "s1" in it.entries } }
        desktop.socket!!.send(evt("handoffs.changed", """[{"sessionId":"s1","state":"done","summary":"ok","reportedAt":5}]"""))
        val after = withTimeout(5_000) { Desktop.handoffs.first { it.entries["s1"]?.summary == "ok" } }
        assertEquals(5L, after.entries["s1"]!!.reportedAt)

        desktop.socket!!.close(1000, null)
        val detached = withTimeout(5_000) { Desktop.handoffs.first { !it.current } }
        assertEquals("ok", detached.entries["s1"]!!.summary)
        Desktop.clear()
        withTimeout(5_000) { Desktop.handoffs.first { it.entries.isEmpty() } }
    }

    @Test
    fun theInboxIsAskedOnlyWhenOfferedFollowsItsEventsAndIsForgottenOnClear() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            handle = { req, ws ->
                when (req.method) {
                    "sessions.list" -> ws.send(ok(req.id, list()))
                    "inbox.list" -> ws.send(ok(req.id, """{"items":[{"id":"m1","adapter":"slack","state":"pending","body":"b"}]}"""))
                    else -> ws.send(ok(req.id, "{}"))
                }
            }
        }
        val first = connect(desktop)
        delay(500)
        assertEquals(0, desktop.count("inbox.list"))
        first.close()
        withTimeout(5_000) { Desktop.connected.first { !it } }

        connect(desktop, setOf(Operations.INBOX_LIST))
        withTimeout(5_000) { Desktop.inbox.first { it.current && it.items.map { i -> i.key } == listOf("slack/m1") } }
        desktop.socket!!.send(evt("inbox.changed", """{"items":[{"id":"m2","adapter":"slack","state":"pending"},{"id":"m1","adapter":"slack","state":"accepted","sessionId":"s1"}]}"""))
        withTimeout(5_000) { Desktop.inbox.first { it.items.size == 2 } }

        desktop.socket!!.close(1000, null)
        val detached = withTimeout(5_000) { Desktop.inbox.first { !it.current } }
        assertEquals(2, detached.items.size)
        Desktop.clear()
        withTimeout(5_000) { Desktop.inbox.first { it.items.isEmpty() } }
    }

    @Test
    fun anAcceptedItemOpensOnlyOnceTheListHoldsItsSession() = runBlocking<Unit> {
        val empty = """{"window":true,"folders":[{"id":"f1","name":"one"}],"sessions":[]}"""
        val desktop = Scripted().apply {
            handle = { req, ws ->
                when (req.method) {
                    "sessions.list" -> ws.send(ok(req.id, empty))
                    "inbox.accept" -> ws.send(ok(req.id, """{"sessionId":"s9"}"""))
                    else -> ws.send(ok(req.id, "{}"))
                }
            }
        }
        connect(desktop, setOf(Operations.INBOX_ACCEPT))
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        Desktop.setInboxOnScreen(true)
        val item = com.spekterm.android.net.InboxItem("m1", "slack", com.spekterm.android.net.InboxItem.State.PENDING)
        Desktop.inboxAccept(item, "f1")
        withTimeout(5_000) { Desktop.inboxActions.first { it["slack/m1"] is ItemAction.Opening } }
        val accept = desktop.requests.first { it.method == "inbox.accept" }
        assertEquals("""{"adapter":"slack","id":"m1","folderId":"f1"}""", accept.params.toString())
        desktop.socket!!.send(evt("sessions.changed", """{"window":true,"folders":[{"id":"f1","name":"one"}],"sessions":[{"id":"s9","folderId":"f1","target":"claude","running":false}]}"""))
        withTimeout(5_000) { Desktop.inboxActions.first { it["slack/m1"] == ItemAction.Opened("s9", true) } }
    }

    @Test
    fun everyAcceptedListThatTurnsASessionSeenCallsTheHookAndAReconnectCountsAgain() = runBlocking<Unit> {
        val calls = CopyOnWriteArrayList<List<String>>()
        Desktop.onSeen = { calls += it }
        try {
            fun seenList(wait: String, seen: Boolean?) =
                """{"window":true,"folders":[],"sessions":[{"id":"s1","folderId":null,"target":"claude","label":"A","running":true,"wait":"$wait"${seen?.let { ",\"seen\":$it" }.orEmpty()}}]}"""
            val desktop = Scripted().apply {
                handle = { req, ws -> ws.send(ok(req.id, if (req.method == "sessions.list") seenList("ready", false) else "{}")) }
            }
            val first = connect(desktop)
            withTimeout(5_000) { Desktop.sessions.first { it.current } }
            // Sent in a row: the StateFlow may skip the middle one, the hook must not.
            desktop.socket!!.send(evt("sessions.changed", seenList("ready", true)))
            desktop.socket!!.send(evt("sessions.changed", seenList("busy", null)))
            desktop.socket!!.send(evt("sessions.changed", seenList("ready", true)))
            withTimeout(5_000) { while (calls.size < 2) delay(20) }
            delay(300)
            assertEquals(listOf(listOf("s1"), listOf("s1")), calls)
            first.close()
            withTimeout(5_000) { Desktop.connected.first { !it } }

            desktop.handle = { req, ws -> ws.send(ok(req.id, if (req.method == "sessions.list") seenList("ready", true) else "{}")) }
            connect(desktop)
            withTimeout(5_000) { while (calls.size < 3) delay(20) }
            delay(300)
            assertEquals(3, calls.size)
        } finally {
            Desktop.onSeen = null
        }
    }

    @Test
    fun aBriefIsReadWithItsSessionIdAndLoggedWithoutItsText() = runBlocking<Unit> {
        val logged = CopyOnWriteArrayList<String>()
        val previous = Desktop.log
        Desktop.log = { kind, fields -> logged += "$kind ${fields.joinToString(" ") { "${it.first}=${it.second}" }}" }
        try {
            assertEquals(Desktop.NOT_CONNECTED, Desktop.brief("s1").error!!.code)
            val desktop = Scripted().apply {
                handle = { req, ws ->
                    when (req.method) {
                        "sessions.list" -> ws.send(ok(req.id, list()))
                        "handoffs.brief" -> if (req.params["sessionId"] == JsonPrimitive("s1")) {
                            ws.send(ok(req.id, """{"body":"secret note","report":{"summary":"secret report","reportedAt":3}}"""))
                        } else {
                            ws.send(err(req.id, "NOT_FOUND"))
                        }
                        else -> ws.send(ok(req.id, "{}"))
                    }
                }
            }
            connect(desktop, setOf(Operations.HANDOFFS_BRIEF))
            val answer = Desktop.brief("s1")
            assertNull(answer.error)
            assertEquals("secret note", answer.brief!!.body)
            assertEquals("secret report", answer.brief!!.report!!.summary)
            assertEquals(setOf("sessionId"), desktop.requests.first { it.method == "handoffs.brief" }.params.keys)
            assertEquals("NOT_FOUND", Desktop.brief("other").error!!.code)
            val briefs = logged.filter { it.startsWith("BRIEF") }
            assertEquals(3, briefs.size)
            assertTrue(briefs.none { "secret" in it })
            assertTrue(briefs[1].contains("hasBody=true"))
        } finally {
            Desktop.log = previous
        }
    }

    // ---- Model and effort (`session-model-effort` D6) ----

    private val switchOps = setOf(Operations.SET_MODEL, Operations.ANSWER, Operations.ATTACH)

    private fun status(model: String, effort: String) = evt("conversation.status", """{"sessionId":"s1","model":"$model","effort":"$effort"}""")

    /** A standard desktop that reports Opus 5.5 at high on each watch, and answers sends and switches with [answer]. */
    private fun Scripted.switching(
        onWatch: List<String> = listOf(status("Opus 5.5", "high"), wait("ready")),
        answer: (Scripted.Req, WebSocket) -> Unit = { req, ws -> ws.send(ok(req.id, """{"outcome":"submitted"}""")) },
    ) {
        standard { req, ws ->
            onWatch.forEach(ws::send)
            ws.send(update(user("u1", "hi"), reset = true))
            ws.send(ok(req.id, """{"sessionId":"s1"}"""))
        }
        val base = handle
        handle = { req, ws ->
            when (req.method) {
                "conversation.send", Operations.SET_MODEL -> answer(req, ws)
                "attachments.put" -> ws.send(putOk(req))
                else -> base(req, ws)
            }
        }
    }

    private suspend fun watched(wait: String = WaitState.READY) =
        until { it.sessionId == "s1" && it.watch == Watch.Watching && it.usage != null && it.wait == wait }

    private fun Scripted.Req.text(key: String) = (params[key] as JsonPrimitive).content

    @Test
    fun anEffortSwitchSendsTheCommandAloneAndLeavesTheComposer() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching() }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        Desktop.setDraft("s1", "draft")
        attach(fileOf(10))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready && it.draft == "draft" }
        assertTrue(Desktop.switch("s1", Switch.Effort("low")))
        until { it.switch?.state == PendingSwitch.State.Submitted }
        val sent = desktop.requests.single { it.method == "conversation.send" }
        assertEquals(setOf("sessionId", "text"), sent.params.keys)
        assertEquals("/effort low", sent.text("text"))
        val c = Desktop.conversation.value!!
        assertEquals("draft", c.draft)
        assertEquals(1, c.attachments.size)
        assertTrue(c.replies.isEmpty())
        desktop.socket!!.send(status("Opus 5.5", "low"))
        until { it.switch == null }
    }

    @Test
    fun aModelSwitchHoldsAcrossARewatchAndAnotherFocusUntilAnotherModelIsReported() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching() }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Model(" sonnet ")))
        until { it.switch?.state == PendingSwitch.State.Submitted }
        assertEquals("sonnet", desktop.requests.single { it.method == Operations.SET_MODEL }.text("model"))
        assertFalse(Desktop.send("s1", "next"))
        assertFalse(Desktop.switch("s1", Switch.Effort("low")))
        Desktop.unfocus("o1")
        until { it.watch == Watch.Idle }
        Desktop.focus("o1", "s1")
        assertTrue(watched().switch!!.holds)
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o1")
        until { it.sessionId == "s2" }
        Desktop.focus("o1", "s1")
        Desktop.unfocus("o2")
        assertTrue(watched().switch!!.holds)
        desktop.socket!!.send(status("Sonnet 5.5", "high"))
        until { it.switch == null }
        assertTrue(Desktop.send("s1", "next"))
    }

    @Test
    fun aModelSwitchsHoldSurvivesAReconnect() = runBlocking<Unit> {
        val connection = connect(Scripted().apply { switching() }, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Model("sonnet")))
        until { it.switch?.state == PendingSwitch.State.Submitted }
        connection.cancel()
        assertTrue(until { it.phase == Phase.DISCONNECTED }.switch!!.holds)
        connect(Scripted().apply { switching(onWatch = listOf(status("Sonnet 5.5", "high"), wait("ready"))) }, switchOps)
        until { it.watch == Watch.Watching && it.usage != null && it.switch == null }
    }

    @Test
    fun aRefusedSwitchIsStoredAndLeavesTheDraftUntilDismissed() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching { req, ws -> ws.send(err(req.id, "PREFILL_PENDING")) } }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        Desktop.setDraft("s1", "draft")
        until { it.draft == "draft" }
        assertTrue(Desktop.switch("s1", Switch.Model("sonnet")))
        val c = until { it.switch?.state == PendingSwitch.State.Refused("PREFILL_PENDING") }
        assertFalse(c.switch!!.holds)
        assertEquals("draft", c.draft)
        assertEquals(0, c.draftReturns)
        Desktop.dismissSwitch("s1")
        until { it.switch == null }
    }

    @Test
    fun aTypedModelCommandHoldsFromItsSendAndOneWithAPhotoDoesNot() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching() }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.send("s1", "/model sonnet"))
        val p = Desktop.conversation.value!!.switch!!
        assertTrue(p.holds)
        assertEquals(Desktop.conversation.value!!.replies.single().id, p.replyId)
        until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        desktop.socket!!.send(status("Sonnet 5.5", "high"))
        until { it.switch == null && it.replies.isEmpty() }
        attach(fileOf(10))
        until { it.attachments.singleOrNull()?.state is AttachmentState.Ready }
        assertTrue(Desktop.send("s1", "/model haiku"))
        assertNull(Desktop.conversation.value!!.switch)
    }

    @Test
    fun aTypedEffortWhileBusyIsConfirmedByTheReport() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching(onWatch = listOf(status("Opus 5.5", "high"), wait("busy"))) }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched(WaitState.BUSY)
        assertTrue(Desktop.send("s1", "/effort low"))
        until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        desktop.socket!!.send(status("Opus 5.5", "low"))
        until { it.replies.isEmpty() && it.switch == null }
    }

    @Test
    fun aQuickEffortIsConfirmedByTheReportedEffort() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching(onWatch = listOf(status("Opus 5.5", "low"), wait("busy"))) }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched(WaitState.BUSY)
        Desktop.setDraft("s1", "draft")
        until { it.draft == "draft" }
        assertTrue(Desktop.sendQuick("s1", "/effort high"))
        val p = Desktop.conversation.value!!.switch!!
        assertEquals(Switch.Effort("high"), p.switch)
        assertEquals(Desktop.conversation.value!!.replies.single().id, p.replyId)
        // Not confirmed by the submission alone: the reported effort is still low.
        until { it.replies.singleOrNull()?.state == Reply.State.SUBMITTED }
        assertTrue(Desktop.conversation.value!!.replies.isNotEmpty())
        desktop.socket!!.send(status("Opus 5.5", "high"))
        val c = until { it.replies.isEmpty() && it.switch == null }
        assertEquals("draft", c.draft)
    }

    @Test
    fun whileAModelSwitchIsSentRepliesAndAnswersAreRefusedAndADisconnectKeepsTheHold() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching { _, _ -> } }
        val connection = connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Model("sonnet")))
        withTimeout(5_000) { while (desktop.count(Operations.SET_MODEL) == 0) delay(20) }
        assertFalse(Desktop.send("s1", "next"))
        desktop.socket!!.send(promptWait("p1"))
        until { it.prompt?.id == "p1" }
        assertFalse(Desktop.answer("s1", "p1", "deny"))
        assertEquals(0, desktop.count("conversation.answer"))
        connection.cancel()
        val c = until { it.switch?.state == PendingSwitch.State.Lost }
        assertTrue(c.switch!!.holds)
        Desktop.continueAnyway("s1")
        until { it.switch?.anyway == true && it.switch?.holds == false }
    }

    @Test
    fun aSessionReportedNotRunningEndsTheHold() = runBlocking<Unit> {
        val desktop = Scripted().apply { switching() }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Model("sonnet")))
        until { it.switch?.state == PendingSwitch.State.Submitted }
        desktop.socket!!.send(evt("sessions.changed", list(running = false)))
        until { it.switch == null }
    }

    @Test
    fun anAnswerArrivingWhileAnotherSessionIsFocusedIsStored() = runBlocking<Unit> {
        var release: (() -> Unit)? = null
        val desktop = Scripted().apply { switching { req, ws -> release = { ws.send(ok(req.id, """{"outcome":"submitted"}""")) } } }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Effort("low")))
        withTimeout(5_000) { while (release == null) delay(20) }
        Desktop.focus("o2", "s2")
        Desktop.unfocus("o1")
        until { it.sessionId == "s2" }
        release!!()
        delay(300)
        Desktop.focus("o1", "s1")
        Desktop.unfocus("o2")
        until { it.sessionId == "s1" && it.switch?.state == PendingSwitch.State.Submitted }
    }

    @Test
    fun anEffortAnswerAfterATypedModelReplacedItIsDropped() = runBlocking<Unit> {
        val held = CopyOnWriteArrayList<Pair<Scripted.Req, WebSocket>>()
        val desktop = Scripted().apply { switching { req, ws -> held += req to ws } }
        connect(desktop, switchOps)
        Desktop.focus("o1", "s1")
        watched()
        assertTrue(Desktop.switch("s1", Switch.Effort("low")))
        withTimeout(5_000) { while (held.size < 1) delay(20) }
        assertTrue(Desktop.send("s1", "/model sonnet"))
        withTimeout(5_000) { while (held.size < 2) delay(20) }
        val (effort, ws) = held[0]
        ws.send(err(effort.id, "WAIT_STATE"))
        delay(300)
        val c = Desktop.conversation.value!!
        assertEquals(Switch.Model("sonnet"), c.switch!!.switch)
        assertEquals(PendingSwitch.State.Sending, c.switch!!.state)
        assertTrue(c.switch!!.holds)
        held[1].second.send(ok(held[1].first.id, """{"outcome":"submitted"}"""))
        until { it.switch?.state == PendingSwitch.State.Submitted }
    }

    @Test
    fun theLogNamesTheSwitchAndItsOutcomeNeverTheNameOrTheLevel() = runBlocking<Unit> {
        val logged = CopyOnWriteArrayList<String>()
        val previous = Desktop.log
        Desktop.log = { kind, fields -> logged += "$kind ${fields.joinToString(" ") { "${it.first}=${it.second}" }}" }
        try {
            val desktop = Scripted().apply { switching() }
            connect(desktop, switchOps)
            Desktop.focus("o1", "s1")
            watched()
            assertTrue(Desktop.switch("s1", Switch.Effort("xhigh")))
            until { it.switch?.state == PendingSwitch.State.Submitted }
            desktop.socket!!.send(status("Opus 5.5", "xhigh"))
            until { it.switch == null }
            assertTrue(Desktop.switch("s1", Switch.Model("haiku")))
            until { it.switch?.state == PendingSwitch.State.Submitted }
            desktop.socket!!.send(status("Haiku 5.5", "xhigh"))
            until { it.switch == null }
            val switches = logged.filter { "switch=" in it }
            assertTrue(switches.any { "switch=effort" in it && "outcome=Submitted" in it })
            assertTrue(switches.any { "switch=effort" in it && "ended=confirmed" in it })
            assertTrue(switches.any { "switch=model" in it && "outcome=Submitted" in it })
            assertTrue(switches.none { "xhigh" in it || "haiku" in it || "Haiku" in it })
        } finally {
            Desktop.log = previous
        }
    }

    // ---- A background task's content (`background-task-detail` 1.4) ----

    private val taskOps = setOf(Operations.TASKS_WATCH, Operations.TASKS_UNWATCH)

    private fun taskList(window: Boolean = true) =
        """{"window":$window,"folders":[],"sessions":[{"id":"s1","folderId":null,"target":"claude","label":"A","running":true,"wait":"ready","background":[{"id":"b1","kind":"shell","label":"npm test"}]}]}"""

    private fun output(offset: Int, next: Int, data: String, taskId: String = "b1", reset: Boolean = false) =
        evt("tasks.output", """{"sessionId":"s1","taskId":"$taskId","offset":$offset,"next":$next,"data":"$data","truncated":false,"reset":$reset}""")

    private suspend fun untilTask(predicate: (TaskView) -> Boolean): TaskView =
        withTimeout(5_000) { Desktop.task.first { it != null && predicate(it) }!! }

    /** A desktop that lists a background shell; [onTaskWatch] answers each `tasks.watch`, [onTaskUnwatch] each unwatch. */
    private fun Scripted.withTask(
        onTaskWatch: (Scripted.Req, WebSocket) -> Unit,
        onTaskUnwatch: (Scripted.Req, WebSocket) -> Unit = { req, ws -> ws.send(ok(req.id, "{}")) },
    ) {
        handle = { req, ws ->
            when (req.method) {
                "sessions.list" -> ws.send(ok(req.id, taskList()))
                "conversation.watch" -> { ws.send(wait("ready")); ws.send(update(user("u1", "hi"), reset = true)); ws.send(ok(req.id, """{"sessionId":"s1"}""")) }
                "tasks.watch" -> onTaskWatch(req, ws)
                "tasks.unwatch" -> onTaskUnwatch(req, ws)
                else -> ws.send(ok(req.id, "{}"))
            }
        }
    }

    private fun Scripted.Req.afterOffset(): Long? = (params["afterOffset"] as? JsonPrimitive)?.content?.toLong()

    @Test
    fun aTaskWatchOpensResumesAndLeavesWithoutTheConversation() = runBlocking<Unit> {
        val logged = CopyOnWriteArrayList<String>()
        val previous = Desktop.log
        Desktop.log = { kind, fields -> logged += "$kind ${fields.joinToString(" ") { "${it.first}=${it.second}" }}" }
        try {
            val first = Scripted().apply {
                withTask({ req, ws ->
                    // Sent before the answer: applied.
                    ws.send(output(0, 4, "one\\n"))
                    ws.send(ok(req.id, """{"sessionId":"s1","taskId":"b1","kind":"shell"}"""))
                })
            }
            val connection = connect(first, taskOps)
            Desktop.focus("c", "s1")
            until { it.watch == Watch.Watching }
            Desktop.openTask("t", "s1", "b1", BackgroundTask.Kind.SHELL)
            Desktop.showTask("t", true)
            // The conversation's screen is covered: its watch goes after the linger, the task's stays.
            Desktop.unfocus("c")
            var v = untilTask { it.watch == Watch.Watching && it.output.shown == listOf("one") }
            assertEquals("npm test", v.label)
            val firstWatch = first.requests.first { it.method == "tasks.watch" }
            assertEquals("b1", (firstWatch.params["taskId"] as JsonPrimitive).content)
            assertNull(firstWatch.afterOffset())
            // Another task's output is dropped.
            first.socket!!.send(output(4, 8, "xxx\\n", taskId = "b2"))
            first.socket!!.send(output(4, 8, "two\\n"))
            untilTask { it.output.shown == listOf("one", "two") }
            withTimeout(5_000) { while (first.count("conversation.unwatch") == 0) delay(50) }
            assertEquals(Watch.Watching, Desktop.task.value!!.watch)

            connection.cancel()
            untilTask { it.watch == Watch.Idle }
            val second = Scripted().apply {
                withTask({ req, ws ->
                    ws.send(output(8, 14, "three\\n"))
                    ws.send(ok(req.id, """{"sessionId":"s1","taskId":"b1","kind":"shell"}"""))
                })
            }
            connect(second, taskOps)
            v = untilTask { it.watch == Watch.Watching && it.output.shown.size == 3 }
            assertEquals(8L, second.requests.first { it.method == "tasks.watch" }.afterOffset())
            assertEquals(listOf("one", "two", "three"), v.output.shown)
            assertEquals(0, second.count("conversation.watch"))

            Desktop.showTask("t", false)
            withTimeout(5_000) { while (second.count("tasks.unwatch") == 0) delay(50) }
            val tasks = logged.filter { it.startsWith("TASK") }
            assertTrue(tasks.toString(), tasks.any { "event=watch" in it && "resume=true" in it })
            assertTrue(tasks.toString(), tasks.none { "npm test" in it || "one" in it || "three" in it })
        } finally {
            Desktop.log = previous
        }
    }

    @Test
    fun withoutTheOperationNoTaskWatchIsSent() = runBlocking<Unit> {
        val desktop = Scripted().apply { withTask({ req, ws -> ws.send(ok(req.id, "{}")) }) }
        connect(desktop)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        Desktop.openTask("t", "s1", "b1", BackgroundTask.Kind.SHELL)
        Desktop.showTask("t", true)
        delay(500)
        assertEquals(0, desktop.count("tasks.watch"))
    }

    @Test
    fun oldOutputBetweenAnUnwatchAndItsAnswerIsDropped() = runBlocking<Unit> {
        var watches = 0
        val desktop = Scripted().apply {
            withTask(
                onTaskWatch = { req, ws ->
                    watches++
                    if (watches == 1) ws.send(output(0, 4, "one\\n")) else ws.send(output(4, 8, "two\\n"))
                    ws.send(ok(req.id, """{"sessionId":"s1","taskId":"b1","kind":"shell"}"""))
                },
                onTaskUnwatch = { req, ws ->
                    // The old watch's output still in flight, arriving after the phone could have sent a new watch.
                    Thread.sleep(300)
                    ws.send(output(4, 8, "two\\n"))
                    ws.send(output(8, 12, "six\\n"))
                    ws.send(ok(req.id, "{}"))
                },
            )
        }
        connect(desktop, taskOps)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        Desktop.openTask("t", "s1", "b1", BackgroundTask.Kind.SHELL)
        Desktop.showTask("t", true)
        untilTask { it.output.shown == listOf("one") }
        Desktop.showTask("t", false)
        withTimeout(5_000) { while (desktop.count("tasks.unwatch") == 0) delay(20) }
        Desktop.showTask("t", true)
        val v = try { untilTask { it.watch == Watch.Watching && it.output.shown.size == 2 } } catch (e: Exception) { throw AssertionError("requests=${desktop.requests.map { it.method + it.params }} task=${Desktop.task.value}") }
        assertEquals(listOf("one", "two"), v.output.shown)
        assertFalse(v.truncated)
        assertEquals(4L, desktop.requests.last { it.method == "tasks.watch" }.afterOffset())
    }

    @Test
    fun aWindowEndingReadsAgainWithTheWindowAndASleepDoesNot() = runBlocking<Unit> {
        val desktop = Scripted().apply {
            withTask({ req, ws ->
                ws.send(output(0, 4, "one\\n"))
                ws.send(ok(req.id, """{"sessionId":"s1","taskId":"b1","kind":"shell"}"""))
            })
        }
        connect(desktop, taskOps)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        Desktop.openTask("t", "s1", "b1", BackgroundTask.Kind.SHELL)
        Desktop.showTask("t", true)
        untilTask { it.watch == Watch.Watching }
        desktop.socket!!.send(evt("tasks.ended", """{"sessionId":"s1","taskId":"b1","reason":"window"}"""))
        untilTask { it.end == TaskView.End.WINDOW }
        desktop.socket!!.send(evt("sessions.changed", taskList()))
        withTimeout(5_000) { while (desktop.count("tasks.watch") < 2) delay(20) }
        untilTask { it.watch == Watch.Watching && it.end == null }
        desktop.socket!!.send(evt("tasks.ended", """{"sessionId":"s1","taskId":"b1","reason":"hibernated"}"""))
        untilTask { it.end == TaskView.End.ASLEEP }
        desktop.socket!!.send(evt("sessions.changed", taskList()))
        delay(500)
        assertEquals(2, desktop.count("tasks.watch"))
        assertEquals(listOf("one"), Desktop.task.value!!.output.shown)
    }

    @Test
    fun aRefusedReWatchStopsTheWatchItWasToReplace() = runBlocking<Unit> {
        var watches = 0
        val desktop = Scripted().apply {
            withTask({ req, ws ->
                watches++
                if (watches == 1) {
                    ws.send(output(0, 4, "one\\n"))
                    ws.send(ok(req.id, """{"sessionId":"s1","taskId":"b1","kind":"shell"}"""))
                } else {
                    ws.send(err(req.id, "NO_TASK"))
                }
            })
        }
        connect(desktop, taskOps)
        withTimeout(5_000) { Desktop.sessions.first { it.current } }
        Desktop.openTask("t", "s1", "b1", BackgroundTask.Kind.SHELL)
        Desktop.showTask("t", true)
        untilTask { it.watch == Watch.Watching && it.output.shown == listOf("one") }
        // Output past a gap asks for a re-watch, which the desktop refuses.
        desktop.socket!!.send(output(40, 44, "far\\n"))
        val v = untilTask { it.end == TaskView.End.UNREADABLE }
        assertEquals(listOf("one"), v.output.shown)
        withTimeout(5_000) { while (desktop.count("tasks.unwatch") == 0) delay(20) }
    }
}
