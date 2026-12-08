package com.spekterm.android.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A background shell's output, fed as the desktop delivers it (`background-task-detail` D5, task 1.3). */
class TaskOutputTest {
    private fun feed(vararg pieces: String): TaskOutput = pieces.fold(TaskOutput()) { o, p -> o.feed(p) }

    @Test
    fun plainTextIsKept() {
        val o = feed("one\ntwo\nthree")
        assertEquals(listOf("one", "two", "three"), o.shown)
        assertEquals(listOf("one", "two"), o.lines)
        assertEquals("three", o.current)
    }

    @Test
    fun aColoredTestRunLosesEveryEscape() {
        val o = feed("\u001b[32m✓\u001b[39m src/a.test.ts \u001b[2m(3 tests)\u001b[22m\n \u001b[31m×\u001b[39m b \u001b[1;31mFAIL\u001b[0m\n")
        assertEquals(listOf("✓ src/a.test.ts (3 tests)", " × b FAIL"), o.shown)
        assertFalse(o.shown.any { '\u001b' in it })
    }

    @Test
    fun aProgressLineInOneDelivery() {
        val text = (1..10).joinToString("") { "\rprogress $it/10" } + "\ndone\n"
        assertEquals(listOf("progress 10/10", "done"), feed(text).shown)
    }

    @Test
    fun aProgressLineInTenDeliveries() {
        val pieces = arrayOf("building ") + (1..10).map { "\rprogress $it/10" }.toTypedArray() + arrayOf("\n")
        assertEquals(listOf("progress 10/10"), feed(*pieces).shown)
    }

    @Test
    fun crAtTheEndAndLfAtTheStartOfTheNextIsALineEnd() {
        val o = feed("first line\r", "\nsecond\r\n")
        assertEquals(listOf("first line", "second"), o.shown)
    }

    @Test
    fun aLoneCrIsHeldUntilTheNextDelivery() {
        val o = feed("50%\r")
        assertEquals(listOf("50%"), o.shown)
        assertEquals("\r", o.held)
        assertEquals(listOf("100%"), o.feed("100%").shown)
    }

    @Test
    fun crCrLfIsOneLineEnd() {
        assertEquals(listOf("a", "b"), feed("a\r\r\nb").shown)
    }

    @Test
    fun crlfLinesAreUnchanged() {
        assertEquals(listOf("a", "b", "c"), feed("a\r\nb\r\nc\r\n").shown)
    }

    @Test
    fun anOscTitleIsRemoved() {
        assertEquals(listOf("before after"), feed("before \u001b]0;my title\u0007after").shown)
        assertEquals(listOf("x y"), feed("x \u001b]8;;https://e.com\u001b\\y").shown)
    }

    @Test
    fun anEscapeSplitAcrossDeliveriesIsRemovedWhole() {
        val o = feed("red: \u001b[3", "1mtext\u001b[0m\n")
        assertEquals(listOf("red: text"), o.shown)
    }

    @Test
    fun aLoneEscAtTheEndIsNeverShown() {
        val o = feed("[exited with code 0]\n\u001b")
        assertEquals(listOf("[exited with code 0]"), o.shown)
        assertEquals("\u001b", o.held)
    }

    @Test
    fun anUnendedStringSequenceIsGivenUp() {
        val o = feed("a\u001b]" + "x".repeat(TaskOutput.MAX_HELD + 10))
        assertEquals("", o.held)
        assertEquals(listOf("a"), o.shown)
    }

    @Test
    fun aResetLeavesNoTraceOfHalfASequence() {
        val before = feed("old \u001b[3")
        assertEquals("\u001b[3", before.held)
        // The reducer starts over on reset or a gap: what was held is not carried.
        val after = TaskOutput().feed("1mnew\n")
        assertEquals(listOf("1mnew"), after.shown)
    }

    @Test
    fun otherControlCharactersAreDroppedAndTabsKept() {
        assertEquals(listOf("a\tb c"), feed("a\tb\u0007 \u0008c").shown)
    }

    @Test
    fun theLineBoundDropsTheOldest() {
        val o = feed((1..6_000).joinToString("") { "line $it\n" })
        assertEquals(TaskOutput.MAX_LINES, o.shown.size)
        assertEquals("line 1001", o.shown.first())
        assertEquals("line 6000", o.shown.last())
        assertTrue(o.dropped)
    }

    @Test
    fun theSizeBoundDropsWholeLines() {
        val line = "x".repeat(1023) + "\n"
        val piece = line.repeat(64)
        val o = feed(piece, piece, piece, piece, piece)
        assertTrue(o.chars <= TaskOutput.MAX_CHARS)
        assertTrue(o.dropped)
        assertTrue(o.shown.all { it.length == 1023 })
        assertEquals(256, o.shown.size)
    }

    @Test
    fun underTheBoundNothingIsDropped() {
        val o = feed("a\nb\n")
        assertFalse(o.dropped)
        assertEquals(4, o.chars)
    }
}
