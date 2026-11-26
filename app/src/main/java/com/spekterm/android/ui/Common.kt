package com.spekterm.android.ui

import androidx.compose.ui.res.stringResource
import com.spekterm.android.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spekterm.android.desktop.SessionsView.RowState
import com.spekterm.android.service.Status
import com.spekterm.android.store.Announcements
import com.spekterm.android.ui.theme.spekColors

/**
 * A screen: its top bar and optional floating button, with the content kept clear of the system bars and the
 * keyboard. The background draws behind the bars (`ui-polish` D2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpekScaffold(
    topBar: @Composable (TopAppBarScrollBehavior) -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { topBar(scroll) },
        floatingActionButton = floatingActionButton,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content() }
    }
}

/** The top bar of a screen, with a back icon when there is a way back (D4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    title: String,
    scroll: TopAppBarScrollBehavior? = null,
    onBack: (() -> Unit)? = null,
    subtitle: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.invoke()
            }
        },
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(SpekIcons.Back, stringResource(R.string.common_back)) } },
        actions = { actions() },
        scrollBehavior = scroll,
        colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

/** The overflow button of a top bar or a row. */
@Composable
fun MoreButton(onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(SpekIcons.More, stringResource(R.string.common_more_options)) }
}

/** How serious a notice is; every notice states it (D5). */
enum class Tone { Info, Warning, Error }

/** A notice across the screen, with up to two optional actions. */
@Composable
fun Notice(text: String, tone: Tone, action: String? = null, onAction: () -> Unit = {}, second: String? = null, onSecond: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        Tone.Info -> colors.surfaceContainerHigh to colors.onSurface
        Tone.Warning -> colors.primaryContainer to colors.onPrimaryContainer
        Tone.Error -> colors.errorContainer to colors.onErrorContainer
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(container, MaterialTheme.shapes.medium)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            when (tone) {
                Tone.Info -> SpekIcons.Info
                Tone.Warning -> SpekIcons.Warning
                Tone.Error -> SpekIcons.Error
            },
            null,
            Modifier.size(18.dp),
            tint = content,
        )
        Text(text, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = content)
        if (action != null) TextButton(onClick = onAction) { Text(action, color = content, fontWeight = FontWeight.SemiBold) }
        if (second != null) TextButton(onClick = onSecond) { Text(second, color = content) }
    }
}

/**
 * A state's dot: filled, or hollow for dormant (D6); with [fill], a ring of [color] filled with [fill] — idle with work in
 * the background (`idle-in-background` D4).
 */
@Composable
fun StatusDot(color: Color, hollow: Boolean = false, size: Dp = 8.dp, modifier: Modifier = Modifier, fill: Color? = null) {
    Box(
        modifier
            .size(size)
            .then(
                when {
                    fill != null -> Modifier.background(fill, CircleShape).border(1.5.dp, color, CircleShape)
                    hollow -> Modifier.border(1.5.dp, color, CircleShape)
                    else -> Modifier.background(color, CircleShape)
                },
            ),
    )
}

/** Idle with work in the background: idle's ring with a translucent fill, as the desktop's (`idle-in-background` D4). */
@Composable
fun IdleBackgroundDot(modifier: Modifier = Modifier) {
    val working = spekColors.working
    StatusDot(working, modifier = modifier, fill = working.copy(alpha = 0.4f))
}

/**
 * A session's state at the end of its row or under a title: words, with emphasis by how much it needs the user
 * (D6, spec `app-appearance`). [RowState.NONE] on a running session is a dot only, labeled "Running". [inBackground]:
 * idle with work in the background (`idle-in-background` D4); [wrap]: its words wrap (the row), else one line ending in
 * an ellipsis (a title, the reply bar), its semantics keeping the whole words.
 */
@Composable
fun StateLabel(state: RowState, modifier: Modifier = Modifier, inBackground: Boolean = false, wrap: Boolean = false) {
    val spek = spekColors
    val colors = MaterialTheme.colorScheme
    when (state) {
        RowState.CHOICE -> Text(
            stringResource(R.string.state_choice),
            modifier
                .background(colors.primaryContainer, CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onPrimaryContainer,
        )
        RowState.READY -> DotText(stringResource(R.string.state_ready), spek.attention, spek.attention, FontWeight.SemiBold, modifier)
        RowState.BUSY -> DotText(stringResource(R.string.state_busy), spek.working, colors.onSurfaceVariant, FontWeight.Normal, modifier)
        RowState.IDLE -> if (inBackground) {
            Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IdleBackgroundDot()
                Text(
                    stringResource(R.string.state_idle_background),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Normal,
                    color = colors.onSurfaceVariant,
                    maxLines = if (wrap) Int.MAX_VALUE else 1,
                    overflow = if (wrap) TextOverflow.Clip else TextOverflow.Ellipsis,
                )
            }
        } else {
            DotText(stringResource(R.string.state_idle), spek.working, colors.onSurfaceVariant, FontWeight.Normal, modifier, hollow = true)
        }
        RowState.DORMANT -> Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusDot(spek.dormant, hollow = true)
            Text(stringResource(R.string.state_dormant), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        RowState.NONE -> {
            val running = stringResource(R.string.state_running)
            StatusDot(spek.working, modifier = modifier.semantics { contentDescription = running })
        }
    }
}

@Composable
private fun DotText(text: String, dot: Color, color: Color, weight: FontWeight, modifier: Modifier, hollow: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(dot, hollow)
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = weight, color = color)
    }
}

