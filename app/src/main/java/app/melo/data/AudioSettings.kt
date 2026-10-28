package app.melo.data

import org.json.JSONArray
import org.json.JSONObject

data class AudioSettings(
    val equalizer: Boolean = false, val bands: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassDb: Int = 0, val normalize: Boolean = false, val speed: Float = 1f,
    val gapless: Boolean = true, val crossfadeSeconds: Float = 0f
) {
    fun safe() = copy(bands = List(5) { bands.getOrElse(it) { 0 }.coerceIn(-12, 12) }, bassDb = bassDb.coerceIn(0, 12),
        speed = speed.takeIf(Float::isFinite)?.coerceIn(.5f, 2f) ?: 1f,
        crossfadeSeconds = crossfadeSeconds.takeIf(Float::isFinite)?.coerceIn(0f, 12f) ?: 0f)
    fun toJson(): String = JSONObject().put("equalizer", equalizer).put("bands", JSONArray(bands)).put("bassDb", bassDb)
        .put("normalize", normalize).put("speed", speed.toDouble()).put("gapless", gapless).put("crossfade", crossfadeSeconds.toDouble()).toString()
    companion object {
        val FREQUENCIES = listOf(60, 230, 910, 3600, 14000)
        fun fromJson(value: String?): AudioSettings = runCatching {
            if (value == null) return AudioSettings()
            val json = JSONObject(value)
            AudioSettings(json.optBoolean("equalizer"), List(5) { json.optJSONArray("bands")?.optInt(it) ?: 0 }, json.optInt("bassDb"),
                json.optBoolean("normalize"), json.optDouble("speed", 1.0).toFloat(), json.optBoolean("gapless", true), json.optDouble("crossfade").toFloat()).safe()
        }.getOrDefault(AudioSettings())
    }
}
