package app.melo.data

import android.content.ContentValues
import android.content.Context
import android.annotation.SuppressLint
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One serialized writer, indexed IDs, and no library I/O on the UI thread. */
class LibraryStore(context: Context) : SQLiteOpenHelper(context, "melo.db", null, 5) {
    private val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(LibraryState())
    val state = mutableState.asStateFlow()
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val preferenceMutex = Mutex()
    private val mutablePreferences = MutableStateFlow(readPreferences())
    val preferences = mutablePreferences.asStateFlow()
    private val mutableInsightRevision = MutableStateFlow(0L)
    val insightRevision = mutableInsightRevision.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE tracks(id TEXT PRIMARY KEY, title TEXT NOT NULL, artist TEXT NOT NULL, artwork TEXT NOT NULL, duration INTEGER NOT NULL, url TEXT NOT NULL, local INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE likes(track_id TEXT PRIMARY KEY, added INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE history(track_id TEXT PRIMARY KEY, played INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE playlist_tracks(playlist_id INTEGER NOT NULL, track_id TEXT NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(playlist_id, track_id))")
        db.execSQL("CREATE TABLE searches(query TEXT PRIMARY KEY, used INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX playlist_order ON playlist_tracks(playlist_id, position)")
        createDiscoveryTables(db)
        createTransitionTable(db)
        createInsightTable(db)
        createMomentTable(db)
    }
    private fun createDiscoveryTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS listening(track_id TEXT PRIMARY KEY, plays INTEGER NOT NULL DEFAULT 0, skips INTEGER NOT NULL DEFAULT 0, replays INTEGER NOT NULL DEFAULT 0, completions INTEGER NOT NULL DEFAULT 0, listened_ms INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS feedback(track_id TEXT PRIMARY KEY, added INTEGER NOT NULL)")
    }
    private fun createTransitionTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS transitions(from_artist TEXT NOT NULL, to_artist TEXT NOT NULL, plays INTEGER NOT NULL DEFAULT 0, skips INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL, PRIMARY KEY(from_artist, to_artist))")
    }
    private fun createInsightTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS listening_days(track_id TEXT NOT NULL, day TEXT NOT NULL, listened_ms INTEGER NOT NULL DEFAULT 0, plays INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(track_id, day))")
        db.execSQL("CREATE INDEX IF NOT EXISTS listening_day ON listening_days(day)")
    }
    private fun createMomentTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS listening_moments(track_id TEXT NOT NULL, part TEXT NOT NULL, listened_ms INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL, PRIMARY KEY(track_id,part))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createDiscoveryTables(db)
        if (oldVersion < 3) createTransitionTable(db)
        if (oldVersion < 4) createInsightTable(db)
        if (oldVersion < 5) createMomentTable(db)
    }

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { refresh(); loaded.complete(Unit); Unit } }
    suspend fun awaitLoaded() = loaded.await()

    private fun save(track: Track) {
        writableDatabase.insertWithOnConflict("tracks", null, ContentValues().apply {
            put("id", track.id); put("title", track.title); put("artist", track.artist)
            put("artwork", track.artwork); put("duration", track.durationSeconds)
            put("url", track.url); put("local", if (track.local) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private suspend fun write(block: () -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = writableDatabase
            db.beginTransaction()
            try {
                block()
                db.execSQL("DELETE FROM tracks WHERE local=0 AND id NOT IN (SELECT track_id FROM likes) AND id NOT IN (SELECT track_id FROM history) AND id NOT IN (SELECT track_id FROM playlist_tracks) AND id NOT IN (SELECT track_id FROM listening) AND id NOT IN (SELECT track_id FROM feedback) AND id NOT IN (SELECT track_id FROM listening_days)")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            refresh()
        }
    }

    suspend fun toggleLike(track: Track) = write {
        save(track)
        val removed = writableDatabase.delete("likes", "track_id=?", arrayOf(track.id))
        if (removed == 0) writableDatabase.execSQL("INSERT INTO likes VALUES(?,?)", arrayOf<Any>(track.id, System.currentTimeMillis()))
    }
    suspend fun recordPlay(track: Track) = write {
        save(track)
        writableDatabase.execSQL("INSERT OR REPLACE INTO history VALUES(?,?)", arrayOf<Any>(track.id, System.currentTimeMillis()))
        writableDatabase.execSQL("DELETE FROM history WHERE track_id NOT IN (SELECT track_id FROM history ORDER BY played DESC LIMIT 200)")
        addInsight(track, java.time.LocalDate.now(), 0, 1)
    }
    suspend fun addLocal(tracks: List<Track>) = write { tracks.forEach(::save) }
    suspend fun createPlaylist(name: String, firstTrack: Track? = null) = write {
        val clean = name.trim().take(80)
        require(clean.isNotEmpty()) { "Give your playlist a name." }
        val id = writableDatabase.insertOrThrow("playlists", null, ContentValues().apply { put("name", clean) })
        if (firstTrack != null) {
            save(firstTrack)
            writableDatabase.execSQL("INSERT INTO playlist_tracks VALUES(?,?,0)", arrayOf<Any>(id, firstTrack.id))
        }
    }
    suspend fun createPlaylistWithTracks(name: String, tracks: List<Track>) = write {
        val clean = name.trim().take(80)
        require(clean.isNotEmpty()) { "Give your playlist a name." }
        val id = writableDatabase.insertOrThrow("playlists", null, ContentValues().apply { put("name", clean) })
        tracks.distinctBy(Track::id).take(150).forEachIndexed { index, track ->
            save(track); writableDatabase.execSQL("INSERT INTO playlist_tracks VALUES(?,?,?)", arrayOf<Any>(id, track.id, index))
        }
    }
    suspend fun deletePlaylist(id: Long) = write {
        writableDatabase.delete("playlist_tracks", "playlist_id=?", arrayOf(id.toString()))
        writableDatabase.delete("playlists", "id=?", arrayOf(id.toString()))
    }
    /** Returns false when the track was already in the playlist. */
    suspend fun addToPlaylist(id: Long, track: Track): Boolean {
        var added = false
        write {
            save(track)
            added = writableDatabase.compileStatement("INSERT OR IGNORE INTO playlist_tracks VALUES(?,?,(SELECT COALESCE(MAX(position),-1)+1 FROM playlist_tracks WHERE playlist_id=?))").use { statement ->
                statement.bindLong(1, id); statement.bindString(2, track.id); statement.bindLong(3, id)
                statement.executeInsert() != -1L
            }
        }
        return added
    }
    suspend fun removeFromPlaylist(id: Long, track: Track) = write {
        writableDatabase.delete("playlist_tracks", "playlist_id=? AND track_id=?", arrayOf(id.toString(), track.id))
    }
    suspend fun rememberSearch(query: String) = write {
        val clean = query.trim().take(200)
        if (clean.isNotEmpty()) writableDatabase.execSQL("INSERT OR REPLACE INTO searches VALUES(?,?)", arrayOf<Any>(clean, System.currentTimeMillis()))
        writableDatabase.execSQL("DELETE FROM searches WHERE query NOT IN (SELECT query FROM searches ORDER BY used DESC LIMIT 12)")
    }
    /** The recent-search chip's remove action does not erase listening history. */
    suspend fun forgetSearch(query: String) = write { writableDatabase.delete("searches", "query=?", arrayOf(query)) }
    suspend fun clearHistory() = write {
        writableDatabase.delete("history", null, null); writableDatabase.delete("searches", null, null)
        writableDatabase.delete("listening", null, null); writableDatabase.delete("transitions", null, null)
        writableDatabase.delete("listening_days", null, null)
        writableDatabase.delete("listening_moments", null, null)
        mutableInsightRevision.value++
    }
    suspend fun recordInsight(track: Track, listenedMs: Long, day: java.time.LocalDate,
                             moment: ListeningMoment = ListeningMoment.at(java.time.LocalTime.now().hour)) = write {
        if (listenedMs <= 0) return@write
        save(track)
        addInsight(track, day, listenedMs.coerceAtMost(24 * 60 * 60_000L), 0)
        writableDatabase.execSQL("INSERT OR IGNORE INTO listening_moments(track_id,part,updated) VALUES(?,?,?)", arrayOf<Any>(track.id, moment.name, System.currentTimeMillis()))
        writableDatabase.execSQL("UPDATE listening_moments SET listened_ms=listened_ms+?,updated=? WHERE track_id=? AND part=?",
            arrayOf<Any>(listenedMs.coerceAtMost(24 * 60 * 60_000L), System.currentTimeMillis(), track.id, moment.name))
        writableDatabase.execSQL("DELETE FROM listening_moments WHERE rowid NOT IN (SELECT rowid FROM listening_moments ORDER BY updated DESC LIMIT 4000)")
    }
    private fun addInsight(track: Track, day: java.time.LocalDate, listenedMs: Long, plays: Int) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO listening_days(track_id,day) VALUES(?,?)", arrayOf(track.id, day.toString()))
        writableDatabase.execSQL("UPDATE listening_days SET listened_ms=listened_ms+?, plays=plays+? WHERE track_id=? AND day=?",
            arrayOf<Any>(listenedMs, plays, track.id, day.toString()))
        mutableInsightRevision.value++
    }
    suspend fun insights(period: InsightPeriod, date: java.time.LocalDate): ListeningInsights = withContext(Dispatchers.IO) { mutex.withLock {
        val start = period.start(date)
        val rows = readableDatabase.rawQuery("SELECT t.*,d.day,d.listened_ms,d.plays FROM listening_days d JOIN tracks t ON t.id=d.track_id WHERE d.day>=? AND d.day<? ORDER BY d.day",
            arrayOf(start.toString(), period.next(start).toString())).use { cursor -> buildList {
                while (cursor.moveToNext()) add(DailyListening(cursor.track(), java.time.LocalDate.parse(cursor.getString(cursor.getColumnIndexOrThrow("day"))),
                    cursor.getLong(cursor.getColumnIndexOrThrow("listened_ms")), cursor.getInt(cursor.getColumnIndexOrThrow("plays"))))
            } }
        ListeningInsights.summarize(rows, period, start)
    } }
    /** One step of a listening session: did the listener stay with [to] after [from]? Same-artist runs aren't recorded. */
    suspend fun recordTransition(from: String, to: String, skipped: Boolean) = write {
        if (from.isBlank() || to.isBlank() || from == to) return@write
        writableDatabase.execSQL("INSERT OR IGNORE INTO transitions(from_artist,to_artist,updated) VALUES(?,?,?)", arrayOf<Any>(from, to, System.currentTimeMillis()))
        writableDatabase.execSQL("UPDATE transitions SET plays=plays+?, skips=skips+?, updated=? WHERE from_artist=? AND to_artist=?",
            arrayOf<Any>(if (skipped) 0 else 1, if (skipped) 1 else 0, System.currentTimeMillis(), from, to))
        writableDatabase.execSQL("DELETE FROM transitions WHERE rowid NOT IN (SELECT rowid FROM transitions ORDER BY updated DESC LIMIT 3000)")
    }
    suspend fun dismiss(track: Track) = write {
        save(track)
        writableDatabase.execSQL("INSERT OR REPLACE INTO feedback VALUES(?,?)", arrayOf<Any>(track.id, System.currentTimeMillis()))
    }
    suspend fun resetFeedback() = write { writableDatabase.delete("feedback", null, null) }
    suspend fun recordListening(track: Track, listenedMs: Long, skipped: Boolean, completed: Boolean) = write {
        if (listenedMs < 1_000) return@write
        save(track)
        val eligible = if (listenedMs >= 5_000) 1 else 0
        writableDatabase.execSQL("INSERT OR IGNORE INTO listening(track_id,updated) VALUES(?,?)", arrayOf<Any>(track.id, System.currentTimeMillis()))
        writableDatabase.execSQL("UPDATE listening SET replays=replays+CASE WHEN plays>0 THEN ? ELSE 0 END, plays=plays+?, skips=skips+?, completions=completions+?, listened_ms=listened_ms+?, updated=? WHERE track_id=?",
            arrayOf<Any>(eligible, eligible, if (skipped) 1 else 0, if (completed) 1 else 0, listenedMs.coerceAtMost(24 * 60 * 60_000L), System.currentTimeMillis(), track.id))
        writableDatabase.execSQL("DELETE FROM listening WHERE track_id NOT IN (SELECT track_id FROM listening ORDER BY updated DESC LIMIT 2000)")
    }

    @SuppressLint("ApplySharedPref") // Runs on IO; publish settings only once the disk write finishes.
    suspend fun setPreferences(value: Preferences) = preferenceMutex.withLock {
        withContext(Dispatchers.IO) {
            check(prefs.edit().putBoolean("preload", value.preload).putBoolean("cacheAudio", value.cacheAudio)
                .putBoolean("wifiOnlyPreload", value.wifiOnlyPreload).putBoolean("highQuality", value.highQuality)
                .putString("themeMode", value.themeMode.name).putFloat("discovery", value.discovery.coerceIn(0f, 1f))
                .putString("audio", value.audio.safe().toJson()).putBoolean("autoplay", value.autoplay).commit()) { "Couldn't save your settings. Please try again." }
        }
        mutablePreferences.value = value.copy(discovery = value.discovery.coerceIn(0f, 1f), audio = value.audio.safe())
    }
    private fun readPreferences() = Preferences(
        preload = prefs.getBoolean("preload", true), cacheAudio = prefs.getBoolean("cacheAudio", true),
        wifiOnlyPreload = prefs.getBoolean("wifiOnlyPreload", true), highQuality = prefs.getBoolean("highQuality", true),
        themeMode = ThemeMode.fromStored(prefs.getString("themeMode", null)),
        discovery = prefs.getFloat("discovery", .65f).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: .65f,
        audio = AudioSettings.fromJson(prefs.getString("audio", null)),
        autoplay = prefs.getBoolean("autoplay", true)
    )

    private fun Cursor.track() = Track(
        getString(getColumnIndexOrThrow("id")), getString(getColumnIndexOrThrow("title")),
        getString(getColumnIndexOrThrow("artist")), getString(getColumnIndexOrThrow("artwork")),
        getLong(getColumnIndexOrThrow("duration")), getString(getColumnIndexOrThrow("url")),
        local = getInt(getColumnIndexOrThrow("local")) == 1
    )
    private fun queryTracks(sql: String, args: Array<String>? = null): List<Track> =
        readableDatabase.rawQuery(sql, args).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.track()) } }

    private fun refresh() {
        val lists = readableDatabase.rawQuery("SELECT id,name FROM playlists ORDER BY id DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    add(MeloPlaylist(id, cursor.getString(1), queryTracks("SELECT t.* FROM tracks t JOIN playlist_tracks p ON t.id=p.track_id WHERE p.playlist_id=? ORDER BY p.position", arrayOf(id.toString()))))
                }
            }
        }
        val searches = readableDatabase.rawQuery("SELECT query FROM searches ORDER BY used DESC", null).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        val listening = readableDatabase.rawQuery("SELECT track_id,plays,skips,replays,completions,listened_ms FROM listening", null).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), ListeningStats(cursor.getInt(1), cursor.getInt(2), cursor.getInt(3), cursor.getInt(4), cursor.getLong(5))) }
        }
        val dismissed = readableDatabase.rawQuery("SELECT track_id FROM feedback", null).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        val transitions = readableDatabase.rawQuery("SELECT from_artist,to_artist,plays,skips FROM transitions", null).use { cursor ->
            val moves = mutableMapOf<String, MutableMap<String, TransitionStats>>()
            while (cursor.moveToNext()) moves.getOrPut(cursor.getString(0)) { mutableMapOf() }[cursor.getString(1)] = TransitionStats(cursor.getInt(2), cursor.getInt(3))
            moves
        }
        val moments = readableDatabase.rawQuery("SELECT track_id,part,listened_ms FROM listening_moments", null).use { cursor ->
            val parts = mutableMapOf<ListeningMoment, MutableMap<String, Long>>()
            while (cursor.moveToNext()) ListeningMoment.entries.firstOrNull { it.name == cursor.getString(1) }?.let { part ->
                parts.getOrPut(part) { mutableMapOf() }[cursor.getString(0)] = cursor.getLong(2)
            }
            parts
        }
        mutableState.value = LibraryState(
            queryTracks("SELECT t.* FROM tracks t JOIN likes l ON t.id=l.track_id ORDER BY l.added DESC"),
            queryTracks("SELECT t.* FROM tracks t JOIN history h ON t.id=h.track_id ORDER BY h.played DESC"),
            queryTracks("SELECT * FROM tracks WHERE local=1 ORDER BY title COLLATE NOCASE"), lists, searches, listening, dismissed, transitions, moments
        )
    }
}
