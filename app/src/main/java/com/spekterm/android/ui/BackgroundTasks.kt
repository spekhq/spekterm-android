package com.spekterm.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spekterm.android.R
import com.spekterm.android.desktop.SessionsView
import com.spekterm.android.net.BackgroundTask

/**
 * The work a session's agent runs in the background, at the top of its conversation (`background-tasks` D4): one line
 * that says how much, and, expanded, each task in the desktop's order within at most [maxHeight], scrolling past it, so
 * the cards and the composer below always keep their place. Labels are plain text (D5).
 *
 * With [canOpen] — the desktop offers reading a task and the connection is up — a subagent or a shell is a button that
 * opens its screen through [onOpen]; with [updateNeeded] — connected to a desktop that does not offer it — the note
 * says updating spekterm lets them open (`background-task-detail` D3).
 */
@Composable
internal fun BackgroundTasks(
    tasks: List<BackgroundTask>,
    expanded: Boolean,
    onToggle: () -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    canOpen: Boolean = false,
    updateNeeded: Boolean = false,
    onOpen: (BackgroundTask) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().testTag(BACKGROUND_TAG)) {
        Row(
            Modifier.fillMaxWidth().toggles(expanded, onToggle).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (expanded) SpekIcons.ExpandMore else SpekIcons.ChevronRight,
                null,
                Modifier.padding(end = 4.dp).size(18.dp),
                tint = colors.onSurfaceVariant,
            )
            Icon(SpekIcons.Shell, null, Modifier.padding(end = 8.dp).size(16.dp), tint = colors.onSurfaceVariant)
            Text(
                pluralStringResource(R.plurals.background_running, tasks.size, tasks.size),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 34.dp, end = 12.dp, bottom = 8.dp)
                    .testTag(BACKGROUND_LIST_TAG),
            ) {
                val openLabel = stringResource(R.string.background_open)
                for (task in tasks) {
                    val opens = canOpen && SessionsView.opens(task)
                    val row = if (opens) {
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = openLabel, role = Role.Button) { onOpen(task) }
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Row(row.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(SessionsView.backgroundKind(task.kind)), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            // As written, as plain text: no link, no markdown (obligation 15).
                            task.label?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                        }
                        if (opens) Icon(SpekIcons.ChevronRight, null, Modifier.padding(start = 8.dp).size(18.dp), tint = colors.onSurfaceVariant)
                    }
                }
                Text(stringResource(R.string.background_note), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (updateNeeded) {
                    Text(stringResource(R.string.background_update_to_open), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

internal const val BACKGROUND_TAG = "background-tasks"
internal const val BACKGROUND_LIST_TAG = "background-tasks-list"
