package com.spekterm.android.net

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The frames of a background task's content (`background-task-detail` D1; spekterm's `docs/remote-protocol.md`,
 * `tasks.watch`). Decoded by hand: a malformed event is null, never an exception, and a malformed entry inside an
 * update drops that entry only.
 */
object TaskContent {
    const val UPDATE = "tasks.update"
    const val OUTPUT = "tasks.output"
    const val ENDED = "tasks.ended"

    const val AGENT = "agent"
    const val SHELL = "shell"

    /** `tasks.update`: a background subagent's entries, in the conversation's shape. */
    data class Update(val sessionId: String, val taskId: String, val events: List<Entry>, val truncated: Boolean, val reset: Boolean)

    /**
     * `tasks.output`: a background shell's text for the file's bytes from [offset] to [next]. Positions are bytes in
     * the file, never derived from [data]'s length (the desktop cuts at character boundaries).
     */
    data class Output(val sessionId: String, val taskId: String, val offset: Long, val next: Long, val data: String, val truncated: Boolean, val reset: Boolean)

    /** `tasks.ended`: the reasons of `conversation.ended`, and `gone`. */
    data class Ended(val sessionId: String, val taskId: String, val reason: String) {
        companion object {
            const val GONE = "gone"
        }
    }

    fun update(element: JsonElement?): Update? {
        val o = element as? JsonObject ?: return null
        return Update(
            sessionId = o.string("sessionId") ?: return null,
            taskId = o.string("taskId") ?: return null,
            events = each(o["events"], Entry::decode),
            truncated = o.bool("truncated"),
            reset = o.bool("reset"),
        )
    }

    fun output(element: JsonElement?): Output? {
        val o = element as? JsonObject ?: return null
        val offset = o.long("offset")?.takeIf { it >= 0 } ?: return null
        val next = o.long("next")?.takeIf { it >= offset } ?: return null
        return Output(
            sessionId = o.string("sessionId") ?: return null,
            taskId = o.string("taskId") ?: return null,
            offset = offset,
            next = next,
            data = o.string("data") ?: return null,
            truncated = o.bool("truncated"),
            reset = o.bool("reset"),
        )
    }

    fun ended(element: JsonElement?): Ended? {
        val o = element as? JsonObject ?: return null
        return Ended(o.string("sessionId") ?: return null, o.string("taskId") ?: return null, o.string("reason") ?: return null)
    }

    /** The kind a `tasks.watch` answer states: [AGENT] or [SHELL]; anything else is null. */
    fun kind(answer: JsonElement?): String? = (answer as? JsonObject)?.string("kind")?.takeIf { it == AGENT || it == SHELL }
}
