package com.martronics.hermitic.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class CreateRunRequestDto(
    val input: String,
    @SerialName("session_id") val sessionId: String? = null,
    val instructions: String? = null,
    val model: String? = null,
    val provider: String? = null,
)

@Serializable
data class CreateRunResponseDto(
    @SerialName("run_id") val runId: String,
    val status: String,
    @SerialName("session_id") val sessionId: String? = null,
)

@Serializable
data class PendingControlDto(
    val kind: String? = null,
    val type: String? = null,
    @SerialName("prompt_id") val promptId: String? = null,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("execution_generation") val executionGeneration: Int = 0,
    val tool: String? = null,
    val command: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val edit: String? = null,
    @SerialName("timeout_s") val timeoutSeconds: Double? = null,
    val question: String? = null,
    val prompt: String? = null,
    val choices: List<String> = emptyList(),
    @SerialName("multi_select") val multiSelect: Boolean = false,
) {
    val effectiveRequestId: String
        get() = requestId ?: promptId.orEmpty()
}

@Serializable
data class RunUsageDto(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0,
    @SerialName("total_tokens") val totalTokens: Int = 0,
    @SerialName("cache_read_tokens") val cacheReadTokens: Int = 0,
    @SerialName("cache_write_tokens") val cacheWriteTokens: Int = 0,
)

@Serializable
data class RunRuntimeDto(
    val provider: String? = null,
    val model: String? = null,
    @SerialName("route_source") val routeSource: String? = null,
)

@Serializable
data class RunStatusResponseDto(
    @SerialName("object") val objectType: String? = null,
    @SerialName("run_id") val runId: String,
    val status: String,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("admission_id") val admissionId: String? = null,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
    val model: String? = null,
    val output: String? = null,
    val error: String? = null,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("pending_controls") val pendingControls: List<PendingControlDto> = emptyList(),
    @SerialName("pending_control") val pendingControl: PendingControlDto? = null,
    val usage: RunUsageDto? = null,
    val runtime: RunRuntimeDto? = null,
    @SerialName("shutdown_requested_at") val shutdownRequestedAt: Double? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    val completed: Boolean? = null,
    val partial: Boolean? = null,
    val interrupted: Boolean? = null,
    @SerialName("turn_exit_reason") val turnExitReason: String? = null,
    @SerialName("pending_steer") val pendingSteer: String? = null,
    val details: JsonElement? = null,
)

@Serializable
data class RunStopResponseDto(
    val status: String = "stopping",
)

@Serializable
data class RunApprovalRequestDto(
    @SerialName("request_id") val requestId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    val choice: String,
)

@Serializable
data class RunClarifyRequestDto(
    @SerialName("request_id") val requestId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    val answer: String,
)

/**
 * Response to `POST /v1/runs/{run_id}/approval`.
 *
 * The legacy gateway answers `{"object":"hermes.run.approval_response","run_id":...,"choice":...,"request_id":...,"resolved":1}`
 * (no `status`), while the authority path answers `{"run_id":...,"status":"resolved","prompt_id":...}`.
 * Both shapes are supported by the same DTO.
 */
@Serializable
data class RunApprovalResponseDto(
    @SerialName("object") val objectType: String? = null,
    @SerialName("run_id") val runId: String? = null,
    val choice: String? = null,
    @SerialName("request_id") val requestId: String? = null,
    val resolved: Int? = null,
    val status: String? = null,
    @SerialName("prompt_id") val promptId: String? = null,
)

/** Response to `POST /v1/runs/{run_id}/clarify`, same legacy/authority dual shape. */
@Serializable
data class RunClarifyResponseDto(
    @SerialName("object") val objectType: String? = null,
    @SerialName("run_id") val runId: String? = null,
    val answer: String? = null,
    val status: String? = null,
    @SerialName("prompt_id") val promptId: String? = null,
    val resolved: Int? = null,
)

/** Response to `POST /v1/runs/{run_id}/steer`: `{"object":"hermes.run.steer","run_id":...,"accepted":true}`. */
@Serializable
data class RunSteerResponseDto(
    @SerialName("object") val objectType: String? = null,
    @SerialName("run_id") val runId: String? = null,
    val accepted: Boolean? = null,
)

@Serializable
data class SteerRequestDto(
    @SerialName("input") val input: String,
)

@Serializable
data class ApiErrorDto(
    val error: String? = null,
    val code: String? = null,
    val detail: String? = null,
    val message: String? = null,
)
