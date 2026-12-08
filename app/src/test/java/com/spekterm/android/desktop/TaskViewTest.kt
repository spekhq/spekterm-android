package com.spekterm.android.desktop

import com.spekterm.android.net.BackgroundTask
import com.spekterm.android.net.Entry
import com.spekterm.android.net.RemoteError
import com.spekterm.android.net.Session
import com.spekterm.android.net.SessionList
import com.spekterm.android.net.TaskContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The open task's content (`background-task-detail` D5, task 1.2). */
class TaskViewTest {
    private val agentTask = BackgroundTask("a1", BackgroundTask.Kind.AGENT, "review the change")
    private val shellTask = BackgroundTask("b1", BackgroundTask.Kind.SHELL, "npm test")

    private fun watching(task: BackgroundTask) = TaskViews.answered(TaskViews.requested(TaskView.open("s", task)!!), null)

    private fun text(n: Int) = Entry.Text("u$n", n.toLong(), "step $n")

    private fun update(vararg entries: Entry, reset: Boolean = false, truncated: Boolean = false, taskId: String = "a1") =
        TaskContent.Update("s", taskId, entries.toList(), truncated, reset)

    private fun out(offset: Long, next: Long, data: String, reset: Boolean = false, truncated: Boolean = false, taskId: String = "b1") =
        TaskContent.Output("s", taskId, offset, next, data, truncated, reset)

    private fun list(window: Boolean = true, vararg tasks: BackgroundTask) =
        SessionList(window, emptyList(), listOf(Session(id = "s", target = "claude", running = true, background = tasks.toList())))

    @Test
    fun onlyASubagentOrAShellOpens() {
        assertNull(TaskView.open("s", BackgroundTask("m", BackgroundTask.Kind.MONITOR, null)))
        assertNull(TaskView.open("s", BackgroundTask("o", BackgroundTask.Kind.OTHER, null)))
        assertEquals("review the change", TaskView.open("s", agentTask)!!.label)
    }

    @Test
    fun theWatchsAnswers() {
        val v = TaskViews.requested(TaskView.open("s", agentTask)!!)
        assertEquals(Watch.Requested, v.watch)
        assertEquals(Watch.Watching, TaskViews.answered(v, null).watch)
        TaskViews.answered(v, RemoteError.NOT_FOUND).let {
            assertEquals(TaskView.End.NOT_RUNNING, it.end)
            assertFalse(it.watchable)
        }
        TaskViews.answered(v, RemoteError.NO_TASK).let {
            assertEquals(TaskView.End.UNREADABLE, it.end)
            assertFalse(it.watchable)
        }
        assertEquals(TaskView.End.UNREADABLE, TaskViews.answered(v, RemoteError.BAD_PARAMS).end)
    }

    @Test
    fun eventsBeforeTheAnswerAreAppliedAndAfterLeavingAreNot() {
        val requested = TaskViews.requested(TaskView.open("s", agentTask)!!)
        assertEquals(1, TaskViews.updated(requested, update(text(1), reset = true)).entries.size)
        val left = TaskViews.unwatched(watching(agentTask))
        assertSame(left, TaskViews.updated(left, update(text(1))))
    }

    @Test
    fun anotherTasksEventsAreDropped() {
        val v = watching(agentTask)
        assertSame(v, TaskViews.updated(v, update(text(1), taskId = "a2")))
        val s = watching(shellTask)
        assertSame(s, TaskViews.output(s, out(0, 3, "ok\n", taskId = "b2")))
    }

    @Test
    fun aResumeShowsEveryEntryOnce() {
        var v = TaskViews.updated(watching(agentTask), update(text(1), text(2), reset = true))
        assertEquals("u2", v.afterUuid)
        v = TaskViews.answered(TaskViews.requested(TaskViews.disconnected(v)), null)
        v = TaskViews.updated(v, update(text(2), text(3), text(4), text(5)))
        assertEquals(listOf("u1", "u2", "u3", "u4", "u5"), v.entries.map { it.uuid })
    }

    @Test
    fun aSubagentsMessagesAreHeldAsNotTyped() {
        val origin = com.spekterm.android.net.Origin.TaskNotice
        val v = TaskViews.updated(watching(agentTask), update(Entry.User("p", 0, "Review the change", meta = false), Entry.User("n", 0, "<task-notification>", meta = true, origin = origin), reset = true))
        assertTrue(v.entries.all { (it as Entry.User).meta })
        assertEquals(origin, (v.entries[1] as Entry.User).origin)
    }

    @Test
    fun outputAppendsByPosition() {
        var v = TaskViews.output(watching(shellTask), out(100, 110, "line one\n", truncated = true))
        assertEquals(110L, v.next)
        assertTrue(v.truncated)
        v = TaskViews.output(v, out(110, 120, "line two\n"))
        assertEquals(listOf("line one", "line two"), v.output.shown)
        assertEquals(120L, v.afterOffset)
        assertNull(v.afterUuid)
    }

    @Test
    fun outputResentFromEarlierIsNotDoubled() {
        var v = TaskViews.output(watching(shellTask), out(0, 4, "one\n"))
        v = TaskViews.output(v, out(4, 8, "two\n"))
        assertSame(v, TaskViews.output(v, out(4, 8, "two\n")))
        assertEquals(listOf("one", "two"), v.output.shown)
    }

