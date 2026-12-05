package com.martronics.hermitic.core.network.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunEventParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesApprovalRequestDetailsAndChoices() {
        val event = RunEventParser.parse(
            "approval.request",
            """
            {"request_id":"p1","execution_generation":3,"tool":"terminal","command":"rm -rf /tmp/x",
             "description":"Delete temporary build files","edit":"/tmp/x","timeout_s":12.5,
             "choices":["allow","deny"]}
            """.trimIndent(),
            json,
        ) as RunStreamEvent.ApprovalRequested

        assertEquals("p1", event.requestId)
        assertEquals(3, event.executionGeneration)
        assertEquals("terminal", event.tool)
        assertEquals("rm -rf /tmp/x", event.command)
        assertEquals("Delete temporary build files", event.description)
        assertEquals("/tmp/x", event.edit)
        assertEquals(12.5, event.timeoutSeconds!!, 0.001)
        assertEquals(listOf("allow", "deny"), event.choices)
    }

    @Test
    fun parsesClarifyMultiSelect() {
        val event = RunEventParser.parse(
            "clarify.request",
            """{"prompt_id":"c1","execution_generation":1,"question":"Pick locales",
                "choices":["en","de"],"multi_select":true}""",
            json,
        ) as RunStreamEvent.ClarifyRequested

        assertEquals("c1", event.requestId)
        assertTrue(event.multiSelect)
        assertEquals(listOf("en", "de"), event.choices)
    }

    @Test
    fun parsesSettledReasoningSteerAndReplayTruncated() {
        val settled = RunEventParser.parse(
            "approval.settled",
            """{"request_id":"p1","execution_generation":3,"choice":"allow"}""",
            json,
        ) as RunStreamEvent.ApprovalSettled
        assertEquals("p1", settled.requestId)
        assertEquals(3, settled.executionGeneration)

        val clarifySettled = RunEventParser.parse(
            "clarify.settled",
            """{"prompt_id":"c1","execution_generation":1}""",
            json,
        ) as RunStreamEvent.ClarifySettled
        assertEquals("c1", clarifySettled.requestId)

        val reasoning = RunEventParser.parse("reasoning.available", """{"text":"thinking"}""", json)
            as RunStreamEvent.ReasoningAvailable
        assertEquals("thinking", reasoning.text)

        val steered = RunEventParser.parse("run.steered", """{"input":"be terse"}""", json)
            as RunStreamEvent.RunSteered
        assertEquals("be terse", steered.text)

        val truncated = RunEventParser.parse("replay.truncated", """{"run_id":"r1","from":5}""", json)
            as RunStreamEvent.RunReplayTruncated
        assertEquals("r1", truncated.runId)
    }

    @Test
    fun mapsPartialFailedRunToIncompleteWithReason() {
        val event = RunEventParser.parse(
            "run.failed",
            """{"partial":true,"output":"half done","error":"boom","turn_exit_reason":"max_iterations"}""",
            json,
        ) as RunStreamEvent.RunIncomplete

        assertEquals("half done", event.output)
        assertEquals("max_iterations", event.reason)
    }

    @Test
    fun mapsCleanFailedRunToFailed() {
        val event = RunEventParser.parse("run.failed", """{"error":"boom"}""", json)
            as RunStreamEvent.RunFailed
        assertEquals("boom", event.error)
        assertTrue(event.partial.not())
        assertNull(event.reason)
    }

    @Test
    fun seqOfReadsNumericSeqField() {
        assertEquals("7", RunEventParser.seqOf("""{"seq":7,"delta":"x"}"""))
        assertNull(RunEventParser.seqOf("""{"delta":"x"}"""))
    }
}