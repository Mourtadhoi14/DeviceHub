package dev.devicehub.smoke

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.devicehub.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test of the navigation shell: the app boots with the real Hilt graph and every bottom-bar
 * tab opens its screen. Assertions use screen-specific text, never tab labels alone.
 *
 * Does not cover device detail, remote, pairing dialogs or any interaction inside a screen.
 */
@RunWith(AndroidJUnit4::class)
class NavigationSmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun everyTabOpensItsScreen() {
        compose.onNodeWithText("Découverte du réseau local").assertIsDisplayed()

        compose.onNodeWithContentDescription("Appareils").performClick()
        compose.onNodeWithText("Rechercher un nom, une adresse…").assertIsDisplayed()

        compose.onNodeWithContentDescription("Réseau").performClick()
        compose.onNodeWithText("Diagnostic local, sans serveur externe").assertIsDisplayed()

        compose.onNodeWithContentDescription("Règles").performClick()
        compose.onNodeWithText("Automatisations").assertIsDisplayed()

        compose.onNodeWithContentDescription("Réglages").performClick()
        compose.onNodeWithText("Confidentialité, réseau et plugins").assertIsDisplayed()

        compose.onNodeWithContentDescription("Accueil").performClick()
        compose.onNodeWithText("Découverte du réseau local").assertIsDisplayed()
    }
}
