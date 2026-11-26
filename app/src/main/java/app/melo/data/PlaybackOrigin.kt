package app.melo.data

import org.json.JSONObject

/** A collection's identity travels with each queue entry, independently of the page being browsed. */
data class PlaybackOrigin(val title: String, val collection: Track? = null, val playlistId: Long? = null, val mix: DiscoveryKind? = null,
                          val radioSeed: Track? = null) {
    val key: String get() = when {
        playlistId != null -> "playlist:$playlistId"
        mix != null -> "mix:$mix"
        radioSeed != null -> "radio:${radioSeed.id}"
        else -> "collection:${collection?.id}"
    }

    fun toJson(): JSONObject = JSONObject().put("title", title).apply {
        playlistId?.let { put("playlistId", it) }
        mix?.let { put("mix", it.name) }
        radioSeed?.let { seed -> put("radio", JSONObject().put("id", seed.id).put("title", seed.title).put("artist", seed.artist)
            .put("url", seed.url).put("artwork", seed.artwork).put("local", seed.local).put("duration", seed.durationSeconds)) }
        collection?.let { track -> put("collection", JSONObject().put("id", track.id).put("title", track.title)
            .put("artist", track.artist).put("artwork", track.artwork).put("url", track.url).put("kind", track.kind.name)) }
    }

    companion object {
        fun fromJson(json: JSONObject?): PlaybackOrigin? = runCatching {
            json ?: return null
            val title = json.getString("title")
            val playlist = json.optLong("playlistId").takeIf { it > 0 }
            val mix = DiscoveryKind.entries.firstOrNull { it.name == json.optString("mix") }
            val seed = json.optJSONObject("radio")?.let { item -> Track(item.getString("id"), item.getString("title"),
                item.getString("artist"), item.optString("artwork"), item.optLong("duration"), item.getString("url"), local = item.optBoolean("local")) }
            val collection = json.optJSONObject("collection")?.let { item ->
                val kind = ItemKind.entries.firstOrNull { it.name == item.optString("kind") && it in listOf(ItemKind.ALBUM, ItemKind.PLAYLIST) } ?: return null
                Track(item.getString("id"), item.getString("title"), item.optString("artist"), item.optString("artwork"), url = item.getString("url"), kind = kind)
            }
            if (title.isBlank() || listOf(playlist, mix, collection, seed).count { it != null } != 1) null else PlaybackOrigin(title, collection, playlist, mix, seed)
        }.getOrNull()
    }
}
