package com.martronics.hermitic

import androidx.test.platform.app.InstrumentationRegistry
import com.martronics.hermitic.core.network.HermesApiClient
import com.martronics.hermitic.core.network.HermesHeadersInterceptor
import com.martronics.hermitic.core.network.HermesSseClient
import com.martronics.hermitic.core.network.dto.RunStreamEvent
import com.martronics.hermitic.core.security.CredentialVault
import com.martronics.hermitic.core.security.SecretStore
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.util.UUID

private class SmokeSecretStore : SecretStore {
    private val map = mutableMapOf<String, Any>()
    override fun getString(key: String): String? = map[key] as? String
    override fun putString(key: String, value: String?) {
        if (value.isNullOrBlank()) map.remove(key) else map[key] = value
    }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = (map[key] as? Boolean) ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { map[key] = value }
    override fun getInt(key: String, defaultValue: Int): Int = (map[key] as? Int) ?: defaultValue
    override fun putInt(key: String, value: Int) { map[key] = value }
    override fun clear() { map.clear() }
}

/**
 * Opt-in end-to-end smoke test against a live Hermes API server over `adb reverse`.
 *
 * Skips unless instrumentation args `hermesUrl` and `hermesKey` are provided:
 * ```
 * ./gradlew.bat connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.hermesUrl=http://127.0.0.1:8642 \
 *   -Pandroid.testInstrumentationRunnerArguments.hermesKey=<API_SERVER_KEY>
 * ```
 */
class LiveHermesSmokeTest {

    @Test
    fun roundTripsHealthCapabilitiesSessionRunSseAndTranscript() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("hermesUrl").orEmpty().trim()
        val apiKey = args.getString("hermesKey").orEmpty().trim()
        Assume.assumeTrue(
            "Skipping LiveHermesSmokeTest: pass hermesUrl & hermesKey instrumentation args to run.",
            baseUrl.isNotEmpty() && apiKey.isNotEmpty(),
        )

        val store = SmokeSecretStore()
        val vault = CredentialVault(store)
        vault.saveConnection(rawBaseUrl = baseUrl, apiServerKey = apiKey)

        val json = Json { ignoreUnknownKeys = true }
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(HermesHeadersInterceptor { vault.currentConfig() })
            .build()
        val apiClient = HermesApiClient(
            baseClient = okHttp,
            credentialVault = vault,
            mtlsSocketFactory = null,
            json = json,
        )
        val sseClient = HermesSseClient(apiClient, json)

        val health = apiClient.checkHealth()
        assertEquals("ok", health.status)

        val caps = apiClient.getCapabilities()
        assertTrue(caps.supportsRuns)

        val created = apiClient.createSession(title = "Hermitic Smoke ${UUID.randomUUID().toString().take(8)}")
        try {
            val run = apiClient.createRun(
                input = "Reply with exactly: smoke ok",
                sessionId = created.id,
                idempotencyKey = UUID.randomUUID().toString(),
            )
            val events = sseClient.streamRunEvents(run.runId).toList()
            assertTrue(
                "Expected terminal run event, got: $events",
                events.any {
                    it is RunStreamEvent.RunCompleted ||
                        it is RunStreamEvent.RunIncomplete ||
                        it is RunStreamEvent.RunFailed
                },
            )
            val messages = apiClient.getSessionMessages(created.id)
            assertTrue("Expected persisted messages in transcript", messages.isNotEmpty())
        } finally {
            runCatching { apiClient.deleteSession(created.id) }
        }
    }
}