/**
 * [start], a state [label] and an optional [end] on one line (`idle-in-background` D4): the text beside the label —
 * [start] and [end] together — keeps the width it needs up to half the width they share with it, and the label the
 * rest, so a long state never leaves a name nothing and a short one cuts nothing. [end] shares the start's part the
 * same way. With [labelAtEnd] the label sits at the line's end, else right after [start].
 */
@Composable
fun ShareRow(
    start: @Composable () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    end: @Composable () -> Unit = {},
    spacing: Dp = 8.dp,
    labelAtEnd: Boolean = false,
) {
    Layout(listOf(start, label, end), modifier) { slots, constraints ->
        val gap = spacing.roundToPx()
        val (s, l, e) = slots.map { it.firstOrNull() }
        fun need(m: androidx.compose.ui.layout.Measurable?) = m?.maxIntrinsicWidth(constraints.maxHeight) ?: 0
        val present = listOfNotNull(s, l, e).size
        val gaps = gap * (present - 1).coerceAtLeast(0)
        val sNeed = need(s)
        val lNeed = need(l)
        val eNeed = need(e)
        val othersGap = if (s != null && e != null) gap else 0
        val othersNeed = sNeed + eNeed + othersGap
        val total = if (constraints.hasBoundedWidth) (constraints.maxWidth - gaps).coerceAtLeast(0) else othersNeed + lNeed
        val others = if (l == null) total else shareOf(total, othersNeed, lNeed)
        val labelW = (total - others).coerceAtLeast(0).coerceAtMost(if (constraints.hasBoundedWidth) Int.MAX_VALUE else lNeed)
        val inner = (others - othersGap).coerceAtLeast(0)
        val startW = if (e == null) inner else shareOf(inner, sNeed, eNeed)
        val endW = (inner - startW).coerceAtLeast(0)
        fun fit(w: Int) = Constraints(0, w, 0, constraints.maxHeight)
        val sp = s?.measure(fit(startW))
        val lp = l?.measure(fit(labelW))
        val ep = e?.measure(fit(endW))
        val height = listOfNotNull(sp, lp, ep).maxOfOrNull { it.height }?.coerceAtLeast(constraints.minHeight) ?: constraints.minHeight
        val width = if (labelAtEnd && constraints.hasBoundedWidth) constraints.maxWidth
        else listOfNotNull(sp, lp, ep).sumOf { it.width } + gaps
        layout(width.coerceIn(constraints.minWidth, if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE), height) {
            var x = 0
            fun place(p: androidx.compose.ui.layout.Placeable?) {
                if (p == null) return
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width + gap
            }
            place(sp)
            if (labelAtEnd) {
                place(ep)
                lp?.placeRelative(width - lp.width, (height - lp.height) / 2)
            } else {
                place(lp)
                place(ep)
            }
        }
    }
}

/** The width [aNeed]'s side keeps of [total] beside one needing [bNeed]: what it needs, up to half — or more when the other needs less. */
internal fun shareOf(total: Int, aNeed: Int, bNeed: Int): Int = minOf(aNeed, maxOf(total / 2, total - bNeed)).coerceIn(0, total)

/** A centered message filling the screen, with an icon above it. */
@Composable
fun CenteredMessage(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier = Modifier, below: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        below()
    }
}

/**
 * Why the phone is not connected, from what the connection status knows (`session-list`, "Say when the list is
 * not current"). [attached] is whether the desktop layer has a connection; the service may already be
 * connected while the layer is still catching up.
 */
fun notConnectedReason(status: Status, announcements: Announcements): UiText = UiText.Res(
    when {
        announcements.unsupported != null -> R.string.common_not_connected_unsupported
        announcements.identityChanged -> R.string.common_not_connected_identity
        announcements.connectionStopped -> R.string.common_not_connected_stopped
        status.remoteOff -> R.string.common_not_connected_remote_off
        status.state == Status.State.CONNECTING -> R.string.common_not_connected_connecting
        status.state == Status.State.WAITING -> R.string.common_not_connected_waiting
        status.state == Status.State.CONNECTED -> R.string.common_not_connected_catching_up
        else -> R.string.common_not_connected
    },
)
