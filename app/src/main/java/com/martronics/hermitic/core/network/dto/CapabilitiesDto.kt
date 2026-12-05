package com.martronics.hermitic.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

@Serializable
data class HealthResponseDto(
    val status: String = "unknown",
)

@Serializable
data class AuthCapabilityDto(
    val type: String = "bearer",
    val required: Boolean = true,
)

/**
 * One entry of the `/v1/capabilities` `endpoints` table: the advertised method + path for a
 * named operation. The live server sends `{"method": "GET", "path": "/api/sessions"}`.
 */
@Serializable
data class EndpointCapabilityDto(
    val method: String? = null,
    val path: String? = null,
)

/**
 * `/v1/capabilities` payload.
 *
 * `features` is deliberately heterogeneous: most flags are JSON booleans, but
 * `runs_idempotency` is an object (`supported`/`durable`/`retention_seconds`) and
 * `session_continuity_header` is a header-name string. Callers should go through the typed
 * accessors rather than assuming `Map<String, Boolean>`.
 */
@Serializable
data class CapabilitiesResponseDto(
    @SerialName("object") val objectType: String = "",
    val platform: String = "",
    val model: String = "",
    val auth: AuthCapabilityDto? = null,
    val features: Map<String, JsonElement> = emptyMap(),
    val endpoints: Map<String, EndpointCapabilityDto> = emptyMap(),
) {
    fun featureBoolean(name: String): Boolean =
        (features[name] as? JsonPrimitive)?.booleanOrNull ?: false

    fun featureString(name: String): String? {
        val primitive = features[name] as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        return primitive.contentOrNull?.trim()?.ifEmpty { null }
    }

    fun featureObject(name: String): Map<String, JsonElement>? {
        val element = features[name] ?: return null
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return null
        return obj.mapValues { (_, value) -> value }
    }

    fun idempotencyCapabilities(): Map<String, JsonElement>? = featureObject("runs_idempotency")

    /** True when the server advertises the legacy `run_approval` flag or the authority `run_approval_response` flag. */
    val supportsRunApproval: Boolean
        get() = featureBoolean("run_approval") || featureBoolean("run_approval_response")

    val supportsRuns: Boolean
        get() = featureBoolean("run_submission")

    val supportsSteer: Boolean
        get() = featureBoolean("run_steer")

    val supportsApprovalEvents: Boolean
        get() = featureBoolean("approval_events")

    /** Value of `X-Hermes-Session-Id`-style continuity header advertised by the server. */
    val sessionContinuityHeader: String?
        get() = featureString("session_continuity_header")?.takeIf { it.isNotBlank() }
}