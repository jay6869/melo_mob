package app.melo.data

/**
 * YouTube Music hands out covers as small as 60–120 px. Google's image hosts resize on request, so the
 * size in the URL can be raised to match where the cover is shown; video thumbnails have a larger sibling.
 */
object ArtworkUrl {
    private val googleSized = "=w\\d+-h\\d+".toRegex()
    private val googleSquare = "=s\\d+(?=-|$)".toRegex()
    private val videoThumb = "^https://i\\.ytimg\\.com/(vi|vi_webp)/([^/]+)/[a-z0-9_]+\\.(jpg|webp).*$".toRegex()

    private fun isGoogleImage(url: String) = url.startsWith("https://") &&
        (".googleusercontent.com/" in url || ".ggpht.com/" in url)

    /** The same image at [px] square where the host supports it; otherwise [url] unchanged. */
    fun sized(url: String, px: Int): String = when {
        !isGoogleImage(url) -> url
        googleSized.containsMatchIn(url) -> googleSized.replaceFirst(url, "=w$px-h$px")
        googleSquare.containsMatchIn(url) -> googleSquare.replaceFirst(url, "=s$px")
        else -> url
    }

    /** A 1280 px video thumbnail. Not every video has one, so callers keep [url] as a fallback. */
    fun largeVideoThumbnail(url: String): String? =
        videoThumb.find(url)?.let { "https://i.ytimg.com/vi/${it.groupValues[2]}/maxresdefault.jpg" }

    /** The nearest standard size at or above [px], so nearby layouts share cached images. */
    fun bucket(px: Int): Int = when { px <= 226 -> 226; px <= 544 -> 544; else -> 1080 }
}
