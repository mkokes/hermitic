package com.martronics.hermitic.core.network

import com.martronics.hermitic.BuildConfig
import com.martronics.hermitic.core.security.ConnectionConfig
import com.martronics.hermitic.core.security.CredentialVault
import com.martronics.hermitic.core.security.SecretStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeStore : SecretStore {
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

class HermesApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var vault: CredentialVault
    private lateinit var client: HermesApiClient

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val store = FakeStore().apply {
            putString("base_url", server.url("/").toString().trimEnd('/'))
            putString("api_server_key", "test-key")
        }
        vault = CredentialVault(store)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(HermesHeadersInterceptor { vault.currentConfig() })
            .build()
        client = HermesApiClient(
            baseClient = okHttp,
            credentialVault = vault,
            mtlsSocketFactory = null,
            json = Json { ignoreUnknownKeys = true },
        ).apply {
            enforceHttps = false
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun checkHealthAndCapabilitiesSuccess() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "object": "hermes.api_server.capabilities",
                  "platform": "hermes-agent",
                  "model": "hermes-agent",
                  "features": {
                    "run_submission": true,
                    "run_approval": true,
                    "run_approval_response": true,
                    "runs_idempotency": {"supported": true, "durable": true, "retention_seconds": 3600},
                    "session_continuity_header": "X-Hermes-Session-Id"
                  },
                  "endpoints": {
                    "sessions": {"method": "GET", "path": "/api/sessions"},
                    "run_steer": {"method": "POST", "path": "/v1/runs/{run_id}/steer"}
                  }
                }
                """.trimIndent(),
            ),
        )

        val health = client.checkHealth()
        val caps = client.getCapabilities()
        assertEquals("ok", health.status)
        assertTrue(caps.featureBoolean("run_approval"))
        assertTrue(caps.supportsRunApproval)
        assertEquals("X-Hermes-Session-Id", caps.sessionContinuityHeader)
        assertEquals("GET", caps.endpoints["sessions"]?.method)
        assertEquals("/api/sessions", caps.endpoints["sessions"]?.path)
        val idempotency = caps.idempotencyCapabilities()!!
        assertEquals(
            true,
            (idempotency["supported"] as? JsonPrimitive)?.booleanOrNull,
        )
        assertEquals(
            3600,
            (idempotency["retention_seconds"] as? JsonPrimitive)?.contentOrNull?.toInt(),
        )
    }

    @Test
    fun getSessionMessagesPassesInlineImagesFalse() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"session_id":"s1","messages":[{"role":"user","content":"hi"}]}""",
            ),
        )

        val msgs = client.getSessionMessages("s1")
        assertEquals(1, msgs.size)
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("inline_images=false"))
    }

    @Test
    fun enforcesHttpsWhenEnabled() = runBlocking {
        client.enforceHttps = true
        val httpConfig = ConnectionConfig(
            baseUrl = "http://hermes.example.com:8642",
            apiServerKey = "k",
        )
        var thrown: Throwable? = null
        try {
            client.checkHealth(overrideConfig = httpConfig)
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is HermesApiError.CleartextBlocked)
    }

    @Test
    fun allowsLoopbackCleartextInDebugBuild() = runBlocking {
        org.junit.Assume.assumeTrue(BuildConfig.DEBUG)
        client.enforceHttps = true
        val loopbackUrl = server.url("/")
            .newBuilder()
            .host("127.0.0.1")
            .build()
            .toString()
            .trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        val health = client.checkHealth(overrideConfig = ConnectionConfig(baseUrl = loopbackUrl, apiServerKey = "k"))
        assertEquals("ok", health.status)
    }

    @Test
    fun listSessionsParsesDataEnvelopeAndLegacySessionsKey() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"object":"list","data":[{"id":"s1","title":"One","started_at":1700000000.0,"last_active":1700000100.0,"pinned":true}],"limit":30,"offset":0,"has_more":false}
                """,
            ),
        )
        val page = client.listSessions()
        assertEquals(1, page.items.size)
        assertEquals("s1", page.items.first().id)
        assertEquals(true, page.items.first().pinned)
        assertEquals(1700000000.0, page.items.first().startedAt)
        assertEquals(false, page.hasMore)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"sessions":[{"id":"s2","title":"Two"}],"has_more":true}""",
            ),
        )
        val legacy = client.listSessions()
        assertEquals(1, legacy.items.size)
        assertEquals("s2", legacy.items.first().id)
        assertEquals(true, legacy.hasMore)
    }

    @Test
    fun createAndUpdateSessionUnwrapSessionObject() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"object":"hermes.session","session":{"id":"s2","title":"New","message_count":0,"pinned":false}}""",
            ),
        )
        val created = client.createSession("New")
        assertEquals("s2", created.id)
        assertEquals("New", created.title)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"object":"hermes.session","session":{"id":"s2","title":"Renamed","pinned":true}}""",
            ),
        )
        val updated = client.updateSession("s2", title = "Renamed")
        assertEquals("Renamed", updated.title)
        assertEquals(true, updated.pinned)
    }

    @Test
    fun getSessionMessagesParsesDataEnvelopeIntegerIdsAndKind() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"object":"list","session_id":"s1","data":[{"id":7,"role":"user","content":"hi","timestamp":1700000000.5,"display_kind":"text"}],"pagination":{"returned":1}}
                """,
            ),
        )
        val messages = client.getSessionMessages("s1")
        assertEquals(1, messages.size)
        assertEquals("7", (messages.first().id as? JsonPrimitive)?.contentOrNull)
        assertEquals(1700000000.5, messages.first().timestamp)
        assertEquals("text", messages.first().displayKind)
    }
}
