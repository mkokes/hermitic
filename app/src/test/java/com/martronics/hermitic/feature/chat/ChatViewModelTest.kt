package com.martronics.hermitic.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.martronics.hermitic.GatedSseResponseBody
import com.martronics.hermitic.core.data.ChatRunRepository
import com.martronics.hermitic.core.data.RunPhase
import com.martronics.hermitic.core.data.SessionRepository
import com.martronics.hermitic.core.data.dao.MessageDao
import com.martronics.hermitic.core.data.dao.SessionDao
import com.martronics.hermitic.core.data.entity.MessageEntity
import com.martronics.hermitic.core.data.entity.SessionEntity
import com.martronics.hermitic.core.network.HermesApiClient
import com.martronics.hermitic.core.network.HermesHeadersInterceptor
import com.martronics.hermitic.core.network.HermesSseClient
import com.martronics.hermitic.core.security.CredentialVault
import com.martronics.hermitic.core.security.SecretStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class ChatVmSecretStore : SecretStore {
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

private class VmFakeSessionDao : SessionDao {
    private val rows = MutableStateFlow<List<SessionEntity>>(emptyList())
    override fun observeAll(): Flow<List<SessionEntity>> = rows
    override fun observeByTitle(query: String): Flow<List<SessionEntity>> = rows
    override fun observeById(sessionId: String): Flow<SessionEntity?> =
        rows.map { list -> list.firstOrNull { it.id == sessionId } }
    override suspend fun getById(sessionId: String): SessionEntity? = rows.value.firstOrNull { it.id == sessionId }
    override suspend fun upsert(session: SessionEntity) { upsertAll(listOf(session)) }
    override suspend fun upsertAll(sessions: List<SessionEntity>) {
        val merged = rows.value.associateBy { it.id }.toMutableMap()
        sessions.forEach { merged[it.id] = it }
        rows.value = merged.values.toList()
    }
    override suspend fun deleteById(sessionId: String) {}
    override suspend fun deleteMissing(keepIds: List<String>) {}
    override suspend fun deleteAll() { rows.value = emptyList() }
}

private class VmFakeMessageDao : MessageDao {
    private val rows = MutableStateFlow<List<MessageEntity>>(emptyList())
    override fun observeForSession(sessionId: String): Flow<List<MessageEntity>> =
        rows.map { list -> list.filter { it.sessionId == sessionId }.sortedBy { it.sequenceIndex } }
    override suspend fun upsert(message: MessageEntity) { upsertAll(listOf(message)) }
    override suspend fun upsertAll(messages: List<MessageEntity>) {
        val merged = rows.value.associateBy { it.id }.toMutableMap()
        messages.forEach { merged[it.id] = it }
        rows.value = merged.values.toList()
    }
    override suspend fun deleteById(id: String) {
        rows.value = rows.value.filterNot { it.id == id }
    }
    override suspend fun deleteForSession(sessionId: String) {
        rows.value = rows.value.filterNot { it.sessionId == sessionId }
    }
    override suspend fun deleteAll() { rows.value = emptyList() }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var vault: CredentialVault
    private lateinit var sessionRepository: SessionRepository
    private lateinit var chatRunRepository: ChatRunRepository
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        server = MockWebServer()
        server.start()
        val store = ChatVmSecretStore().apply {
            putString("base_url", server.url("/").toString().trimEnd('/'))
            putString("api_server_key", "key-vm")
        }
        vault = CredentialVault(store)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(HermesHeadersInterceptor { vault.currentConfig() })
            .build()
        val json = Json { ignoreUnknownKeys = true }
        val apiClient = HermesApiClient(
            baseClient = okHttp,
            credentialVault = vault,
            mtlsSocketFactory = null,
            json = json,
        ).apply { enforceHttps = false }
        val sseClient = HermesSseClient(apiClient, json)
        sessionRepository = SessionRepository(apiClient, VmFakeSessionDao(), VmFakeMessageDao())
        chatRunRepository = ChatRunRepository(apiClient, sseClient, sessionRepository)
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun lateClarifySuccessDoesNotRevertCompletedRun() = runBlocking {
        // The SSE stream completes (run.completed) while the POST /clarify is still in flight,
        // reproducing the race where a late success must not rewind a terminal run.
        val streamGate = CountDownLatch(1)
        val clarifyResponseGate = CountDownLatch(1)
        val clarifyDispatched = CountDownLatch(1)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("/messages") ->
                        MockResponse().setResponseCode(200).setBody("""{"messages":[]}""")
                    path == "/v1/runs" ->
                        MockResponse().setResponseCode(202)
                            .setBody("""{"run_id":"run-1","status":"started"}""")
                    path == "/v1/runs/run-1/clarify" -> {
                        clarifyDispatched.countDown()
                        // Hold the HTTP response open until the stream has already finished.
                        clarifyResponseGate.await(10, TimeUnit.SECONDS)
                        MockResponse().setResponseCode(200)
                            .setBody("""{"run_id":"run-1","status":"running"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val gatedSse = Interceptor { chain ->
            val request = chain.request()
            if (request.url.encodedPath?.endsWith("/events") != true) return@Interceptor chain.proceed(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "text/event-stream")
                .body(
                    GatedSseResponseBody(
                        preEvents = """
                            event: tool.started
                            data: {"tool":"clarify","preview":"Asking user"}

                            event: clarify.request
                            data: {"request_id":"cl-1","execution_generation":2,"question":"Which env?","choices":["Staging","Prod"]}

                        """.trimIndent() + "\n",
                        postEvents = "event: run.completed\ndata: {\"output\":\"Final answer\"}\n\n",
                        gate = streamGate,
                    ),
                )
                .build()
        }
        val json = Json { ignoreUnknownKeys = true }
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(HermesHeadersInterceptor { vault.currentConfig() })
            .addInterceptor(gatedSse)
            .build()
        val apiClient = HermesApiClient(
            baseClient = okHttp,
            credentialVault = vault,
            mtlsSocketFactory = null,
            json = json,
        ).apply { enforceHttps = false }
        val vmRunRepository = ChatRunRepository(
            apiClient,
            HermesSseClient(apiClient, json),
            SessionRepository(apiClient, VmFakeSessionDao(), VmFakeMessageDao()),
        )

        val vm = ChatViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionId" to "s1")),
            sessionRepository = sessionRepository,
            chatRunRepository = vmRunRepository,
        )
        val collector = launch(testDispatcher) { vm.uiState.collect() }

        vm.onDraftChanged("Deploy release")
        vm.sendMessage()

        withTimeout(5_000) {
            vm.uiState.first { it.activeRun.phase == RunPhase.WAITING_CLARIFY }
        }

        vm.submitClarify("Staging")
        assertTrue("clarify POST should be in flight", clarifyDispatched.await(5, TimeUnit.SECONDS))

        // The run finishes on the stream while the HTTP response is still pending.
        streamGate.countDown()
        val completed = withTimeout(10_000) {
            vm.uiState.first { it.activeRun.phase == RunPhase.COMPLETED }
        }
        assertNull(completed.activeRun.pendingClarify)

        // Release the late success: a regression would flip the finished run back to STREAMING.
        clarifyResponseGate.countDown()
        delay(1_500)
        val finalState = vm.uiState.first()
        assertEquals(RunPhase.COMPLETED, finalState.activeRun.phase)
        assertNull(finalState.activeRun.pendingClarify)
        collector.cancel()
    }

    @Test
    fun filtersHiddenMessagesAndSupportsSteerAndSkipClarify() = runBlocking {
        var steerBody: String? = null
        var clarifyBody: String? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/capabilities" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"platform":"api-server","model":"claude","features":{"run_steer":true,"run_submission":true}}""",
                        )
                    path.contains("/messages") ->
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {"object":"list","session_id":"s1","data":[
                              {"id":1,"role":"assistant","content":"secret","display_kind":"hidden"},
                              {"id":2,"role":"assistant","content":"visible reply"}
                            ]}
                            """.trimIndent(),
                        )
                    path == "/v1/runs" ->
                        MockResponse().setResponseCode(202).setBody("""{"run_id":"run-2","status":"started"}""")
                    path == "/v1/runs/run-2/events" ->
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody(
                                """
                                event: clarify.request
                                data: {"prompt_id":"cl-2","execution_generation":1,"question":"Optional?"}

                                """.trimIndent() + "\n\n",
                            )
                            .setSocketPolicy(SocketPolicy.KEEP_OPEN)
                    path == "/v1/runs/run-2/steer" -> {
                        steerBody = request.body.readUtf8()
                        MockResponse().setResponseCode(200).setBody("""{"accepted":true}""")
                    }
                    path == "/v1/runs/run-2/clarify" -> {
                        clarifyBody = request.body.readUtf8()
                        MockResponse().setResponseCode(200).setBody("""{"run_id":"run-2","status":"resolved"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val vm = ChatViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionId" to "s1")),
            sessionRepository = sessionRepository,
            chatRunRepository = chatRunRepository,
        )
        val collector = launch(testDispatcher) { vm.uiState.collect() }

        val loaded = withTimeout(5_000) {
            vm.uiState.first { it.messages.isNotEmpty() && it.supportsSteer }
        }
        assertEquals(1, loaded.messages.size)
        assertEquals("visible reply", loaded.messages.first().content)
        assertFalse(loaded.messages.any { it.displayKind == "hidden" })

        vm.onDraftChanged("Initial task")
        vm.sendMessage()
        withTimeout(5_000) {
            vm.uiState.first { it.activeRun.phase == RunPhase.WAITING_CLARIFY }
        }

        vm.onDraftChanged("Steer direction")
        vm.steerRun()
        withTimeout(5_000) {
            vm.uiState.first { it.activeRun.lastSteeredText == "Steer direction" }
        }
        assertTrue(steerBody?.contains("Steer direction") == true)

        vm.skipClarify()
        withTimeout(5_000) {
            vm.uiState.first { it.activeRun.pendingClarify == null }
        }
        assertTrue(clarifyBody?.contains("\"answer\":\"\"") == true)
        collector.cancel()
    }
}
