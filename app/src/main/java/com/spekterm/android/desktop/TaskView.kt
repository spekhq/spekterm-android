package com.spekterm.android.desktop

import com.spekterm.android.net.BackgroundTask
import com.spekterm.android.net.ConversationEnded
import com.spekterm.android.net.Entry
import com.spekterm.android.net.RemoteError
import com.spekterm.android.net.SessionList
import com.spekterm.android.net.TaskContent

/**
 * The one background task whose screen is open, held in memory only (`background-task-detail` D5): its kind and
 * label as they were when it was opened, and its content — a subagent's entries or a shell's output.
 */
data class TaskView(
    val sessionId: String,
    val taskId: String,
    /** [BackgroundTask.Kind.AGENT] or [BackgroundTask.Kind.SHELL]. */
    val kind: BackgroundTask.Kind,
    val label: String?,
    val watch: Watch = Watch.Idle,
    val entries: List<Entry> = emptyList(),
    val output: TaskOutput = TaskOutput(),
    /** The file position just past the last output applied; null before any. Never derived from text. */
    val next: Long? = null,
    /** The desktop sent only the end, or a gap left something out. */
    val truncated: Boolean = false,
    /** Content arrived at least once: before that the screen says it is loading, after it what is empty. */
    val delivered: Boolean = false,
    /** The session's last list holds the task. */
    val listed: Boolean = true,
    /** Why reading stopped, when it did; null while it reads or may read again. */
    val end: End? = null,
    /** A partial overlap asks for the watch to be sent again from [next] (D5). */
    val rewatch: Boolean = false,
) {
    enum class End {
        /** The session's agent is not running (`NOT_FOUND`, `exited`, a reason not known). */
        NOT_RUNNING,
        ASLEEP,
        CLOSED,

        /** The desktop's window went away; read again once a list has one. */
        WINDOW,

        /** Not among the desktop's tasks, its content not found or gone (`NO_TASK`, `gone`, another refusal). */
        UNREADABLE,
    }

    val agent: Boolean get() = kind == BackgroundTask.Kind.AGENT

    /** The resume point of its kind. */
    val afterUuid: String? get() = if (agent) entries.lastOrNull()?.uuid?.takeIf { it.isNotEmpty() } else null
    val afterOffset: Long? get() = if (agent) null else next

    /** Whether a watch may be sent now, by what this view holds; the screen being visible and connected is the caller's. */
    val watchable: Boolean get() = watch == Watch.Idle && end == null

    /** Whether a watch would resume rather than open. */
    val resuming: Boolean get() = afterUuid != null || afterOffset != null

    fun isFor(sessionId: String, taskId: String) = this.sessionId == sessionId && this.taskId == taskId

    companion object {
        /** Opening [task] of [sessionId]: only a subagent or a shell opens (D3). */
        fun open(sessionId: String, task: BackgroundTask): TaskView? =
            if (task.kind == BackgroundTask.Kind.AGENT || task.kind == BackgroundTask.Kind.SHELL) TaskView(sessionId, task.id, task.kind, task.label) else null
    }
}

/** Pure transitions of [TaskView] (`background-task-detail` D5). */
object TaskViews {
    fun requested(v: TaskView) = v.copy(watch = Watch.Requested, rewatch = false)

    fun answered(v: TaskView, errorCode: String?): TaskView = when (errorCode) {
        null -> if (v.watch == Watch.Requested) v.copy(watch = Watch.Watching) else v
        RemoteError.NOT_FOUND -> v.copy(watch = Watch.Idle, end = TaskView.End.NOT_RUNNING)
        else -> v.copy(watch = Watch.Refused(errorCode), end = TaskView.End.UNREADABLE)
    }

    /** The screen is no longer visible, or the watch was replaced: content kept. */
    fun unwatched(v: TaskView) = v.copy(watch = if (v.watch.active) Watch.Idle else v.watch, rewatch = false)

    fun disconnected(v: TaskView) = unwatched(v)

    /**
     * A subagent's entries. Every user entry is held as not typed by the user (D6): no one types into a subagent's
     * transcript. Applied while a watch is requested or running, so events sent before its answer count and those
     * of a watch already left do not.
     */
    fun updated(v: TaskView, u: TaskContent.Update): TaskView {
        if (!v.isFor(u.sessionId, u.taskId) || !v.watch.active || !v.agent) return v
        val events = u.events.map { if (it is Entry.User && !it.meta) it.copy(meta = true) else it }
        val (entries, truncated) = ConversationReducer.merged(v.entries, v.truncated, events, u.reset, u.truncated)
        return v.copy(entries = entries, truncated = truncated, delivered = true)
    }

    /** A shell's output, applied by its byte positions (D5). */
    fun output(v: TaskView, o: TaskContent.Output): TaskView {
        if (!v.isFor(o.sessionId, o.taskId) || !v.watch.active || v.agent) return v
        val held = v.next
        return when {
            // A start over (the desktop's open, a file replaced or shrunk), or the first delivery: replace.
            o.reset || held == null -> v.copy(output = TaskOutput().feed(o.data), next = o.next, truncated = o.truncated, delivered = true)
            o.offset == held -> v.copy(output = v.output.feed(o.data), next = o.next, truncated = v.truncated || o.truncated, delivered = true)
            // Already applied: a re-delivery.
            o.next <= held -> v
            // A gap or a partial overlap: never replace what is shown; read again from where it stands. A desktop
            // never leaves a gap within one watch (it sends `reset`), so either is an earlier watch's output arriving
            // late — answers and events reach [Desktop] by different paths, which do not keep their order.
            else -> v.copy(rewatch = true)
        }
    }

    /** The desktop ended the watch (D5); a reason not known reads as not running, as a conversation's does. */
    fun ended(v: TaskView, e: TaskContent.Ended): TaskView {
        if (!v.isFor(e.sessionId, e.taskId) || !v.watch.active) return v
        val end = when (e.reason) {
            ConversationEnded.WINDOW -> TaskView.End.WINDOW
            ConversationEnded.HIBERNATED -> TaskView.End.ASLEEP
            ConversationEnded.CLOSED -> TaskView.End.CLOSED
            TaskContent.Ended.GONE -> TaskView.End.UNREADABLE
            else -> TaskView.End.NOT_RUNNING
        }
        return v.copy(watch = Watch.Idle, end = end, rewatch = false)
    }

    /**
     * A session list arrived. Whether it still holds the task; a list with a window ends "window gone", so the watch
     * is sent again. A list with no window says nothing about the task.
     */
    fun listed(v: TaskView, list: SessionList): TaskView {
        if (!list.window) return v
        val session = list.sessions.firstOrNull { it.id == v.sessionId }
        val listed = session?.background.orEmpty().any { it.id == v.taskId }
        return v.copy(listed = listed, end = if (v.end == TaskView.End.WINDOW) null else v.end)
    }
}
