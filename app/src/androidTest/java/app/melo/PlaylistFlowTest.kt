package app.melo

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Actual-window visibility and interaction check; requires a phone or emulator. */
@RunWith(AndroidJUnit4::class)
class PlaylistFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun createAndOpenPlaylist() {
        val name = "Evening ${System.currentTimeMillis()}"
        compose.onNode(hasText("Library") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        compose.onNodeWithContentDescription("Create playlist").performClick()
        compose.onNodeWithText("New playlist").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput(name)
        compose.onNodeWithText("Create playlist").performClick()
        compose.onNodeWithText("Playlists").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("No tracks yet").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete playlist").performClick()
        compose.onNodeWithText("Delete this playlist?").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithTag("screen-library").assertIsDisplayed()
    }
}
