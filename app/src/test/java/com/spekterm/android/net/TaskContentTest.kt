package com.spekterm.android.net

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The frames of a background task's content (`background-task-detail` 1.1). */
class TaskContentTest {
    private fun json(s: String) = Json.parseToJsonElement(s)

    @Test
    fun anUpdateKeepsItsEntriesAndDropsAMalformedOne() {
        val u = TaskContent.update(json("""{"sessionId":"s","taskId":"a1","truncated":true,"reset":true,"events":[
            {"kind":"user","uuid":"1","at":5,"text":"review it","meta":true},
            {"kind":"tool","uuid":"2","at":6},
            {"kind":"text","uuid":"3","at":7,"text":"done"}]}"""))!!
        assertEquals("s", u.sessionId)
        assertEquals("a1", u.taskId)
        assertEquals(listOf("1", "3"), u.events.map { it.uuid })
        assertTrue(u.truncated)
        assertTrue(u.reset)
    }

    @Test
    fun aMissingFlagReadsFalse() {
        val u = TaskContent.update(json("""{"sessionId":"s","taskId":"a1","events":[]}"""))!!
        assertFalse(u.truncated)
        assertFalse(u.reset)
        val o = TaskContent.output(json("""{"sessionId":"s","taskId":"b1","offset":0,"next":3,"data":"ok\n"}"""))!!
        assertFalse(o.truncated)
        assertFalse(o.reset)
    }

    @Test
    fun anOutputCarriesBytePositions() {
        val o = TaskContent.output(json("""{"sessionId":"s","taskId":"b1","offset":10,"next":19,"data":"測試中","truncated":true,"reset":false}"""))!!
        assertEquals(10L, o.offset)
        assertEquals(19L, o.next)
        assertEquals("測試中", o.data)
        assertTrue(o.truncated)
        // An empty first event: where the watch stands.
        assertEquals("", TaskContent.output(json("""{"sessionId":"s","taskId":"b1","offset":7,"next":7,"data":""}"""))!!.data)
    }

    @Test
    fun aMalformedOutputIsNull() {
        val base = """"sessionId":"s","taskId":"b1""""
        assertNull(TaskContent.output(json("""{$base,"offset":0,"next":3,"data":5}""")))
        assertNull(TaskContent.output(json("""{$base,"offset":-1,"next":3,"data":"x"}""")))
        assertNull(TaskContent.output(json("""{$base,"offset":4,"next":3,"data":"x"}""")))
        assertNull(TaskContent.output(json("""{$base,"offset":"0","next":3,"data":"x"}""")))
        assertNull(TaskContent.output(json("""{"taskId":"b1","offset":0,"next":3,"data":"x"}""")))
        assertNull(TaskContent.output(json("""{"sessionId":"s","offset":0,"next":3,"data":"x"}""")))
        assertNull(TaskContent.output(json("""[]""")))
    }

    @Test
    fun aMalformedUpdateOrEndingIsNull() {
        assertNull(TaskContent.update(json("""{"taskId":"a1","events":[]}""")))
        assertNull(TaskContent.update(json("""{"sessionId":"s","events":[]}""")))
        assertNull(TaskContent.ended(json("""{"sessionId":"s","taskId":"a1"}""")))
        assertEquals(TaskContent.Ended("s", "a1", "gone"), TaskContent.ended(json("""{"sessionId":"s","taskId":"a1","reason":"gone"}""")))
    }

    @Test
    fun theAnswersKind() {
        assertEquals("agent", TaskContent.kind(json("""{"sessionId":"s","taskId":"a1","kind":"agent"}""")))
        assertEquals("shell", TaskContent.kind(json("""{"kind":"shell"}""")))
        assertNull(TaskContent.kind(json("""{"kind":"workflow"}""")))
        assertNull(TaskContent.kind(null))
    }

    @Test
    fun theWatchNamesOnlyItsResumePoint() {
        assertEquals(json("""{"sessionId":"s","taskId":"a1"}"""), Frames.tasksWatch("s", "a1", null, null))
        assertEquals(json("""{"sessionId":"s","taskId":"a1","afterUuid":"u9"}"""), Frames.tasksWatch("s", "a1", "u9", null))
        assertEquals(json("""{"sessionId":"s","taskId":"b1","afterOffset":4096}"""), Frames.tasksWatch("s", "b1", null, 4096))
    }
}
