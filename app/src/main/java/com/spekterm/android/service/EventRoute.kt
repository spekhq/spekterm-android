package com.spekterm.android.service

import com.spekterm.android.net.TaskContent

/**
 * Where the service sends an event of the authenticated connection (`addresses-and-mid-turn-replies` D4). A kind
 * the app does not know is ignored, never an error (`docs/remote-protocol.md` section 9, obligation 7).
 */
enum class EventRoute {
    ATTENTION,
    ADDRESSES,
    /** `relay.changed`: the desktop's current relay grant for this phone (`phone-relay` D5). */
    RELAY,
    DESKTOP,
    IGNORED;

    companion object {
        private val DESKTOP_KINDS = setOf("sessions.changed", "conversation.update", "conversation.wait", "conversation.ended", "conversation.status", "conversation.skills", "openspec.changed", "handoffs.changed", "inbox.changed",
            // A background task's content (`background-task-detail` D5).
            TaskContent.UPDATE, TaskContent.OUTPUT, TaskContent.ENDED,
        )

        fun of(kind: String): EventRoute = when (kind) {
            "attention" -> ATTENTION
            "addresses.changed" -> ADDRESSES
            "relay.changed" -> RELAY
            in DESKTOP_KINDS -> DESKTOP
            else -> IGNORED
        }
    }
}
