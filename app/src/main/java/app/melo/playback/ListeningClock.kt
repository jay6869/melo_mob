package app.melo.playback

/** Wall-time accounting ignores seeks, buffering, and pauses instead of treating them as listens. */
class ListeningClock {
    var listenedMs: Long = 0; private set
    var consumedMediaMs: Long = 0; private set
    private var time = -1L
    private var position = 0L
    private var wasPlaying = false
    fun sample(nowMs: Long, positionMs: Long, playing: Boolean, speed: Float) {
        if (time >= 0 && wasPlaying && playing) {
            val elapsed = (nowMs - time).coerceIn(0, 2000)
            val advanced = positionMs - position
            if (advanced >= 0 && advanced <= elapsed * speed + 1500) { listenedMs += elapsed; consumedMediaMs += advanced }
        }
        time = nowMs; position = positionMs; wasPlaying = playing
    }
    fun reset() { listenedMs = 0; consumedMediaMs = 0; time = -1; wasPlaying = false; position = 0 }
}
