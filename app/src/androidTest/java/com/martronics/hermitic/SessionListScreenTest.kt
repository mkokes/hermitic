package com.martronics.hermitic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.martronics.hermitic.core.data.entity.SessionEntity
import com.martronics.hermitic.feature.sessions.SessionListScreenContent
import com.martronics.hermitic.feature.sessions.SessionListUiState
import com.martronics.hermitic.ui.theme.HermiticTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SessionListScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSessions(now: Long): List<SessionEntity> = listOf(
        SessionEntity(
            id = "s-pinned",
            title = "Pinned Architecture",
            source = "api_server",
            model = "claude-sonnet",
            createdAt = null,
            updatedAt = null,
            lastActiveAt = null,
            messageCount = 12,
            endReason = null,
            syncedAtMs = now,
            startedAtMs = now - 600_000L,
            lastActiveAtMs = now - 120_000L,
            preview = "Let's finalize the Room v2 schema migration.",
            pinned = true,
        ),
        SessionEntity(
            id = "s-other",
            title = "Bug Triage",
            source = "api_server",
            model = "gpt-5",
            createdAt = null,
            updatedAt = null,
            lastActiveAt = null,
            messageCount = 3,
            endReason = null,
            syncedAtMs = now,
            startedAtMs = now - 7_200_000L,
            lastActiveAtMs = now - 7_200_000L,
            preview = "Checking SSE replay behavior.",
            pinned = false,
        ),
    )

    @Test
    fun rendersSessionsOfflineBannerSearchAndCrudDialogs() {
        val now = System.currentTimeMillis()
        val allSessions = sampleSessions(now)
        var uiState by mutableStateOf(
            SessionListUiState(
                sessions = allSessions,
                isOfflineMode = true,
            ),
        )
        var createdTitle: String? = null
        var renamedPair: Pair<String, String>? = null
        var deletedId: String? = null

        composeRule.setContent {
            HermiticTheme {
                SessionListScreenContent(
                    state = uiState,
                    onOpenSession = {},
                    onOpenSettings = {},
                    onRefresh = {},
                    onSearchQueryChanged = { query ->
                        val filtered = if (query.isBlank()) {
                            allSessions
                        } else {
                            allSessions.filter { it.title.contains(query, ignoreCase = true) }
                        }
                        uiState = uiState.copy(searchQuery = query, sessions = filtered)
                    },
                    onDismissError = {},
                    onLoadMore = {},
                    onCreateSession = { title -> createdTitle = title },
                    onRenameSession = { id, title -> renamedPair = id to title },
                    onDeleteSession = { id -> deletedId = id },
                )
            }
        }

        composeRule.onNodeWithText("Offline mode · Showing 2 cached sessions").assertIsDisplayed()
        composeRule.onNodeWithText("Pinned Architecture").assertIsDisplayed()
        composeRule.onNodeWithText("Let's finalize the Room v2 schema migration.").assertIsDisplayed()
        composeRule.onNodeWithText("12 msgs").assertIsDisplayed()
        composeRule.onNodeWithText("2m ago").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pinned").assertIsDisplayed()

        // Search filters down to Bug Triage
        composeRule.onNodeWithText("Search cached sessions...").performTextInput("Bug")
        composeRule.onNodeWithText("Bug Triage").assertIsDisplayed()
        composeRule.onNodeWithText("Pinned Architecture").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.onNodeWithText("Pinned Architecture").assertIsDisplayed()

        // Create session dialog
        composeRule.onNodeWithContentDescription("New session").performClick()
        composeRule.onNodeWithText("Title (optional)").performTextInput("Wave 2 Test")
        composeRule.onNodeWithText("Create").performClick()
        assertEquals("Wave 2 Test", createdTitle)

        // Rename first session
        composeRule.onAllNodesWithContentDescription("Session actions")[0].performClick()
        composeRule.onNodeWithText("Rename").performClick()
        composeRule.onNodeWithText("Session title").performTextInput(" Updated")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals("s-pinned", renamedPair?.first)

        // Delete first session
        composeRule.onAllNodesWithContentDescription("Session actions")[0].performClick()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        assertEquals("s-pinned", deletedId)
    }

    @Test
    fun rendersEmptyStateWhenNoSessions() {
        composeRule.setContent {
            HermiticTheme {
                SessionListScreenContent(
                    state = SessionListUiState(sessions = emptyList(), isRefreshing = false),
                    onOpenSession = {},
                    onOpenSettings = {},
                    onRefresh = {},
                    onSearchQueryChanged = {},
                    onDismissError = {},
                    onLoadMore = {},
                    onCreateSession = {},
                    onRenameSession = { _, _ -> },
                    onDeleteSession = {},
                )
            }
        }

        composeRule.onNodeWithText("No sessions yet").assertIsDisplayed()
        composeRule.onNodeWithText("Tap + to start a new chat with Hermes").assertIsDisplayed()
    }
}