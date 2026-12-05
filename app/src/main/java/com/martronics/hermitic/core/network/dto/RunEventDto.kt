package com.martronics.hermitic.core.network.dto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

sealed interface RunStreamEvent {
    data class AssistantDelta(val text: String) : RunStreamEvent
    data class AssistantCommentary(val text: String, val alreadyStreamed: Boolean) : RunStreamEvent
    data class ToolStarted(val tool: String, val preview: String) : RunStreamEvent
    data class ToolCompleted(
        val tool: String,
        val durationSeconds: Double?,
        val error: Boolean,
        val preview: String,
    ) : RunStreamEvent

    data class SubagentStarted(val delegationId: String?, val goal: String?) : RunStreamEvent
    data class SubagentCompleted(
        val delegationId: String?,
        val status: String?,
        val summary: String?,
    ) : RunStreamEvent

    data class ApprovalRequested(
        val requestId: String,
        val executionGeneration: Int,
        val tool: String?,
        val command: String?,
        val summary: String?,
        val description: String? = null,
        val edit: String? = null,
        val timeoutSeconds: Double? = null,
        val choices: List<String> = emptyList(),
    ) : RunStreamEvent

    data class ClarifyRequested(
        val requestId: String,
        val executionGeneration: Int,
        val question: String,
        val choices: List<String>,
        val multiSelect: Boolean = false,
    ) : RunStreamEvent

    /** Server could not replay from the client's Last-Event-ID; re-sync run + transcript. */
    data class RunReplayTruncated(val runId: String? = null) : RunStreamEvent

    data class ApprovalSettled(val requestId: String, val executionGeneration: Int = 0) : RunStreamEvent
    data class ClarifySettled(val requestId: String, val executionGeneration: Int = 0) : RunStreamEvent

    data class ReasoningAvailable(val text: String?) : RunStreamEvent
    data class RunSteered(val text: String?) : RunStreamEvent

    data class RunCompleted(val output: String?, val errorCode: String?) : RunStreamEvent
    data class RunIncomplete(
        val output: String?,
        val errorCode: String?,
        val reason: String? = null,
    ) : RunStreamEvent
    data class RunFailed(
        val error: String,
        val partial: Boolean = false,
        val reason: String? = null,
    ) : RunStreamEvent
    data object RunCancelled : RunStreamEvent
    data class RunInterrupted(val error: String?) : RunStreamEvent
    data class StreamDisconnected(val cause: Throwable?) : RunStreamEvent
}

object RunEventParser {

