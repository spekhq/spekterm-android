package com.spekterm.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spekterm.android.desktop.TaskOutput
import com.spekterm.android.desktop.TaskView
import com.spekterm.android.desktop.TaskViews
import com.spekterm.android.desktop.Watch
import com.spekterm.android.net.BackgroundTask
import com.spekterm.android.net.Entry
import com.spekterm.android.net.ResultImage
import com.spekterm.android.desktop.SentFileRead
import com.spekterm.android.net.TaskContent
import com.spekterm.android.net.ToolInput
import kotlinx.serialization.json.Json
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A background task's screen (`background-task-detail` 2.3). */
@RunWith(AndroidJUnit4::class)
class TaskScreenTest {
    @get:Rule val compose = createComposeRule()

    private val server = MockWebServer()
    private val reads = mutableListOf<String>()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    /** The task screen's context, with its reads recorded: none may happen. */
    private fun recording(v: TaskView, list: com.spekterm.android.net.SessionList?) = taskToolContext(v, list).copy(read = { _, ref, _, _, _ ->
        reads += "${ref.toolUseId}:${ref.index}"
        SentFileRead.Outcome.Failed(SentFileRead.Reason.TOO_LARGE, 0)
    })

    private var held by mutableStateOf<TaskView?>(null)
    private var connected by mutableStateOf(true)

    private fun show(v: TaskView?, kind: BackgroundTask.Kind = v?.kind ?: BackgroundTask.Kind.AGENT) {
        held = v
        compose.setContent {
            English {
                Box(Modifier.width(412.dp).height(800.dp)) { TaskPage(kind, held, connected, null, {}, ::recording) }
            }
        }
        compose.waitForIdle()
    }

    private fun texts(): List<String> = compose.onAllNodesWithText("", substring = true, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }

    private fun input(json: String) = ToolInput.of(Json.parseToJsonElement(json))

    /** A subagent view, its entries taken in as the reducer takes them. */
    private fun agent(vararg entries: Entry, label: String? = "Probe agent"): TaskView {
        val open = TaskViews.requested(TaskView("s1", "a1", BackgroundTask.Kind.AGENT, label))
        return TaskViews.updated(open, TaskContent.Update("s1", "a1", entries.toList(), truncated = false, reset = true))
    }

    private fun shell(output: String, label: String? = "npm test", truncated: Boolean = false) = TaskView(
        "s1", "b1", BackgroundTask.Kind.SHELL, label, watch = Watch.Watching,
        output = TaskOutput().feed(output), next = output.length.toLong(), truncated = truncated, delivered = true,
    )

    private val prompt = Entry.User("u1", 1, "Find where the cache is cleared", meta = false)
    private val bash = Entry.Tool("u2", 2, "t1", "Bash", "grep", input("""{"command":"grep -rn clear src","description":"Search for clear"}"""))
    private val bashResult = Entry.Result("u3", 3, "t1", "src/a.kt:3: clear()", false)
    private val text = Entry.Text("u4", 4, "It is cleared in a.kt.")

