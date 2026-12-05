package com.martronics.hermitic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.martronics.hermitic.core.security.ConnectionConfig
import com.martronics.hermitic.feature.settings.SettingsScreenContent
import com.martronics.hermitic.ui.theme.HermiticTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun togglesBiometricAndFlagSecureAndConfirmsWipeDialog() {
        var config by mutableStateOf(
            ConnectionConfig(
                baseUrl = "https://hermes.martronics.dev",
                apiServerKey = "secret-key",
                cfAccessClientId = "cf-id",
                biometricLockEnabled = false,
                flagSecureEnabled = false,
            ),
        )
        var wiped = false

        composeRule.setContent {
            HermiticTheme {
                SettingsScreenContent(
                    config = config,
                    onBack = {},
                    onEditConnection = {},
                    onBiometricLockChanged = { enabled ->
                        config = config.copy(biometricLockEnabled = enabled)
                    },
                    onFlagSecureChanged = { enabled ->
                        config = config.copy(flagSecureEnabled = enabled)
                    },
                    onWipeConfirmed = { wiped = true },
                )
            }
        }

        composeRule.onNodeWithText("https://hermes.martronics.dev").assertIsDisplayed()
        composeRule.onNodeWithText("CF Access: Service Token · mTLS: Off").assertIsDisplayed()

        val switches = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState),
        )
        switches[0].performClick()
        assertTrue(config.biometricLockEnabled)

        switches[1].performClick()
        assertTrue(config.flagSecureEnabled)

        composeRule.onNodeWithText("Wipe Credentials & Cache").performClick()
        composeRule.onNodeWithText("Wipe Credentials & Cache?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertFalse(wiped)

        composeRule.onNodeWithText("Wipe Credentials & Cache").performClick()
        composeRule.onNodeWithText("Wipe").performClick()
        assertTrue(wiped)
    }
}