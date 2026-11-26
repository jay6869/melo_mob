package app.melo

import android.app.Application
import app.melo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RadioTest {
    @Test fun stationsOnlyUsePlayableConnectedRecordingsOffline() {
        val seed = Track("seed", "Anchored", "One", local = true)
        val sameArtist = Track("local", "Ember", "One", local = true)
        val playlistMate = Track("saved", "Moon", "Two")
        val unrelated = Track("other", "Unrelated", "Three", local = true)
        val onlineOnly = Track("stream", "Cloud", "Four")
        val duplicate = sameArtist.copy(id = "another-id")
        val hidden = playlistMate.copy(id = "hidden", title = "Hidden")
        val library = LibraryState(local = listOf(seed, sameArtist, duplicate, unrelated),
            playlists = listOf(MeloPlaylist(1, "Evenings", listOf(seed, playlistMate, onlineOnly, hidden))), dismissed = setOf(hidden.id))
        val picks = SongRadio.tracks(seed, listOf(onlineOnly), library, listOf(playlistMate, hidden), false, .65f)
        assertEquals(setOf("Moon", "Ember"), picks.map(Track::title).toSet())
        assertEquals(2, picks.size)
        val origin = PlaybackOrigin("Anchored Radio", radioSeed = seed)
        assertEquals(origin, PlaybackOrigin.fromJson(origin.toJson()))
    }
    private fun song(id: String, title: String, artist: String, seconds: Long = 210) =
        Track("https://music.youtube.com/watch?v=$id", title, artist, durationSeconds = seconds)

    @Test fun songIdentityRemovesAllUploadLabelBrackets() {
        listOf("Paradise (Official Video)", "Paradise [Official Audio]", "Paradise {Lyrics}",
            "Paradise [HD] (Official Video) {Lyrics}").forEach { title ->
            assertEquals("paradise", SongIdentity.titleKey(song("a", title, "Coldplay")))
        }
        assertEquals("සිහින", SongIdentity.titleKey(song("b", "සිහින {Lyrics}", "Artist")))
        assertEquals("paradise unfinished", SongIdentity.titleKey(song("c", "Paradise {unfinished", "Coldplay")))
    }

    @Test fun songIdentitySeesPastUploadNoise() {
        val topic = song("aaaaaaaaaaa", "Paradise", "Coldplay")
        val upload = song("bbbbbbbbbbb", "Coldplay - Paradise (Official Video)", "Coldplay")
        assertEquals(SongIdentity.titleKey(topic), SongIdentity.titleKey(upload))
        assertEquals("coldplay", SongIdentity.artistKey(upload))
        assertEquals("groundzero", SongIdentity.artistKey(song("c", "groundZERO, Tyler, Primera, ODP - TMA (Official Music Video)", "Some channel")))
        assertEquals("tma", SongIdentity.titleKey(song("c", "groundZERO, Tyler, Primera, ODP - TMA (Official Music Video)", "Some channel")))
        assertEquals("cinderella", SongIdentity.titleKey(song("d", "Mac Miller - Cinderella (Lyrics) ft. Ty Dolla \$ign", "SLOWED")))
        // A version label after " - " isn't an artist prefix.
        val remaster = song("e", "Yellow - Remastered 2011", "Coldplay")
        assertEquals("yellow", SongIdentity.titleKey(remaster)); assertEquals("coldplay", SongIdentity.artistKey(remaster))
        assertEquals("hellmerry", SongIdentity.artistKey(song("f", "My Day", "HELLMERRY - Topic")))
        // Other separators seen in real radios.
        val tilde = song("h", "Coldplay ~ The Scientist (lyrics)", "cafe.mp3")
        assertEquals("coldplay", SongIdentity.artistKey(tilde)); assertEquals("the scientist", SongIdentity.titleKey(tilde))
        assertTrue(SongIdentity.isReupload(tilde))
        assertEquals("passenger", SongIdentity.artistKey(song("i", "Passenger | Let Her Go (Official Video)", "Passenger")))
        assertFalse(SongIdentity.isReupload(song("i", "Passenger | Let Her Go (Official Video)", "Passenger")))
        assertEquals(setOf("slowed"), SongIdentity.variantWords(song("g", "Night Changes (slowed + reverb)", "x")) - setOf("reverb"))
        assertEquals("9qnqYL0eNNI", SongIdentity.videoKey("https://www.youtube.com/watch?v=9qnqYL0eNNI"))
        assertEquals(SongIdentity.videoKey("https://music.youtube.com/watch?v=9qnqYL0eNNI"), SongIdentity.videoKey("https://www.youtube.com/watch?v=9qnqYL0eNNI&list=RD"))
    }

    @Test fun rankerDropsNoiseDuplicatesAndAlreadyHeardSongs() {
        val seed = song("seed0000000", "Yellow", "Coldplay")
        val radio = listOf(
            song("seed0000000", "Yellow", "Coldplay"),                         // the seed itself
            song("scientist00", "The Scientist", "Coldplay"),
            song("scientist01", "Coldplay - The Scientist (Lyrics)", "7clouds"), // re-upload of the same song
            song("slowed00000", "The Night We Met (slowed)", "Lord Huron"),     // variant
            song("compilation", "[Playlist] When music is all you need", "encore", 1252),
            song("keane000000", "Somewhere Only We Know", "Keane"),
            song("heard000000", "Let Her Go", "Passenger"),
            song("dismissed00", "Demons", "Imagine Dragons")
        )
        val library = LibraryState(dismissed = setOf("https://www.youtube.com/watch?v=dismissed00"))
        val session = SessionSignals().apply { record(song("heard000000", "Let Her Go", "Passenger"), 200_000, false, true) }.snapshot()
        val picks = RadioRanker.pick(RadioRequest(listOf(radio), seed, library, .5f, session))
        assertEquals(setOf("The Scientist", "Somewhere Only We Know"), picks.map(Track::title).toSet())
        assertEquals(2, picks.size)
    }

    @Test fun sessionReactionsAndConsensusShapeTheOrder() {
        val seed = song("seed0000000", "Seed", "Seed Artist")
        val current = (1..6).map { song("cur00000000".dropLast(1) + it, "Current $it", "Artist $it") }
        val vibe = listOf(song("cur00000005", "Current 5", "Artist 5"), song("vibe0000001", "Vibe 1", "Vibe Artist"))
        // Artist 1 leads YouTube's order but was skipped twice this session; Artist 5 is in both radios.
        val session = SessionSignals().apply {
            record(song("x0000000001", "Old 1", "Artist 1"), 4_000, true, false)
            record(song("x0000000002", "Old 2", "Artist 1"), 3_000, true, false)
        }.snapshot()
        val picks = RadioRanker.pick(RadioRequest(listOf(current, vibe), seed, LibraryState(), .5f, session, count = 7))
        assertEquals("Current 5", picks.first().title)
        assertEquals("Current 1", picks.last().title)
    }

    @Test fun learnedTransitionsAndLikesLiftCandidates() {
        val seed = song("seed0000000", "Seed", "Seed Artist")
        val radio = listOf(song("a0000000001", "A", "Artist A"), song("b0000000001", "B", "Artist B"), song("c0000000001", "C", "Artist C"))
        val transitions = mapOf("seed artist" to mapOf("artist c" to TransitionStats(plays = 8), "artist a" to TransitionStats(skips = 6)))
        val picks = RadioRanker.pick(RadioRequest(listOf(radio), seed, LibraryState(transitions = transitions), .5f))
        assertEquals(listOf("C", "B", "A"), picks.map(Track::title))
        val liked = RadioRanker.pick(RadioRequest(listOf(radio), seed, LibraryState(liked = listOf(radio[2].copy(id = "https://www.youtube.com/watch?v=c0000000001"))), .5f))
        assertEquals("C", liked.first().title)
    }
    @Test fun sessionModesExploreNewArtistsAndStrictlyAvoidHeardRecordings() {
        val seed = song("seed0000000", "Seed", "Seed Artist")
        val known = song("a0000000001", "Known", "Familiar Artist")
        val fresh = song("b0000000001", "Fresh", "New Artist")
        val alternateUpload = song("c0000000001", "Known [Official Audio]", "Familiar Artist")
        val library = LibraryState(liked = listOf(known), history = listOf(known), listening = mapOf(known.id to ListeningStats(plays = 3)))
        val request = RadioRequest(listOf(listOf(known, fresh, alternateUpload)), seed, library, .1f)
        assertEquals(fresh, RadioRanker.pick(request.copy(mode = SessionMode.EXPLORE)).first())
        assertEquals(listOf(fresh), RadioRanker.pick(request.copy(mode = SessionMode.AVOID_REPEATS)))
        assertEquals(listOf(fresh), RadioRanker.pick(request.copy(pools = listOf(listOf(fresh)), library = LibraryState(liked = listOf(fresh)), mode = SessionMode.AVOID_REPEATS)))
        assertEquals(known, RadioRanker.pick(request.copy(mode = SessionMode.KEEP_MOOD)).first())
        assertTrue(RadioRanker.pick(request.copy(discovery = Float.NaN)).isNotEmpty())
    }

    @Test fun sameArtistNeverPlaysTwiceInARow() {
        val seed = song("seed0000000", "Seed", "Coldplay")
        val radio = (1..6).map { song("cold0000000".dropLast(1) + it, "Cold $it", "Coldplay") } + (1..3).map { song("oth00000000".dropLast(1) + it, "Other $it", "Band $it") }
        val picks = RadioRanker.pick(RadioRequest(listOf(radio), seed, LibraryState(), .5f, count = 5))
        val artists = (listOf(seed) + picks).map(SongIdentity::artistKey)
        assertTrue("No back-to-back artists in $artists", artists.zipWithNext().none { (a, b) -> a == b })
        assertTrue(picks.count { SongIdentity.artistKey(it) == "coldplay" } <= 2)
    }

    @Test fun sessionForgetsAfterIdleAndChainsResetOnNewPicks() {
        var clock = 0L
        val session = SessionSignals { clock }
        val a = song("a0000000001", "A", "Artist A")
        session.record(a, 200_000, false, true)
        assertEquals(listOf(a), session.vibeSeeds())
        session.startChain()
        assertTrue(session.vibeSeeds().isEmpty())
        session.record(song("b0000000001", "B", "Artist B"), 2_000, true, false)
        assertEquals(1, session.snapshot().skippedArtists["artist b"])
        clock += SessionSignals.IDLE_MS + 1
        assertTrue(session.snapshot().skippedArtists.isEmpty())
    }

    @Test fun transitionsPersistAndClearWithHistory() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        store.recordTransition("coldplay", "keane", false)
        store.recordTransition("coldplay", "keane", false)
        store.recordTransition("coldplay", "keane", true)
        store.recordTransition("coldplay", "coldplay", false)
        store.close()
        val reopened = LibraryStore(context); reopened.load()
        assertEquals(TransitionStats(2, 1), reopened.state.value.transitions["coldplay"]?.get("keane"))
        assertNull(reopened.state.value.transitions["coldplay"]?.get("coldplay"))
        reopened.clearHistory()
        assertTrue(reopened.state.value.transitions.isEmpty())
        reopened.close()
    }
}