    fun parse(eventType: String?, rawData: String, json: Json): RunStreamEvent? {
        val trimmed = rawData.trim()
        if (trimmed.isEmpty() || trimmed == "[DONE]") return null

        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            ?: JsonObject(emptyMap())
        val resolvedType = eventType?.takeIf { it.isNotBlank() }
            ?: obj.str("type")
            ?: obj.str("event")
            ?: return null

        return when (resolvedType) {
            "assistant.delta", "message.delta", "response.output_text.delta" -> {
                val text = obj.str("delta") ?: obj.str("text") ?: ""
                if (text.isEmpty()) null else RunStreamEvent.AssistantDelta(text)
            }

            "assistant.commentary", "message.interim" -> {
                val text = obj.str("text") ?: ""
                val already = obj.bool("already_streamed") ?: false
                if (text.isEmpty()) null else RunStreamEvent.AssistantCommentary(text, already)
            }

            "tool.started", "hermes.tool.progress" -> {
                val tool = obj.str("tool") ?: obj.str("name") ?: "tool"
                val preview = obj.str("preview") ?: obj.str("arguments") ?: ""
                RunStreamEvent.ToolStarted(tool = tool, preview = preview)
            }

            "tool.completed", "tool.failed" -> {
                val tool = obj.str("tool") ?: obj.str("name") ?: "tool"
                val isFailed = resolvedType == "tool.failed" || (obj.bool("error") == true)
                val duration = obj.double("duration")
                val preview = obj.str("preview") ?: obj.str("output") ?: obj.str("error_message") ?: ""
                RunStreamEvent.ToolCompleted(
                    tool = tool,
                    durationSeconds = duration,
                    error = isFailed,
                    preview = preview,
                )
            }

            "subagent.start" -> RunStreamEvent.SubagentStarted(
                delegationId = obj.str("delegation_id"),
                goal = obj.str("goal") ?: obj.str("summary"),
            )

            "subagent.complete" -> RunStreamEvent.SubagentCompleted(
                delegationId = obj.str("delegation_id"),
                status = obj.str("status"),
                summary = obj.str("summary"),
            )

            "approval.request" -> {
                val reqId = obj.str("request_id") ?: obj.str("prompt_id") ?: return null
                val gen = obj.int("execution_generation") ?: 0
                RunStreamEvent.ApprovalRequested(
                    requestId = reqId,
                    executionGeneration = gen,
                    tool = obj.str("tool"),
                    command = obj.str("command"),
                    summary = obj.str("summary") ?: obj.str("description"),
                    description = obj.str("description"),
                    edit = obj.str("edit"),
                    timeoutSeconds = obj.double("timeout_s"),
                    choices = stringList(obj["choices"]),
                )
            }

            "clarify.request" -> {
                val reqId = obj.str("request_id") ?: obj.str("prompt_id") ?: return null
                val gen = obj.int("execution_generation") ?: 0
                RunStreamEvent.ClarifyRequested(
                    requestId = reqId,
                    executionGeneration = gen,
                    question = obj.str("question") ?: obj.str("prompt") ?: "Clarification needed",
                    choices = stringList(obj["choices"]),
                    multiSelect = obj.bool("multi_select") ?: false,
                )
            }

            "approval.settled" -> {
                val reqId = obj.str("request_id") ?: obj.str("prompt_id") ?: return null
                RunStreamEvent.ApprovalSettled(
                    requestId = reqId,
                    executionGeneration = obj.int("execution_generation") ?: 0,
                )
            }

            "clarify.settled" -> {
                val reqId = obj.str("request_id") ?: obj.str("prompt_id") ?: return null
                RunStreamEvent.ClarifySettled(
                    requestId = reqId,
                    executionGeneration = obj.int("execution_generation") ?: 0,
                )
            }

            "reasoning.available" -> RunStreamEvent.ReasoningAvailable(
                text = obj.str("text") ?: obj.str("reasoning") ?: obj.str("content"),
            )

            "run.steered" -> RunStreamEvent.RunSteered(
                text = obj.str("input") ?: obj.str("text") ?: obj.str("message"),
            )

            "replay.truncated" -> RunStreamEvent.RunReplayTruncated(
                runId = obj.str("run_id") ?: obj.str("id"),
            )

            "run.completed", "response.completed" -> RunStreamEvent.RunCompleted(
                output = obj.str("output"),
                errorCode = obj.str("error_code"),
            )

            "run.incomplete", "response.incomplete" -> RunStreamEvent.RunIncomplete(
                output = obj.str("output"),
                errorCode = obj.str("error_code") ?: "iteration_budget_exhausted",
                reason = obj.str("turn_exit_reason"),
            )

            "run.failed", "response.failed" -> {
                val error = obj.str("error") ?: obj.str("message") ?: "Run failed"
                val partial = obj.bool("partial") ?: false
                val reason = obj.str("turn_exit_reason")
                if (partial) {
                    RunStreamEvent.RunIncomplete(
                        output = obj.str("output"),
                        errorCode = obj.str("error_code") ?: "run_failed",
                        reason = reason ?: "partial_failure",
                    )
                } else {
                    RunStreamEvent.RunFailed(error = error, partial = partial, reason = reason)
                }
            }

            "run.cancelled", "response.cancelled" -> RunStreamEvent.RunCancelled

            "run.interrupted" -> RunStreamEvent.RunInterrupted(
                error = obj.str("error"),
            )

            else -> null
        }
    }

    /** Last SSE id seen for [runId]; used as `Last-Event-ID` when the stream is re-established. */
    fun seqOf(rawData: String): String? {
        val obj = runCatching { Json.parseToJsonElement(rawData.trim()) as? JsonObject }.getOrNull() ?: return null
        val seq = obj["seq"] as? JsonPrimitive ?: return null
        return seq.contentOrNull
    }

    private fun stringList(element: kotlinx.serialization.json.JsonElement?): List<String> =
        (element as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull
}