    @Test
    fun chineseSplitAcrossDeliveriesShowsEachCharacterOnce() {
        // "測試中 PASS\n" is 14 bytes; the desktop cuts after "測試" (6 bytes), at a character boundary.
        var v = TaskViews.output(watching(shellTask), out(0, 6, "測試"))
        v = TaskViews.answered(TaskViews.requested(TaskViews.disconnected(v)), null)
        assertEquals(6L, v.afterOffset)
        v = TaskViews.output(v, out(6, 14, "中 PASS\n"))
        assertEquals(listOf("測試中 PASS"), v.output.shown)
        assertEquals(14L, v.next)
    }

    @Test
    fun aResetAfterAResumeFarBehindReplaces() {
        var v = TaskViews.output(watching(shellTask), out(0, 4, "old\n"))
        v = TaskViews.output(v, out(900_000, 900_004, "new\n", reset = true, truncated = true))
        assertEquals(listOf("new"), v.output.shown)
        assertTrue(v.truncated)
    }

    @Test
    fun aGapKeepsWhatIsShownAndAsksToReadAgain() {
        val before = TaskViews.output(watching(shellTask), out(0, 4, "one\n"))
        val after = TaskViews.output(before, out(40, 44, "far\n"))
        assertEquals(listOf("one"), after.output.shown)
        assertFalse(after.truncated)
        assertEquals(4L, after.next)
        assertTrue(after.rewatch)
    }

    @Test
    fun aPartialOverlapKeepsWhatIsShownAndAsksToReadAgain() {
        val before = TaskViews.output(watching(shellTask), out(0, 8, "one\ntwo\n"))
        val after = TaskViews.output(before, out(4, 12, "two\nsix\n"))
        assertEquals(listOf("one", "two"), after.output.shown)
        assertFalse(after.truncated)
        assertEquals(8L, after.next)
        assertTrue(after.rewatch)
        assertFalse(TaskViews.requested(after).rewatch)
    }

    @Test
    fun theLineBoundIsReachedByWatchingLong() {
        var v = TaskViews.output(watching(shellTask), out(0, 0, ""))
        var at = 0L
        repeat(5) {
            val piece = ("x".repeat(1023) + "\n").repeat(64)
            v = TaskViews.output(v, out(at, at + piece.length, piece))
            at += piece.length
        }
        assertTrue(v.output.chars <= TaskOutput.MAX_CHARS)
        assertTrue(v.output.dropped)
    }

    @Test
    fun endingsSayWhy() {
        fun ended(reason: String) = TaskViews.ended(watching(agentTask), TaskContent.Ended("s", "a1", reason))
        assertEquals(TaskView.End.ASLEEP, ended("hibernated").end)
        assertEquals(TaskView.End.CLOSED, ended("closed").end)
        assertEquals(TaskView.End.NOT_RUNNING, ended("exited").end)
        assertEquals(TaskView.End.WINDOW, ended("window").end)
        assertEquals(TaskView.End.UNREADABLE, ended("gone").end)
        assertEquals(TaskView.End.NOT_RUNNING, ended("something-new").end)
        assertEquals(Watch.Idle, ended("gone").watch)
    }

    @Test
    fun anEndingKeepsTheContent() {
        val v = TaskViews.updated(watching(agentTask), update(text(1), reset = true))
        assertEquals(1, TaskViews.ended(v, TaskContent.Ended("s", "a1", "hibernated")).entries.size)
        assertEquals(1, TaskViews.disconnected(v).entries.size)
        assertEquals(1, TaskViews.answered(TaskViews.requested(TaskViews.disconnected(v)), RemoteError.NO_TASK).entries.size)
    }

    @Test
    fun aListWithTheWindowBackReadsAgainAfterWindowGoneOnly() {
        val gone = TaskViews.ended(watching(agentTask), TaskContent.Ended("s", "a1", "window"))
        assertFalse(gone.watchable)
        assertTrue(TaskViews.listed(gone, list(true, agentTask)).watchable)
        assertFalse(TaskViews.listed(gone, list(false)).watchable)
        val asleep = TaskViews.ended(watching(agentTask), TaskContent.Ended("s", "a1", "hibernated"))
        assertFalse(TaskViews.listed(asleep, list(true, agentTask)).watchable)
    }

    @Test
    fun theListSaysWhetherTheTaskIsStillReported() {
        val v = TaskViews.updated(watching(agentTask), update(text(1), reset = true))
        val unlisted = TaskViews.listed(v, list(true))
        assertFalse(unlisted.listed)
        assertEquals(1, unlisted.entries.size)
        assertEquals(Watch.Watching, unlisted.watch)
        assertTrue(TaskViews.listed(unlisted, list(true, agentTask)).listed)
        // A list without a window says nothing about it.
        assertTrue(TaskViews.listed(v, list(false)).listed)
        // Another session's list does not list it.
        val other = SessionList(true, emptyList(), listOf(Session(id = "t", target = "claude", running = true, background = listOf(agentTask))))
        assertFalse(TaskViews.listed(v, other).listed)
    }
}