    @Test
    fun aSubagentShowsItsEntriesAndItsPromptAsContext() {
        show(agent(prompt, bash, bashResult, text))
        val t = texts()
        assertTrue(t.toString(), t.any { "Search for clear" in it })
        assertTrue(t.toString(), t.any { "It is cleared in a.kt." in it })
        // Not the user's own bubble: shown as injected context.
        assertTrue(compose.onAllNodesWithContentDescription("You").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Injected by the agent", substring = true).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aBashCallOffersNothingToRun() {
        show(agent(bash, bashResult))
        compose.onNode(hasClickAction() and hasText("Search for clear", substring = true)).performClick()
        compose.waitForIdle()
        assertTrue(texts().toString(), texts().any { "grep -rn clear src" in it } || compose.onAllNodesWithContentDescription("grep -rn clear src", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Run it myself").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aMarkdownImageIsNotFetched() {
        val url = server.url("/x.png").toString()
        show(agent(Entry.Text("u1", 1, "Look: ![x]($url)")))
        Thread.sleep(1_500)
        compose.waitForIdle()
        assertEquals("nothing may be fetched", 0, server.requestCount)
    }

    @Test
    fun aResultPictureIsNeitherReadNorShownAndSaysWhereToSeeIt() {
        val read = Entry.Tool("u1", 1, "t1", "Read", "shot.png", input("""{"file_path":"/x/shot.png"}"""))
        val result = Entry.Result("u2", 2, "t1", "", false, listOf(ResultImage("image/png", 1_000)))
        show(agent(read, result))
        compose.onAllNodesWithText("shot.png", substring = true)[0].performClick()
        compose.waitForIdle()
        Thread.sleep(500)
        compose.waitForIdle()
        assertTrue(reads.toString(), reads.isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("Picture: ", substring = true).fetchSemanticsNodes().isEmpty())
        val t = texts()
        assertTrue(t.toString(), t.any { "A background subagent's pictures and files can be seen on the computer." in it })
        assertFalse(t.toString(), t.any { "needs spekterm" in it })
    }

    @Test
    fun aSentFileDoesNotOpenAndSaysWhereToSeeIt() {
        val send = Entry.Tool("u1", 1, "t1", "SendUserFile", null, input("""{"files":["/x/notes.md"],"caption":"Look"}"""))
        show(agent(send, Entry.Result("u2", 2, "t1", "sent", false)))
        compose.onNodeWithText("notes.md", substring = true).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasClickAction() and hasText("notes.md", substring = true)).fetchSemanticsNodes().isEmpty())
        val t = texts()
        assertTrue(t.toString(), t.any { "A background subagent's pictures and files can be seen on the computer." in it })
        assertFalse(t.toString(), t.any { "cannot send files" in it })
        assertTrue(reads.isEmpty())
    }

    @Test
    fun withTheTaskGoneAfterARecreateTheTitleStillSaysTheKind() {
        show(null, BackgroundTask.Kind.SHELL)
        compose.onNodeWithText("Background shell").assertIsDisplayed()
        held = TaskView("s1", "b1", BackgroundTask.Kind.SHELL, null, listed = false)
        compose.waitForIdle()
        compose.onNodeWithText("Background shell").assertIsDisplayed()
    }

    @Test
    fun aLongShellOutputOpensAtItsEnd() {
        show(shell((1..3_000).joinToString("") { "line $it\n" }))
        compose.onNodeWithText("line 3000").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("line 1").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aLongSubagentOpensAtItsEnd() {
        show(agent(*(1..60).map { Entry.Text("u$it", it.toLong(), "message $it") }.toTypedArray()))
        compose.onNodeWithText("message 60").assertIsDisplayed()
    }

    @Test
    fun aShellShowsItsLabelOnlyAsTheTitleAndSaysWhatWasNotLoadedOrIsEmpty() {
        show(shell("", label = "Print the date every second", truncated = true))
        val t = texts()
        // The label is often a description, not the command: never shown as one (task 3.2's finding).
        assertEquals(t.toString(), 1, t.count { "Print the date every second" in it })
        assertTrue(compose.onAllNodesWithContentDescription("Print the date every second", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(t.toString(), t.contains("Earlier content was not loaded."))
        assertTrue(t.toString(), t.contains("No output yet."))
    }

    @Test
    fun aLabelWithAUrlIsPlainText() {
        val label = "curl https://example.com/api"
        show(agent(text, label = label))
        val node = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode()
        val shown = node.config[SemanticsProperties.Text].single()
        assertTrue(shown.getLinkAnnotations(0, shown.length).isEmpty())
    }

    @Test
    fun eachNoteShowsItsText() {
        val base = shell("ok\n")
        show(base)
        val notes = mapOf<TaskView, String>(
            base.copy(end = TaskView.End.NOT_RUNNING) to "The session is not running.",
            base.copy(end = TaskView.End.ASLEEP) to "The session was hibernated.",
            base.copy(end = TaskView.End.CLOSED) to "The session was closed.",
            base.copy(end = TaskView.End.WINDOW) to "spekterm has no open window on the desktop. What is shown may be out of date.",
            base.copy(end = TaskView.End.UNREADABLE) to "This task can't be read from the computer.",
            base.copy(listed = false) to "No longer in the agent's last report. It may have finished.",
        )
        for ((v, note) in notes) {
            held = v
            compose.waitForIdle()
            compose.onNodeWithText(note).assertIsDisplayed()
            compose.onNodeWithText("ok").assertIsDisplayed()
        }
        held = base
        connected = false
        compose.waitForIdle()
        compose.onNodeWithText("Not connected to the desktop.").assertIsDisplayed()
    }
}
