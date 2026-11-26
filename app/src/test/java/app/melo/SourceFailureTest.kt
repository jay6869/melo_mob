@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import androidx.media3.common.C
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import app.melo.data.MusicRepository
import app.melo.playback.MeloLoadErrorPolicy
import app.melo.playback.SourceLookupException
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.IOException

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class SourceFailureTest {
    private val policy = MeloLoadErrorPolicy()
    private fun delay(error: IOException, count: Int) = policy.getRetryDelayMsFor(
        LoadErrorInfo(LoadEventInfo(0, androidx.media3.datasource.DataSpec(android.net.Uri.EMPTY), 0), MediaLoadData(C.DATA_TYPE_MEDIA), error, count))

    @Test fun unavailableSongGetsOneFreshLookupThenFails() {
        val error = SourceLookupException("This content is not available", null)
        assertNotEquals(C.TIME_UNSET, delay(error, 1))
        assertEquals(C.TIME_UNSET, delay(error, 2))
    }

    @Test fun lookupInterruptedByTheNetworkKeepsRetrying() {
        val error = SourceLookupException("offline", java.net.UnknownHostException("music.youtube.com"))
        assertNotEquals(C.TIME_UNSET, delay(error, 3))
    }

    @Test fun botCheckIsNotReportedAsAnAgeCheck() {
        val message = MusicRepository.friendlyError(IOException("wrapped", SignInConfirmNotBotException("Sign in to confirm you’re not a bot")))
        assertTrue(message, message.contains("bot"))
        assertFalse(message, message.contains("age"))
    }
}
