package com.martronics.hermitic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.martronics.hermitic.core.data.ActiveRunState
import com.martronics.hermitic.core.data.PendingApproval
import com.martronics.hermitic.core.data.PendingClarify
import com.martronics.hermitic.core.data.RunPhase
import com.martronics.hermitic.core.data.entity.MessageEntity
import com.martronics.hermitic.feature.chat.ChatScreenContent
import com.martronics.hermitic.feature.chat.ChatUiState
import com.martronics.hermitic.ui.theme.HermiticTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersMarkdownCodeCopyToolCardAndFilteredHiddenRows() {
        val messages = listOf(
            MessageEntity(
                id = "m-hidden",
                sessionId = "s1",
                sequenceIndex = 0,
                role = "assistant",
                content = "SHOULD_BE_HIDDEN",
                createdAt = null,
                toolName = null,
                toolCallId = null,
                displayKind = "hidden",
            ),
            MessageEntity(
                id = "m-tool",
                sessionId = "s1",
                sequenceIndex = 1,
                role = "tool",
                content = "README.md\napp/build.gradle.kts",
                createdAt = null,
                toolName = "terminal",
                toolCallId = "tc-1",
            ),
            MessageEntity(
                id = "m-assistant",
                sessionId = "s1",
                sequenceIndex = 2,
                role = "assistant",
                content = "# Build Summary\n\nHere is **verified** output:\n\n```kotlin\nprintln(\"hermes\")\n```",
                createdAt = null,
                toolName = null,
                toolCallId = null,
            ),
        )
        // Simulate ChatViewModel filtering displayKind == "hidden"
        val visible = messages.filterNot { it.displayKind == "hidden" }

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = ChatUiState(
                        sessionId = "s1",
                        sessionTitle = "Wave 2 Verification",
                        sessionModel = "claude-sonnet",
                        sessionMessageCount = 2,
                        messages = visible,
                    ),
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = {},
                    onSendMessage = {},
                    onSteerRun = {},
                    onStopRun = {},
                    onContinueRun = {},
                    onSelectApprovalChoice = {},
                    onSubmitClarify = {},
                    onSkipClarify = {},
                    onRetryFailedMessage = {},
                    onClearFailedMessage = {},
                )
            }
        }

        composeRule.onNodeWithText("Wave 2 Verification").assertIsDisplayed()
        composeRule.onNodeWithText("2 msgs · claude-sonnet").assertIsDisplayed()
        composeRule.onNodeWithText("SHOULD_BE_HIDDEN").assertDoesNotExist()

        // Historical tool card starts collapsed, expands on tap
        composeRule.onNodeWithText("terminal").assertIsDisplayed()
        composeRule.onNodeWithText("README.md\napp/build.gradle.kts").assertDoesNotExist()
        composeRule.onNodeWithText("terminal").performClick()
        composeRule.onNodeWithText("README.md\napp/build.gradle.kts").assertIsDisplayed()

        // Markdown heading + fenced code block + Copy button
        composeRule.onNodeWithText("Build Summary").assertIsDisplayed()
        composeRule.onNodeWithText("KOTLIN").assertIsDisplayed()
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.onNodeWithText("Copied!").assertIsDisplayed()
    }

    @Test
    fun rendersDynamicApprovalMultiSelectClarifyAndSteerControls() {
        var selectedApproval: String? = null
        var clarifyAnswer: String? = null
        var steeredText: String? = null
        var stopped = false
        var uiState by mutableStateOf(
            ChatUiState(
                sessionId = "s1",
                sessionTitle = "Live Controls",
                supportsSteer = true,
                activeRun = ActiveRunState(
                    sessionId = "s1",
                    runId = "run-1",
                    phase = RunPhase.WAITING_APPROVAL,
                    pendingApproval = PendingApproval(
                        requestId = "req-1",
                        executionGeneration = 2,
                        tool = "terminal",
                        command = "rm -rf /tmp/cache",
                        summary = null,
                        description = "Clean temporary cache",
                        choices = listOf("once", "session", "always", "deny"),
                    ),
                ),
            ),
        )

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = uiState,
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = { text -> uiState = uiState.copy(draftText = text) },
                    onSendMessage = {},
                    onSteerRun = {
                        steeredText = uiState.draftText
                        uiState = uiState.copy(draftText = "")
                    },
                    onStopRun = { stopped = true },
                    onContinueRun = {},
                    onSelectApprovalChoice = { choice -> selectedApproval = choice },
                    onSubmitClarify = { answer -> clarifyAnswer = answer },
                    onSkipClarify = {},
                    onRetryFailedMessage = {},
                    onClearFailedMessage = {},
                )
            }
        }

        // Dynamic 4-choice Approval card
        composeRule.onNodeWithText("Clean temporary cache").assertIsDisplayed()
        composeRule.onNodeWithText("rm -rf /tmp/cache").assertIsDisplayed()
        composeRule.onNodeWithText("Once").assertIsDisplayed()
        composeRule.onNodeWithText("Session").assertIsDisplayed()
        composeRule.onNodeWithText("Always").assertIsDisplayed()
        composeRule.onNodeWithText("Deny").assertIsDisplayed()
        composeRule.onNodeWithText("Always").performClick()
        assertEquals("always", selectedApproval)

        // Switch to multi-select Clarify + Steer composer
        uiState = uiState.copy(
            activeRun = ActiveRunState(
                sessionId = "s1",
                runId = "run-1",
                phase = RunPhase.WAITING_CLARIFY,
                pendingClarify = PendingClarify(
                    requestId = "cl-1",
                    executionGeneration = 3,
                    question = "Pick target environments",
                    choices = listOf("Dev", "Staging", "Prod"),
                    multiSelect = true,
                ),
            ),
        )

        composeRule.onNodeWithText("Pick target environments").assertIsDisplayed()
        composeRule.onNodeWithText("Dev").performClick()
        composeRule.onNodeWithText("Prod").performClick()
        composeRule.onNodeWithText("Submit (2)").performClick()
        assertEquals("Dev, Prod", clarifyAnswer)

        // Steer & Stop buttons
        composeRule.onNodeWithText("Steer agent mid-turn...").performTextInput("Focus on tests")
        composeRule.onNodeWithContentDescription("Steer").performClick()
        assertEquals("Focus on tests", steeredText)

        composeRule.onNodeWithContentDescription("Stop run").performClick()
        assertTrue(stopped)
    }

    @Test
    fun rendersIncompleteBudgetBannerAndContinueAction() {
        var continued = false

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = ChatUiState(
                        sessionId = "s1",
                        sessionTitle = "Budget Run",
                        activeRun = ActiveRunState(
                            sessionId = "s1",
                            runId = "run-2",
                            phase = RunPhase.INCOMPLETE,
                            streamedText = "Partial findings so far.",
                            isIncompleteBudgetExhausted = true,
                            incompleteReason = "iteration_budget_exhausted",
                        ),
                    ),
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = {},
                    onSendMessage = {},
                    onSteerRun = {},
                    onStopRun = {},
                    onContinueRun = { continued = true },
                    onSelectApprovalChoice = {},
                    onSubmitClarify = {},
                    onSkipClarify = {},
                    onRetryFailedMessage = {},
                    onClearFailedMessage = {},
                )
            }
        }

        composeRule.onNodeWithText("Turn limit reached · Partial answer preserved").assertIsDisplayed()
        composeRule.onNodeWithText("Partial findings so far.").assertIsDisplayed()
        assertEquals(
            1,
            composeRule.onAllNodesWithText("Partial findings so far.", substring = false)
                .fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithText("Continue").performClick()
        assertTrue(continued)
    }

    @Test
    fun rendersFailedLocalTurnRetryClearAndJumpToBottomPill() {
        var retriedId: String? = null
        var clearedId: String? = null
        val manyMessages = (0 until 24).map { idx ->
            MessageEntity(
                id = "m-$idx",
                sessionId = "s1",
                sequenceIndex = idx,
                role = if (idx % 2 == 0) "user" else "assistant",
                content = "Message number $idx with enough text to occupy vertical height on screen.",
                createdAt = null,
                toolName = null,
                toolCallId = null,
            )
        } + MessageEntity(
            id = "local-user-failed-1",
            sessionId = "s1",
            sequenceIndex = 24,
            role = "user",
            content = "Unsent prompt",
            createdAt = null,
            toolName = null,
            toolCallId = null,
            runStatus = "failed",
        )

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = ChatUiState(
                        sessionId = "s1",
                        sessionTitle = "Scroll & Retry",
                        messages = manyMessages,
                    ),
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = {},
                    onSendMessage = {},
                    onSteerRun = {},
                    onStopRun = {},
                    onContinueRun = {},
                    onSelectApprovalChoice = {},
                    onSubmitClarify = {},
                    onSkipClarify = {},
                    onRetryFailedMessage = { msg -> retriedId = msg.id },
                    onClearFailedMessage = { id -> clearedId = id },
                )
            }
        }

        composeRule.onNodeWithText("Failed to send").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals("local-user-failed-1", retriedId)
        composeRule.onNodeWithText("Clear").performClick()
        assertEquals("local-user-failed-1", clearedId)

        // Scroll to top -> "New messages" pill appears, tapping scrolls back down
        composeRule.onNode(hasScrollAction()).performScrollToIndex(0)
        composeRule.onNodeWithText("New messages").assertIsDisplayed()
        composeRule.onNodeWithText("New messages").performClick()
        composeRule.onNodeWithText("Unsent prompt").assertIsDisplayed()
    }

    @Test
    fun doesNotRenderCompletedLiveBubbleTwice() {
        val assistantText = "Build passed"
        val messages = listOf(
            MessageEntity(
                id = "u-1",
                sessionId = "s1",
                sequenceIndex = 0,
                role = "user",
                content = "Build it",
                createdAt = null,
                toolName = null,
                toolCallId = null,
            ),
            MessageEntity(
                id = "a-1",
                sessionId = "s1",
                sequenceIndex = 1,
                role = "assistant",
                content = assistantText,
                createdAt = null,
                toolName = null,
                toolCallId = null,
            ),
        )

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = ChatUiState(
                        sessionId = "s1",
                        sessionTitle = "Completed Tool Run",
                        messages = messages,
                        activeRun = ActiveRunState(
                            sessionId = "s1",
                            runId = "run-9",
                            phase = RunPhase.COMPLETED,
                            // Simulates the poll/reconcile path where the live text is retained.
                            streamedText = assistantText,
                        ),
                    ),
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = {},
                    onSendMessage = {},
                    onSteerRun = {},
                    onStopRun = {},
                    onContinueRun = {},
                    onSelectApprovalChoice = {},
                    onSubmitClarify = {},
                    onSkipClarify = {},
                    onRetryFailedMessage = {},
                    onClearFailedMessage = {},
                )
            }
        }

        composeRule.onNodeWithText(assistantText, substring = false).assertIsDisplayed()
        // Regression: LiveRunCard used to render run.streamedText a second time under the
        // persisted Room message for completed tool-using runs.
        assertEquals(
            1,
            composeRule.onAllNodesWithText(assistantText, substring = false).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun cancelledRunShowsStatusAndPersistedReplyOnce() {
        val reply = "Partial answer before cancel."
        val messages = listOf(
            MessageEntity(
                id = "u-2",
                sessionId = "s1",
                sequenceIndex = 0,
                role = "user",
                content = "Do the thing",
                createdAt = null,
                toolName = null,
                toolCallId = null,
            ),
            MessageEntity(
                id = "a-2",
                sessionId = "s1",
                sequenceIndex = 1,
                role = "assistant",
                content = reply,
                createdAt = null,
                toolName = null,
                toolCallId = null,
            ),
        )

        composeRule.setContent {
            HermiticTheme {
                ChatScreenContent(
                    state = ChatUiState(
                        sessionId = "s1",
                        sessionTitle = "Cancelled Run",
                        messages = messages,
                        activeRun = ActiveRunState(
                            sessionId = "s1",
                            runId = "run-10",
                            phase = RunPhase.CANCELLED,
                            streamedText = "",
                        ),
                    ),
                    onBack = {},
                    onRefreshTranscript = {},
                    onDismissErrors = {},
                    onDraftChanged = {},
                    onSendMessage = {},
                    onSteerRun = {},
                    onStopRun = {},
                    onContinueRun = {},
                    onSelectApprovalChoice = {},
                    onSubmitClarify = {},
                    onSkipClarify = {},
                    onRetryFailedMessage = {},
                    onClearFailedMessage = {},
                )
            }
        }

        composeRule.onNodeWithText("Cancelled").assertIsDisplayed()
        assertEquals(
            1,
            composeRule.onAllNodesWithText(reply, substring = false).fetchSemanticsNodes().size,
        )
    }
}