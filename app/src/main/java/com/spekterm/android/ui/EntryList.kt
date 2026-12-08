package com.spekterm.android.ui

import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spekterm.android.R
import com.spekterm.android.desktop.ConversationTimes
import com.spekterm.android.desktop.ConversationTimes.Line
import com.spekterm.android.desktop.Reply
import com.spekterm.android.net.Entry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.TimeZone

/**
 * A list of entries as the conversation shows them — rows, runs, day headings and times, following the newest while
 * at the bottom, the jump-to-newest button — with the user's replies placed among them when there are some. The
 * conversation screen and a background subagent's screen share it (`background-task-detail` D6).
 *
 * [listKey] keys what is open; [followAlso] lists anything else that, when it changes, should keep the newest row in
 * view while following; [empty] is drawn, centered, when there are no entries and no replies.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EntryList(
    listKey: String,
    entries: List<Entry>,
    modifier: Modifier,
    replies: List<Reply> = emptyList(),
    holding: (Reply) -> Boolean = { false },
    working: Boolean = false,
    followAlso: Any? = null,
    empty: @Composable BoxScope.() -> Unit = {},
) {
    if (entries.isEmpty() && replies.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center, content = empty)
        return
    }
    // Labels that change with time ("not in the conversation yet" after 30 s) need a clock while replies wait.
    val now by produceState(System.currentTimeMillis(), replies.isNotEmpty()) {
        while (replies.isNotEmpty()) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val clock = rememberClock()
    val list = ConversationTimes.place(ConversationTimes.rows(entries, replies, now, holding), clock.zone)
    // The phone's time format, 12- or 24-hour as it is set, in the clock's zone (D1).
    val context = LocalContext.current
    val timeFormat = remember(clock) { DateFormat.getTimeFormat(context).apply { timeZone = TimeZone.getTimeZone(clock.zone) } }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // What is open, by item key: a call that becomes a run's first keeps it, and it survives scrolling away (D7).
    val open = remember(listKey) { mutableStateMapOf<String, Boolean>() }
    // Follow the newest entry while at the bottom; stay put once the user has scrolled up (design D5).
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to state.canScrollForward }.collect { (scrolling, more) -> if (scrolling) follow = !more }
    }
    // Counted from the list being built: layoutInfo is a frame behind (D7).
    val count = list.size + if (working) 1 else 0
    // A growing run keeps its key, so follow the entries and replies themselves.
    val lastEntry = entries.lastOrNull()?.uuid to entries.size
    val lastReply = replies.lastOrNull()?.id
    // An offset past the end is clamped, so an expanded run taller than the screen still shows its newest call.
    suspend fun toNewest() = state.scrollToItem(count - 1, Int.MAX_VALUE)
    // A picture that finishes decoding makes its item taller: follow it too (`tool-result-content` D3).
    var picturesDrawn by remember { mutableIntStateOf(0) }
    LaunchedEffect(lastEntry, lastReply, working, followAlso, picturesDrawn) { if (follow && count > 0) toNewest() }
    // A list that gets shorter while following (a notice above it, the keyboard) keeps the newest in view
    // (`background-task-detail` task 3.2's finding).
    val latestCount by rememberUpdatedState(count)
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.viewportSize }.collect { if (follow && latestCount > 0) state.scrollToItem(latestCount - 1, Int.MAX_VALUE) }
    }
    val pictureDrawn: () -> Unit = remember { { picturesDrawn++ } }
    Box(modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalPictureDrawn provides pictureDrawn) {
            LazyColumn(Modifier.fillMaxSize(), state = state) {
                for (item in list) {
                    when (item) {
                        // A day's heading stays pinned at the top while its items scroll under it (D5).
                        is Line.Day -> stickyHeader(key = item.key) { DayHeading(ConversationTimes.dayWord(item.date, clock.today)) }
                        is Line.Of -> item(key = item.key) { ShownRow(item.shown, open, ConversationTimes.timeOf(item.shown)?.let { timeFormat.format(Date(it)) }) }
                        is Line.Mine -> item(key = item.key) { ReplyRow(item.reply, now, holding(item.reply)) }
                    }
                }
                if (working) item(key = "working") { WorkingRow() }
            }
        }
        if (!follow) {
            SmallFloatingActionButton(
                onClick = {
                    follow = true
                    scope.launch { if (count > 0) toNewest() }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) { Icon(SpekIcons.ArrowDown, stringResource(R.string.conversation_jump_to_newest)) }
        }
    }
}
