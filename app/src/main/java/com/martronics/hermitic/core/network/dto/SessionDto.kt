package com.martronics.hermitic.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `/api/sessions` session resource, aligned with the live Hermes API server.
 *
 * Timestamps are epoch seconds (Double) on the wire: `started_at`, `ended_at` and `last_active`.
 * Legacy string timestamps (`created_at`, `updated_at`, `last_active_at`) are still accepted so
 * older/gateway builds keep working. Flags are nullable because they are optional in payloads.
 */
@Serializable
data class SessionDto(
    val id: String,
    val title: String? = null,
    val source: String? = null,
    val model: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("ended_at") val endedAt: Double? = null,
    @SerialName("last_active") val lastActive: Double? = null,
    @SerialName("last_active_at") val lastActiveAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val preview: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    val hidden: Boolean? = null,
    @SerialName("message_count") val messageCount: Int? = null,
    @SerialName("tool_call_count") val toolCallCount: Int? = null,
    @SerialName("estimated_cost_usd") val estimatedCostUsd: Double? = null,
    @SerialName("actual_cost_usd") val actualCostUsd: Double? = null,
    @SerialName("end_reason") val endReason: String? = null,
    @SerialName("parent_session_id") val parentSessionId: String? = null,
    @SerialName("has_system_prompt") val hasSystemPrompt: Boolean? = null,
)

/** Tolerates both the wrapped (`{"object":"hermes.session","session":{...}}`) and bare payloads. */
@Serializable
data class SessionResponseDto(
    @SerialName("object") val objectType: String? = null,
    val session: SessionDto? = null,
)

@Serializable
data class SessionListResponseDto(
    @SerialName("object") val objectType: String? = null,
    /** Live server envelope: `{"object":"list","data":[...],"limit":...,"offset":...,"has_more":...}` */
    val data: List<SessionDto> = emptyList(),
    /** Legacy/compat key kept for older gateways and local fixtures. */
    val sessions: List<SessionDto> = emptyList(),
    val total: Int? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    @SerialName("has_more") val hasMore: Boolean? = null,
    val pagination: JsonElement? = null,
) {
    val items: List<SessionDto>
        get() = if (data.isNotEmpty()) data else sessions
}

@Serializable
data class CreateSessionRequestDto(
    val title: String? = null,
)

@Serializable
data class UpdateSessionRequestDto(
    val title: String? = null,
    @SerialName("end_reason") val endReason: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    val hidden: Boolean? = null,
)

/**
 * `/api/sessions/{id}/messages` entry.
 *
 * `id` is a JSON integer on some builds and a string on others, so it stays a [JsonElement] and is
 * normalized to text by the repository. `timestamp` is epoch seconds (Double).
 */
@Serializable
data class MessageDto(
    val id: JsonElement? = null,
    val role: String,
    val content: JsonElement? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val timestamp: Double? = null,
    @SerialName("tool_name") val toolName: String? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("display_kind") val displayKind: String? = null,
    val reasoning: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
)

fun messageIdText(id: JsonElement?): String? = (id as? JsonPrimitive)?.contentOrNull

/** Accepts either the live `data` envelope or the legacy `messages` key. */
@Serializable
data class SessionMessagesResponseDto(
    @SerialName("object") val objectType: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    val data: List<MessageDto> = emptyList(),
    val messages: List<MessageDto> = emptyList(),
    val total: Int? = null,
    val pagination: JsonElement? = null,
) {
    val items: List<MessageDto>
        get() = if (data.isNotEmpty()) data else messages
}
