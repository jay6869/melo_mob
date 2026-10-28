package app.melo

import app.melo.data.ArtworkUrl
import org.junit.Assert.*
import org.junit.Test

/** URL shapes as returned by YouTube Music search in October 2026. */
class ArtworkUrlTest {
    private val song = "https://yt3.googleusercontent.com/xjMA_fpkPRBuERb5h0vgK6lM57utNacJJgBXvcinMsvi4PFop9ATle3OgjoIqOs30tVwDB59snZbNO4=w120-h120-l90-rj"
    private val video = "https://i.ytimg.com/vi/Otb4nCCzXK8/hqdefault.jpg?sqp=-oaymwEWCJADEOEBIAQqCggAEOADGC0guwJIWg&rs=AMzJL3lTKcga38RArdJ6y-fR-RlggE8v8w"

    @Test fun googleCoversAreRequestedAtTheDisplayedSize() {
        assertEquals(song.replace("=w120-h120", "=w1080-h1080"), ArtworkUrl.sized(song, 1080))
        assertEquals("https://yt3.ggpht.com/abc=s1080-c-k-c0x00ffffff-no-rj", ArtworkUrl.sized("https://yt3.ggpht.com/abc=s88-c-k-c0x00ffffff-no-rj", 1080))
    }

    @Test fun otherHostsAndLocalFilesAreLeftAlone() {
        assertEquals(video, ArtworkUrl.sized(video, 1080))
        assertEquals("file:///covers/a.png", ArtworkUrl.sized("file:///covers/a.png", 1080))
        assertNull(ArtworkUrl.largeVideoThumbnail(song))
    }

    @Test fun videoThumbnailsOfferTheLargeSibling() {
        assertEquals("https://i.ytimg.com/vi/Otb4nCCzXK8/maxresdefault.jpg", ArtworkUrl.largeVideoThumbnail(video))
    }

    @Test fun sizesSnapToSharedBuckets() {
        assertEquals(226, ArtworkUrl.bucket(156))
        assertEquals(544, ArtworkUrl.bucket(396))
        assertEquals(1080, ArtworkUrl.bucket(1080))
    }
}
