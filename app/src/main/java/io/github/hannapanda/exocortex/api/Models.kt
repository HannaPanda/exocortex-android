package io.github.hannapanda.exocortex.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Only the fields the app uses. Unknown fields are ignored (API contract, section 2).

@Serializable
data class Workspace(
    val id: String,
    val name: String,
    val role: String? = null,
)

@Serializable
data class WorkspaceList(val workspaces: List<Workspace> = emptyList())

@Serializable
data class Conversation(
    val id: String,
    val workspaceId: String,
    val title: String? = null,
)

@Serializable
data class ConversationEnvelope(val conversation: Conversation)

/** No defaults: every field is sent, `documentId` as an explicit `null` (contract section 4). */
@Serializable
data class CreateConversationRequest(
    val workspaceId: String,
    val documentId: String?,
    val pageContextEnabled: Boolean,
)

@Serializable
data class SendMessageRequest(
    val content: String,
    val attachmentIds: List<String>? = null,
)

@Serializable
data class AiRun(
    val id: String,
    val status: String,
    val conversationId: String? = null,
    val resultText: String? = null,
    val errorCode: String? = null,
) {
    val runStatus: RunStatus get() = RunStatus.from(status)
}

/** Exactly one of [run] and [command] is set (API contract, section 4). */
@Serializable
data class SendMessageResponse(
    val run: AiRun? = null,
    val command: JsonObject? = null,
)

enum class RunStatus(val wire: String?, val terminal: Boolean) {
    PENDING("pending", false),
    RUNNING("running", false),
    COMPLETED("completed", true),
    FAILED("failed", true),
    CANCELLED("cancelled", true),
    TIMED_OUT("timed_out", true),

    /** A status this app version does not know. Treated as still running. */
    UNKNOWN(null, false),
    ;

    companion object {
        fun from(wire: String): RunStatus = entries.firstOrNull { it.wire == wire } ?: UNKNOWN
    }
}
