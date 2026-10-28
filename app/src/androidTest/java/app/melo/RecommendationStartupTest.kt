package app.melo

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melo.data.LibraryState
import app.melo.data.RecommendationEngine
import app.melo.data.SongIdentity
import app.melo.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run on Android: Robolectric uses the host JVM's regex engine, which accepts a bare `}`. */
@RunWith(AndroidJUnit4::class)
class RecommendationStartupTest {
    @Test fun recommendationsInitializeWithAnEmptyLibrary() {
        assertTrue(RecommendationEngine.rank(emptyList(), LibraryState(), .65f).isEmpty())
    }

    @Test fun labeledSongsCanBeRankedOnAndroid() {
        val song = Track("song", "Paradise [Official Audio] {Lyrics}", "Coldplay", durationSeconds = 210)
        assertEquals("paradise", SongIdentity.titleKey(song))
        assertEquals(listOf(song), RecommendationEngine.rank(listOf(song), LibraryState(), .65f))
    }
}
