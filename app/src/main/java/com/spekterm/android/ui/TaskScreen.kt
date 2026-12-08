package com.spekterm.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spekterm.android.R
import com.spekterm.android.desktop.Desktop
import com.spekterm.android.desktop.TaskView
import com.spekterm.android.desktop.ToolView
import com.spekterm.android.net.BackgroundTask
import com.spekterm.android.net.SessionList
import kotlinx.coroutines.launch

/**
 * A background subagent's or shell's screen (`background-task-detail` D4): no reply bar and no focus, so reading a
 * task is not looking at the session. Its content is followed while the screen is visible; it is dropped by the route
 * when the screen leaves the back stack, not when the composition goes, so a recreated screen keeps what it showed.
 */
@Composable
fun TaskScreen(sessionId: String, taskId: String, kind: BackgroundTask.Kind, owner: String, onBack: () -> Unit) {
    val held by Desktop.task.collectAsStateWithLifecycle()
    val connected by Desktop.connected.collectAsStateWithLifecycle()
    val sessions by Desktop.sessions.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, owner, sessionId, taskId) {
        Desktop.openTask(owner, sessionId, taskId, kind)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> Desktop.showTask(owner, true)
                Lifecycle.Event.ON_STOP -> Desktop.showTask(owner, false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            Desktop.showTask(owner, false)
        }
    }
    val v = held?.takeIf { it.isFor(sessionId, taskId) }
    TaskPage(kind, v, connected, sessions.list, onBack)
}

/** The task screen's content, from what is held: [v] null before the open is applied. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskPage(
    kind: BackgroundTask.Kind,
    v: TaskView?,
    connected: Boolean,
    list: SessionList?,
    onBack: () -> Unit,
    contextFor: (TaskView, SessionList?) -> ToolContext = ::taskToolContext,
) {
    val title = stringResource(if (kind == BackgroundTask.Kind.AGENT) R.string.task_title_agent else R.string.task_title_shell)
    val label = v?.label
    SpekScaffold(
        topBar = { scroll ->
            TopBar(
                title,
                scroll = scroll,
                onBack = onBack,
                // As written, as plain text on one line; the whole of it stays in the node's text (`background-task-detail` D4).
                subtitle = label?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) } },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            TaskNotes(v, connected)
            when {
                v == null || (!v.delivered && v.end == null) && connected -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.task_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                v.agent -> AgentBody(v, remember(v.sessionId, v.taskId, list) { contextFor(v, list) }, Modifier.weight(1f))
                else -> ShellBody(v, Modifier.weight(1f))
            }
        }
    }
}

/** Why the content may be behind or stopped (`background-task-detail`, "Open a background task"). */
@Composable
private fun TaskNotes(v: TaskView?, connected: Boolean) {
    if (!connected) Notice(stringResource(R.string.common_not_connected), Tone.Warning)
    when (v?.end) {
        TaskView.End.NOT_RUNNING -> Notice(stringResource(R.string.task_not_running), Tone.Info)
        TaskView.End.ASLEEP -> Notice(stringResource(R.string.task_asleep), Tone.Info)
        TaskView.End.CLOSED -> Notice(stringResource(R.string.task_closed), Tone.Info)
        TaskView.End.WINDOW -> Notice(stringResource(R.string.conversation_no_window), Tone.Warning)
        TaskView.End.UNREADABLE -> Notice(stringResource(R.string.task_unreadable), Tone.Warning)
        null -> Unit
    }
    if (v != null && !v.listed) Notice(stringResource(R.string.task_not_listed), Tone.Info)
}

@Composable
private fun EarlierNotLoaded() {
    Text(
        stringResource(R.string.task_earlier_not_loaded),
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A subagent's tool context: nothing is read from the desktop by a result's id and no command is put into a field
 * (`background-task-detail` D6).
 */
internal fun taskToolContext(v: TaskView, list: SessionList?) =
    ToolContext(list, canReadFiles = false, sessionId = v.sessionId, imagesReadable = false, fromTask = true, runCommand = null) {}

/** A subagent's entries as the conversation shows them, without replies or the working row (D6). */
@Composable
private fun AgentBody(v: TaskView, ctx: ToolContext, modifier: Modifier) {
    Column(modifier) {
        if (v.truncated) EarlierNotLoaded()
        CompositionLocalProvider(LocalToolContext provides ctx) {
            EntryList("task:${v.sessionId}/${v.taskId}", v.entries, Modifier.weight(1f)) {
                Text(stringResource(R.string.conversation_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A shell's output (`background-task-detail` D7): its command in the tool view's command style, then its lines,
 * monospace and selectable, long ones split as the sent-file viewer splits them; at the end on open, following while
 * there, with the jump-to-newest button once scrolled up.
 */
@Composable
private fun ShellBody(v: TaskView, modifier: Modifier) {
    val lines = remember(v.output) { v.output.shown.flatMap { SentFileViewer.pieces(it) } }
    val notLoaded = v.truncated || v.output.dropped
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to state.canScrollForward }.collect { (scrolling, more) -> if (scrolling) follow = !more }
    }
    // The command, the "not loaded" line and the lines: the last item is the newest line.
    val head = (if (v.label != null) 1 else 0) + (if (notLoaded) 1 else 0)
    val count = head + lines.size.coerceAtLeast(1)
    suspend fun toEnd() = state.scrollToItem(count - 1, Int.MAX_VALUE)
    LaunchedEffect(count, lines.lastOrNull()) { if (follow) toEnd() }
    // A viewport that changes size after the first layout (insets, the keyboard) keeps the end in view while following.
    LaunchedEffect(state) { snapshotFlow { state.layoutInfo.viewportSize }.collect { if (follow && count > 0) toEnd() } }
    Box(modifier.fillMaxWidth()) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), state = state) {
                v.label?.let { command ->
                    item(key = "command") {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            PartBlock(stringResource(R.string.tool_label_command), command, ToolView.Role.INPUT, null, dollar = true)
                        }
                    }
                }
                if (notLoaded) item(key = "earlier") { EarlierNotLoaded() }
                if (lines.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.task_no_output),
                            Modifier.fillMaxWidth().padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    itemsIndexed(lines) { _, line ->
                        Text(
                            line,
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
        if (!follow) {
            SmallFloatingActionButton(
                onClick = {
                    follow = true
                    scope.launch { toEnd() }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) { Icon(SpekIcons.ArrowDown, stringResource(R.string.conversation_jump_to_newest)) }
        }
    }
}
