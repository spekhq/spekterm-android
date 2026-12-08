package com.spekterm.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spekterm.android.desktop.Conversation
import com.spekterm.android.desktop.Phase
import com.spekterm.android.desktop.Reply
import com.spekterm.android.desktop.Watch
import com.spekterm.android.net.Entry
import com.spekterm.android.net.WaitState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The conversation's list layer — following the newest, the jump button, the working row, replies among entries —
 * written before it moved out of the conversation screen and run again after (`background-task-detail` 2.1).
 */
@RunWith(AndroidJUnit4::class)
class EntryListTest {
    @get:Rule val compose = createComposeRule()

    private var held by mutableStateOf(Conversation("s", phase = Phase.OK))

    private fun show(c: Conversation) {
        held = c
        compose.setContent {
            English {
                CompositionLocalProvider(LocalToolContext provides ToolContext(null, false) {}) {
                    Column(Modifier.height(320.dp)) { Entries(held, Modifier.weight(1f)) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun text(n: Int) = Entry.Text("u$n", 0, "message $n")

    private fun texts(n: Int) = (1..n).map(::text)

    private fun add(n: Int) {
        held = held.copy(entries = held.entries + text(n))
        compose.waitForIdle()
    }

    private fun top(text: String) = compose.onNodeWithText(text).getBoundsInRoot().top

    @Test
    fun atTheBottomANewEntryScrollsIntoView() {
        show(Conversation("s", phase = Phase.OK, entries = texts(40)))
        compose.onNodeWithText("message 40").assertIsDisplayed()
        add(41)
        compose.onNodeWithText("message 41").assertIsDisplayed()
    }

    @Test
    fun scrolledUpTheListStaysAndTheJumpButtonBringsTheNewestBack() {
        show(Conversation("s", phase = Phase.OK, entries = texts(40)))
        repeat(3) { compose.onNode(hasScrollAction()).performTouchInput { swipeDown() } }
        compose.waitForIdle()
        add(41)
        assertTrue("the newest is not brought into view", compose.onAllNodesWithText("message 41").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Jump to newest").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("message 41").assertIsDisplayed()
    }

    @Test
    fun theWorkingRowShowsWhileWorking() {
        show(Conversation("s", phase = Phase.OK, entries = texts(2), wait = WaitState.BUSY, watch = Watch.Watching))
        compose.onNodeWithText("Working").assertIsDisplayed()
    }

    @Test
    fun aSettledReplySitsAfterItsAnchorAndAPendingOneAtTheEnd() {
        val settled = Reply(1, "settled reply", WaitState.READY, emptySet(), anchor = "u2#0", state = Reply.State.NOT_SUBMITTED)
        val pending = Reply(2, "pending reply", WaitState.READY, emptySet(), anchor = null, state = Reply.State.SENDING)
        show(Conversation("s", phase = Phase.OK, entries = texts(3), replies = listOf(settled, pending)))
        val order = listOf("message 2", "settled reply", "message 3", "pending reply").map(::top)
        assertTrue("order $order", order.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun anEmptyDeliveredConversationSaysSo() {
        show(Conversation("s", phase = Phase.OK))
        compose.onNodeWithText("No messages yet.").assertIsDisplayed()
    }

    @Test
    fun atTheBottomTheNewestStaysInViewWhenTheListGetsShorter() {
        var tall by mutableStateOf(true)
        held = Conversation("s", phase = Phase.OK, entries = texts(40))
        compose.setContent {
            English {
                CompositionLocalProvider(LocalToolContext provides ToolContext(null, false) {}) {
                    // A notice appearing above the list takes its room (task 3.2's finding).
                    Column(Modifier.height(320.dp)) {
                        if (!tall) androidx.compose.foundation.layout.Spacer(Modifier.height(120.dp))
                        Entries(held, Modifier.weight(1f))
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("message 40").assertIsDisplayed()
        // Entries arrive after the list was first laid out: the newest is the one kept in view, not the first count's.
        add(41)
        add(42)
        tall = false
        compose.waitForIdle()
        val bottom = compose.onNodeWithText("message 42").getBoundsInRoot().bottom
        assertTrue("the newest ends at $bottom, below the list", bottom <= 320.dp + 0.5.dp)
    }
}
