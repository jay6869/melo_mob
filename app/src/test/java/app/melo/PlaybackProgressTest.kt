package app.melo

import app.melo.ui.Progress
import app.melo.ui.playbackProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlaybackProgressTest {
    @Test fun pausedProgressSleepsButSeeksAndResumeUpdateImmediately() = runTest {
        val moving = MutableStateFlow(false)
        val changes = MutableStateFlow(0L)
        var position = 0L
        var reads = 0
        val values = mutableListOf<Progress>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            playbackProgress(moving, changes) { reads++; Progress(position, 100_000) }.collect(values::add)
        }
        runCurrent(); assertEquals(1, reads)
        advanceTimeBy(60_000); runCurrent(); assertEquals("Paused audio needs no UI timer", 1, reads)
        position = 42_000; changes.value++; runCurrent(); assertEquals(42_000L, values.last().position)
        moving.value = true; runCurrent(); val before = reads
        advanceTimeBy(1_000); runCurrent(); assertEquals(4, reads - before)
        moving.value = false; runCurrent(); val paused = reads
        advanceTimeBy(60_000); runCurrent(); assertEquals(paused, reads)
        job.cancel(); moving.value = true; advanceTimeBy(1_000); runCurrent(); assertEquals(paused, reads)
    }
}
