package com.martronics.hermitic.core.data

import com.martronics.hermitic.GatedSseResponseBody
import com.martronics.hermitic.core.data.dao.MessageDao
import com.martronics.hermitic.core.data.dao.SessionDao
import com.martronics.hermitic.core.data.entity.MessageEntity
import com.martronics.hermitic.core.data.entity.SessionEntity
import com.martronics.hermitic.core.network.HermesApiClient
import com.martronics.hermitic.core.network.HermesHeadersInterceptor
import com.martronics.hermitic.core.network.HermesSseClient
import com.martronics.hermitic.core.security.CredentialVault
import com.martronics.hermitic.core.security.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import okio.BufferedSource

private class ChatRepoSecretStore : SecretStore {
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

private class ChatFakeSessionDao : SessionDao {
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

private class ChatFakeMessageDao : MessageDao {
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

class ChatRunRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var vault: CredentialVault
    private lateinit var repository: ChatRunRepository

    private fun buildRepository(extraInterceptor: Interceptor? = null): ChatRunRepository {
        val clientBuilder = OkHttpClient.Builder()
            .addInterceptor(HermesHeadersInterceptor { vault.currentConfig() })
        extraInterceptor?.let { clientBuilder.addInterceptor(it) }
        val okHttp = clientBuilder.build()
        val json = Json { ignoreUnknownKeys = true }
        val apiClient = HermesApiClient(
            baseClient = okHttp,
            credentialVault = vault,
            mtlsSocketFactory = null,
            json = json,
        ).apply { enforceHttps = false }
        val sseClient = HermesSseClient(apiClient, json)
        val sessionRepo = SessionRepository(apiClient, ChatFakeSessionDao(), ChatFakeMessageDao())
        return ChatRunRepository(apiClient, sseClient, sessionRepo)
    }

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val store = ChatRepoSecretStore().apply {
            putString("base_url", server.url("/").toString().trimEnd('/'))
            putString("api_server_key", "key-chat")
        }
        vault = CredentialVault(store)
        repository = buildRepository()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun recoversFromSseDropViaRunPollAndRefreshesTranscript() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"run_id":"run-99","status":"started"}"""))
        // Dropped SSE connection before terminal event
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("event: assistant.delta\ndata: {\"delta\":\"Partial\"}\n\n")
                .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END),
        )
        // Reconcile poll returns completed
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"run_id":"run-99","status":"completed","output":"Partial complete"}"""),
        )
        // Transcript refresh
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"messages":[{"id":"m1","role":"user","content":"hi"},{"id":"m2","role":"assistant","content":"Partial complete"}]}"""),
        )

        repository.sendPrompt("s1", "hi", idempotencyKey = "idem-123")

        val completed = withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.COMPLETED }
        }
        assertEquals("run-99", completed.runId)
        assertTrue(completed.streamedText.contains("Partial"))

        val createReq = server.takeRequest()
        assertEquals("idem-123", createReq.getHeader("Idempotency-Key"))
    }

    @Test
    fun handles409ConflictOnStaleApprovalCleanly() = runBlocking {
        val approvalAttempted = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/runs" ->
                        MockResponse().setResponseCode(202).setBody("""{"run_id":"run-50","status":"started"}""")
                    path == "/v1/runs/run-50/events" ->
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody("event: approval.request\ndata: {\"request_id\":\"p1\",\"execution_generation\":4,\"tool\":\"terminal\"}\n\n")
                    path == "/v1/runs/run-50/approval" -> {
                        approvalAttempted.set(true)
                        MockResponse()
                            .setResponseCode(409)
                            .setBody("""{"code":"stale_generation","detail":"Already resolved"}""")
                    }
                    path == "/v1/runs/run-50" ->
                        if (approvalAttempted.get()) {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""{"run_id":"run-50","status":"completed","output":"Resolved elsewhere"}""")
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""{"run_id":"run-50","status":"waiting_for_approval","pending_controls":[{"kind":"approval","request_id":"p1","execution_generation":4,"tool":"terminal"}]}""")
                        }
                    path.contains("/messages") ->
                        MockResponse().setResponseCode(200).setBody("""{"messages":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        repository.sendPrompt("s1", "run command", idempotencyKey = "idem-50")
        withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.WAITING_APPROVAL }
        }

        repository.submitApproval("once")
        val settled = withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.COMPLETED }
        }
        assertNull(settled.pendingApproval)
        assertTrue(settled.errorMessage?.contains("stale_generation") == true)
    }

    @Test
    fun handlesStopAndIncompleteIterationBudget() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"run_id":"run-budget","status":"started"}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                    """
                    event: assistant.delta
                    data: {"delta":"Found 3 files before limit."}

                    event: run.completed
                    data: {"output":"Found 3 files before limit.","error_code":"iteration_budget_exhausted"}

                    """.trimIndent() + "\n\n",
                ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"messages":[]}"""))

        repository.sendPrompt("s1", "scan repo", idempotencyKey = "idem-budget")
        val incomplete = withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.INCOMPLETE }
        }
        assertTrue(incomplete.isIncompleteBudgetExhausted)
        assertEquals("Found 3 files before limit.", incomplete.streamedText)
    }

    @Test
    fun surfacesCloudflareHtmlRedirectOnSseStream() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"run_id":"run-cf","status":"started"}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .addHeader("Content-Type", "text/html")
                .setBody("<html><title>Cloudflare Access</title></html>"),
        )

        repository.sendPrompt("s1", "hello", idempotencyKey = "idem-cf")
        val failed = withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.FAILED }
        }
        assertTrue(failed.errorMessage?.contains("Cloudflare Access") == true)
    }

    @Test
    fun stopActiveRunTransitionsToCancelled() = runBlocking {
        val stopRequested = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/runs" ->
                        MockResponse().setResponseCode(202).setBody("""{"run_id":"run-stop","status":"started"}""")
                    path == "/v1/runs/run-stop/events" ->
                        if (stopRequested.get()) {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "text/event-stream")
                                .setBody("event: run.cancelled\ndata: {}\n\n")
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "text/event-stream")
                                .setBody("event: assistant.delta\ndata: {\"delta\":\"Working...\"}\n\n")
                        }
                    path == "/v1/runs/run-stop/stop" -> {
                        stopRequested.set(true)
                        MockResponse().setResponseCode(200).setBody("""{"status":"stopping"}""")
                    }
                    path == "/v1/runs/run-stop" ->
                        if (stopRequested.get()) {
                            MockResponse().setResponseCode(200).setBody("""{"run_id":"run-stop","status":"cancelled"}""")
                        } else {
                            MockResponse().setResponseCode(200).setBody("""{"run_id":"run-stop","status":"running"}""")
                        }
                    path.contains("/messages") ->
                        MockResponse().setResponseCode(200).setBody("""{"messages":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        repository.sendPrompt("s1", "long task", idempotencyKey = "idem-stop")
        withTimeout(5_000) {
            repository.activeRun.first { it.streamedText.isNotEmpty() }
        }

        repository.stopActiveRun()
        val cancelled = withTimeout(5_000) {
            repository.activeRun.first { it.phase == RunPhase.CANCELLED }
        }
        assertEquals("run-stop", cancelled.runId)
    }

    @Test
    fun lateApprovalSuccessDoesNotRevertCompletedRun() = runBlocking {
        val preCompletionGate = CountDownLatch(1)
        val approvalResponseGate = CountDownLatch(1)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/runs" -> MockResponse().setResponseCode(202)
                        .setBody("""{"run_id":"run-race","status":"started"}""")

                    path == "/v1/runs/run-race/approval" -> {
                        approvalResponseGate.await()
                        MockResponse().setResponseCode(200).setBody("""{"status":"accepted"}""")
                    }

                    path == "/v1/runs/run-race" -> MockResponse().setResponseCode(200)
                        .setBody("""{"run_id":"run-race","status":"completed","output":"done"}""")

                    path.contains("/messages") -> MockResponse().setResponseCode(200)
                        .setBody("""{"messages":[]}""")

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        // The SSE stream emits the approval request, then holds the terminal run.completed
        // event until the test releases it, so the HTTP approval is guaranteed to be in flight.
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
                                // Only the approval request: the phase must stay WAITING_APPROVAL until the
                                // test releases the stream, so the collector observes it deterministically
                                // (a following assistant.delta would move the phase to STREAMING and race
                                // the collector's observation of the intermediate state).
                                preEvents = """
                                    event: approval.request
                                    data: {"request_id":"p1","execution_generation":4,"tool":"terminal"}

                                """.trimIndent() + "\n",
                                postEvents = "event: run.completed\ndata: {\"output\":\"done\"}\n\n",
                                gate = preCompletionGate,
                            ),
                        )
                        .build()
                }

        val raceRepository = buildRepository(gatedSse)

        raceRepository.sendPrompt("s1", "needs approval", idempotencyKey = "idem-race")
        withTimeout(15_000) { raceRepository.activeRun.first { it.phase == RunPhase.WAITING_APPROVAL } }

        raceRepository.submitApproval("once")

        // Wait until the approval POST is actually in flight.
        withTimeout(15_000) {
            while (server.takeRequest(100, TimeUnit.MILLISECONDS)?.path?.endsWith("/approval") != true) {
                // keep waiting
            }
        }

        // The stream reports completion while the HTTP approval is still unanswered.
        preCompletionGate.countDown()
        withTimeout(15_000) { raceRepository.activeRun.first { it.phase == RunPhase.COMPLETED } }

        // Release the late HTTP success: a regression would flip the finished run back to STREAMING.
        approvalResponseGate.countDown()
        delay(2_500)

        val finalRun = raceRepository.activeRun.first()
        assertEquals(RunPhase.COMPLETED, finalRun.phase)
        assertNull(finalRun.pendingApproval)
        assertNull(finalRun.submittingApprovalChoice)
    }

    @Test
    fun clearsLiveBubbleWhenFinalAssistantMessageIsPersisted() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/runs" -> MockResponse().setResponseCode(202)
                        .setBody("""{"run_id":"run-dup","status":"started"}""")

                    path == "/v1/runs/run-dup/events" -> MockResponse().setResponseCode(200)
                        .addHeader("Content-Type", "text/event-stream")
                        .setBody(
                            """
                            event: tool.started
                            data: {"tool":"terminal","preview":"ls"}

                            event: tool.completed
                            data: {"tool":"terminal","duration":0.4,"preview":"file1.txt"}

                            event: assistant.delta
                            data: {"delta":"Done."}

                            event: run.completed
                            data: {"output":"Done."}

                            """.trimIndent() + "\n",
                        )

                    path.contains("/messages") -> MockResponse().setResponseCode(200)
                        .setBody(
                            """
                            {"messages":[
                                {"id":"m1","role":"user","content":"list files"},
                                {"id":"m2","role":"tool","content":"file1.txt","tool_name":"terminal"},
                                {"id":"m3","role":"assistant","content":"Done."}
                            ]}
                            """.trimIndent(),
                        )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        repository.sendPrompt("s1", "list files", idempotencyKey = "idem-dup")
        val completed = withTimeout(5_000) { repository.activeRun.first { it.phase == RunPhase.COMPLETED } }

        assertEquals("", completed.streamedText)
        assertEquals("", completed.interimText)
        assertTrue(completed.tools.isEmpty())
    }

    @Test
    fun clearsLiveBubbleOnCancelWhenPersistedReplyMatches() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/runs" -> MockResponse().setResponseCode(202)
                        .setBody("""{"run_id":"run-cancel","status":"started"}""")

                    path == "/v1/runs/run-cancel/events" -> MockResponse().setResponseCode(200)
                        .addHeader("Content-Type", "text/event-stream")
                        .setBody(
                            """
                            event: assistant.delta
                            data: {"delta":"Partial answer before cancel."}

                            event: run.cancelled
                            data: {}

                            """.trimIndent() + "\n",
                        )

                    path.contains("/messages") -> MockResponse().setResponseCode(200)
                        .setBody(
                            """
                            {"messages":[
                                {"id":"m1","role":"user","content":"do the thing"},
                                {"id":"m2","role":"assistant","content":"Partial answer before cancel."}
                            ]}
                            """.trimIndent(),
                        )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        repository.sendPrompt("s1", "do the thing", idempotencyKey = "idem-cancel")
        val cancelled = withTimeout(5_000) { repository.activeRun.first { it.phase == RunPhase.CANCELLED } }

        assertEquals("", cancelled.streamedText)
        assertTrue(cancelled.tools.isEmpty())
    }
}
