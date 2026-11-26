package app.melo

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.melo.data.*
import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinerInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun capsuleCanOpenByTouchAndReverseBeforeTheMorphFinishes() {
        val nav = MeloNavigator()
        compose.setContent { MeloTheme { MeloMorphScene(nav, true, player = {
            Box(Modifier.fillMaxSize().background(MeloColors.rose).testTag("full-sleeve").playerDrag(false).clickable { nav.closePlayer() }) { Text("Sleeve") }
        }) {
            Box(Modifier.fillMaxSize().background(MeloColors.background)) {
                Box(Modifier.fillMaxWidth().height(MeloSpace.grid(24)).testTag("capsule").playerDrag(true).clickable { nav.push(MeloDestination.PLAYER) }) { Text("Open") }
            }
        } } }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("capsule").performClick()
        compose.mainClock.advanceTimeBy(96)
        compose.runOnUiThread { nav.closePlayer() }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithTag("capsule").assertIsDisplayed()
        assertFalse(nav.playerVisible)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("capsule").performTouchInput { swipeUp() }
        compose.onNodeWithTag("full-sleeve").assertIsDisplayed()
        compose.onNodeWithTag("full-sleeve").performTouchInput { swipeDown() }
        compose.onNodeWithTag("capsule").assertIsDisplayed()
        assertFalse(nav.playerVisible)
    }

    @Test fun queueDragAndAccessibleMovesCommitTheSameQueueOperation() {
        val tracks = (0..3).map { Track("queue-$it", "Queue specimen $it", "Local rendering fixture", local = true) }
        var moved: Pair<Int, Int>? = null
        compose.setContent { MeloTheme { QueuePanel(PlaybackState(current = tracks.first(), queue = tracks), { from, to -> moved = from to to }, {}, {}, {}, {}, Modifier.fillMaxSize()) } }
        val handle = compose.onNodeWithContentDescription("Drag to reorder Queue specimen 1", useUnmergedTree = true).performScrollTo()
        handle.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700)
        handle.performTouchInput { moveBy(Offset(0f, 340f), 200); up() }
        assertNotNull("The drag handle commits a real reorder", moved)
        val row = compose.onNode(hasText("Queue specimen 2") and hasClickAction()).fetchSemanticsNode()
        compose.runOnUiThread { row.config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].first { it.label == "Move up" }.action() }
        assertEquals(2 to 1, moved)
    }

    @Test fun removingAnItemOffersUndoAndKeepsItsOriginalProvenance() {
        val track = Track("undo-fixture", "Undo specimen", "Local fixture", local = true)
        val origin = PlaybackOrigin("Original playlist", playlistId = 8)
        val state = mutableStateOf(PlaybackState(current = track, queue = listOf(track), auto = listOf(true), autoContexts = listOf("A real seed"), origins = listOf(origin)))
        var restored: QueueEntry? = null
        compose.setContent { MeloTheme { QueuePanel(state.value, { _, _ -> }, { state.value = state.value.copy(current = null, queue = emptyList()) }, { restored = it }, {}, {}, Modifier.fillMaxSize()) } }
        compose.onNode(hasText(track.title) and hasClickAction()).performTouchInput { swipeLeft() }
        compose.onNodeWithText("Undo", useUnmergedTree = true).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(track, restored?.track); assertEquals("A real seed", restored?.from); assertEquals(true, restored?.automatic); assertEquals(origin, restored?.origin) }
    }
}

