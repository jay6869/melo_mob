package app.melo.data

/** Provider order carries the musical similarity. Local matches need a connection to this seed. */
object SongRadio {
    fun tracks(seed: Track, related: List<Track>, library: LibraryState, downloaded: List<Track>,
               online: Boolean, discovery: Float, queued: List<Track> = emptyList(), count: Int = 24,
               session: SessionSnapshot = SessionSnapshot(), mode: SessionMode = SessionMode.KEEP_MOOD): List<Track> {
        val seedArtist = SongIdentity.artistKey(seed)
        val seedId = SongIdentity.videoKey(seed)
        val offlineIds = downloaded.map(SongIdentity::videoKey).toSet()
        val together = library.playlists.filter { list -> list.tracks.any { SongIdentity.videoKey(it) == seedId } }.flatMap { it.tracks }
        val known = (downloaded + library.local + library.liked + library.history).distinctBy(SongIdentity::videoKey)
        val moves = library.transitions[seedArtist].orEmpty()
        val neighbours = known.filter { track ->
            val artist = SongIdentity.artistKey(track)
            (artist == seedArtist && artist.isNotBlank() && artist !in setOf("on your device", "unknown artist")) ||
                moves[artist]?.let { it.plays >= 2 && it.keepRate() > .6 } == true
        }
        val pools = listOf(related, together + neighbours).map { pool ->
            if (online) pool else pool.filter { it.local || SongIdentity.videoKey(it) in offlineIds }
        }.filter(List<Track>::isNotEmpty)
        return RadioRanker.pick(RadioRequest(pools, seed, library, discovery, session, queued, count, mode, allowLocal = true))
    }
}
