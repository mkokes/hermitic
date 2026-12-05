package com.martronics.hermitic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.martronics.hermitic.core.network.dto.CapabilitiesResponseDto
import com.martronics.hermitic.core.security.CredentialVault
import com.martronics.hermitic.core.security.UrlValidationResult
import com.martronics.hermitic.feature.onboarding.ConnectionDiagnostic
import com.martronics.hermitic.feature.onboarding.ConnectionScreenContent
import com.martronics.hermitic.feature.onboarding.ConnectionUiState
import com.martronics.hermitic.ui.theme.HermiticTheme
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConnectionScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rejectsNonLoopbackCleartextHttpAndAcceptsHttps() {
        var uiState by mutableStateOf(ConnectionUiState())
        var savedCount = 0

        composeRule.setContent {
            HermiticTheme {
                ConnectionScreenContent(
                    state = uiState,
                    canNavigateBack = false,
                    onBack = {},
                    onBaseUrlChanged = { url ->
                        uiState = uiState.copy(baseUrl = url, urlError = null, errorMessage = null)
                    },
                    onApiServerKeyChanged = { key ->
                        uiState = uiState.copy(apiServerKey = key, errorMessage = null)
                    },
                    onCfAccessClientIdChanged = {},
                    onCfAccessClientSecretChanged = {},
                    onMtlsAliasSelected = {},
                    onTestConnection = {
                        val check = CredentialVault.validateHttpsUrl(uiState.baseUrl, allowLoopbackCleartext = false)
                        if (check is UrlValidationResult.Invalid) {
                            uiState = uiState.copy(urlError = check.reason)
                        }
                    },
                    onSaveConnection = {
                        val check = CredentialVault.validateHttpsUrl(uiState.baseUrl, allowLoopbackCleartext = false)
                        if (check is UrlValidationResult.Invalid) {
                            uiState = uiState.copy(urlError = check.reason)
                        } else if (uiState.apiServerKey.isNotBlank()) {
                            savedCount++
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("Hermes Endpoint URL (https://)")
            .performTextInput("http://hermes.example.com")
        composeRule.onNodeWithText("Hermes API_SERVER_KEY")
            .performTextInput("secret-token")
        composeRule.onNodeWithText("Test Connection").performClick()

        composeRule.onNodeWithText("Only https:// endpoints are allowed (cleartext HTTP is disabled).")
            .assertIsDisplayed()
        assertEquals(0, savedCount)

        uiState = uiState.copy(baseUrl = "https://hermes.martronics.dev", urlError = null)
        composeRule.onNodeWithText("Save & Connect").performClick()
        assertTrue(savedCount == 1)
    }

    @Test
    fun displaysCapabilitiesDiagnosticCard() {
        val diagnostic = ConnectionDiagnostic(
            healthStatus = "ok",
            capabilities = CapabilitiesResponseDto(
                platform = "api-server",
                model = "anthropic/claude-sonnet",
                features = mapOf(
                    "run_submission" to JsonPrimitive(true),
                    "run_approval_response" to JsonPrimitive(true),
                ),
            ),
        )

        composeRule.setContent {
            HermiticTheme {
                ConnectionScreenContent(
                    state = ConnectionUiState(
                        baseUrl = "https://hermes.martronics.dev",
                        apiServerKey = "token",
                        diagnostic = diagnostic,
                    ),
                    canNavigateBack = true,
                    onBack = {},
                    onBaseUrlChanged = {},
                    onApiServerKeyChanged = {},
                    onCfAccessClientIdChanged = {},
                    onCfAccessClientSecretChanged = {},
                    onMtlsAliasSelected = {},
                    onTestConnection = {},
                    onSaveConnection = {},
                )
            }
        }

        composeRule.onNodeWithText("Connected (ok)").assertIsDisplayed()
        composeRule.onNodeWithText("Platform: api-server · Model: anthropic/claude-sonnet")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Runs API: true · Inline Approval: true")
            .assertIsDisplayed()
    }
}