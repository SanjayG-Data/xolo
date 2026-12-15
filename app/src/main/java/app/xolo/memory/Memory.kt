package app.xolo.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.xolo.debug.XoloLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Xolo remembers, in a small database in the app's private storage.
 * It survives app updates (not uninstalling); Backup/Restore moves it to a new phone.
 * Privacy switch: while on, nothing new is remembered (and the camera is off).
 */
class Memory(context: Context) {
    private val helper = Helper(context.applicationContext)
    private val prefs = context.getSharedPreferences("xolo_memory", Context.MODE_PRIVATE)

    private val _privacy = MutableStateFlow(prefs.getBoolean("privacy", false))
    /** true = pause watching and remembering. */
    val privacy: StateFlow<Boolean> = _privacy.asStateFlow()

    private val _changes = MutableStateFlow(0)
    /** Goes up whenever something is added or deleted (the memory screen reloads). */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun setPrivacy(on: Boolean) {
        _privacy.value = on
        prefs.edit().putBoolean("privacy", on).apply()
        XoloLog.i(TAG, if (on) "privacy on: not watching or remembering" else "privacy off")
    }

    suspend fun logEvent(kind: EventKind, detail: String = "", minutes: Int? = null, at: Long = System.currentTimeMillis()) {
        if (_privacy.value) return
        io {
            insert("events", ContentValues().apply {
                put("at", at); put("kind", kind.name); put("detail", detail)
                if (minutes != null) put("minutes", minutes) else putNull("minutes")
            })
        }
    }

    suspend fun addFact(text: String, source: String = "told"): Boolean {
        if (_privacy.value || text.isBlank()) return false
        io {
            // The same fact twice: keep one (it would only take up room in every message).
            val dup = helper.readableDatabase.rawQuery("SELECT 1 FROM facts WHERE lower(text) = lower(?) LIMIT 1", arrayOf(text.trim()))
                .use { it.moveToFirst() }
            if (!dup) insert("facts", ContentValues().apply {
                put("at", System.currentTimeMillis()); put("text", text.trim()); put("source", source)
            })
        }
        return true
    }

    suspend fun facts(): List<Fact> = io {
        helper.readableDatabase.rawQuery("SELECT id, at, text, source FROM facts ORDER BY at DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(Fact(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3))) }
        }
    }

    suspend fun events(limit: Int = 200, kind: EventKind? = null): List<MemoryEvent> = io {
        val where = if (kind != null) "WHERE kind = ?" else ""
        val args = if (kind != null) arrayOf(kind.name) else null
        helper.readableDatabase.rawQuery(
            "SELECT id, at, kind, detail, minutes FROM events $where ORDER BY at DESC LIMIT $limit", args,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val k = runCatching { EventKind.valueOf(c.getString(2)) }.getOrNull() ?: continue
                    add(MemoryEvent(c.getLong(0), c.getLong(1), k, c.getString(3) ?: "", if (c.isNull(4)) null else c.getInt(4)))
                }
            }
        }
    }

    suspend fun deleteFact(id: Long) = io { delete("facts", id) }

    // Timers, alarms and reminders (allowed even with the privacy switch: you asked for them).
    suspend fun addAlarm(at: Long, kind: String, label: String, seconds: Long?): Long = io {
        helper.writableDatabase.insert("alarms", null, ContentValues().apply {
            put("at", at); put("kind", kind); put("label", label)
            if (seconds != null) put("seconds", seconds) else putNull("seconds")
        })
    }

    suspend fun alarms(): List<StoredAlarm> = io {
        helper.readableDatabase.rawQuery("SELECT id, at, kind, label, seconds FROM alarms ORDER BY at", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(StoredAlarm(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3) ?: "", if (c.isNull(4)) null else c.getLong(4)))
                }
            }
        }
    }

    suspend fun deleteAlarm(id: Long) = io { helper.writableDatabase.delete("alarms", "id = ?", arrayOf(id.toString())); Unit }
    suspend fun deleteEvent(id: Long) = io { delete("events", id) }

    /** Events from [since] (ms) on, oldest first (for patterns, the diary and "my week"). */
    suspend fun eventsSince(since: Long): List<MemoryEvent> = io {
        helper.readableDatabase.rawQuery(
            "SELECT id, at, kind, detail, minutes FROM events WHERE at >= ? ORDER BY at", arrayOf(since.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val k = runCatching { EventKind.valueOf(c.getString(2)) }.getOrNull() ?: continue
                    add(MemoryEvent(c.getLong(0), c.getLong(1), k, c.getString(3) ?: "", if (c.isNull(4)) null else c.getInt(4)))
                }
            }
        }
    }

    // ---- Small named values ("about you" profile, which habits were asked about...) ----

    suspend fun getValue(key: String): String? = io {
        helper.readableDatabase.rawQuery("SELECT value FROM kv WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }

    /** [value] null deletes it. Written even with the privacy switch (they are settings, not new memories). */
    suspend fun setValue(key: String, value: String?) = io {
        val db = helper.writableDatabase
        if (value == null) db.delete("kv", "key = ?", arrayOf(key))
        else db.insertWithOnConflict("kv", null, ContentValues().apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE)
        _changes.value++
    }

    // ---- Diary (written by Xolo at night) ----

    suspend fun addDiary(day: String, text: String): Boolean {
        if (_privacy.value || text.isBlank()) return false
        io {
            helper.writableDatabase.delete("diary", "day = ?", arrayOf(day))
            insert("diary", ContentValues().apply { put("day", day); put("text", text.trim()) })
        }
        return true
    }

    suspend fun diary(limit: Int = 60): List<DiaryEntry> = io {
        helper.readableDatabase.rawQuery("SELECT id, day, text FROM diary ORDER BY day DESC LIMIT $limit", null).use { c ->
            buildList { while (c.moveToNext()) add(DiaryEntry(c.getLong(0), c.getString(1), c.getString(2))) }
        }
    }

    suspend fun deleteDiary(id: Long) = io { delete("diary", id) }

    // ---- Imported notes (you chose to import them, so the privacy switch doesn't block it) ----

    /** Stores a note as pieces (for searching). Returns the number of pieces. */
    suspend fun addNote(title: String, pieces: List<String>): Int = io {
        val db = helper.writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            db.delete("notes", "title = ?", arrayOf(title)) // importing the same file again replaces it
            pieces.forEach { p ->
                db.insertOrThrow("notes", null, ContentValues().apply { put("at", now); put("title", title); put("text", p) })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        _changes.value++
        pieces.size
    }

    suspend fun notes(): List<NotePiece> = io {
        helper.readableDatabase.rawQuery("SELECT id, at, title, text FROM notes ORDER BY title, id", null).use { c ->
            buildList { while (c.moveToNext()) add(NotePiece(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3))) }
        }
    }

    suspend fun deleteNote(title: String) = io {
        helper.writableDatabase.delete("notes", "title = ?", arrayOf(title))
        _changes.value++
    }

    suspend fun forgetEverything() = io {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            TABLES.forEach { db.delete(it, null, null) }
            db.delete("alarms", null, null) // reminder texts are memories too
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        XoloLog.i(TAG, "forgot everything")
        _changes.value++
    }

    /** Everything as JSON, for a backup file you keep yourself. */
    suspend fun exportJson(): String = io {
        val db = helper.readableDatabase
        val root = JSONObject()
        root.put("format", "xolo-memory")
        root.put("version", 1)
        root.put("exported", System.currentTimeMillis())
        for (table in TABLES) {
            val rows = JSONArray()
            db.rawQuery("SELECT * FROM $table", null).use { c ->
                while (c.moveToNext()) {
                    val row = JSONObject()
                    for (i in 0 until c.columnCount) {
                        val name = c.getColumnName(i)
                        if (name == "id") continue
                        when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_INTEGER -> row.put(name, c.getLong(i))
                            android.database.Cursor.FIELD_TYPE_FLOAT -> row.put(name, c.getDouble(i))
                            android.database.Cursor.FIELD_TYPE_NULL -> row.put(name, JSONObject.NULL)
                            else -> row.put(name, c.getString(i))
                        }
                    }
                    rows.put(row)
                }
            }
            root.put(table, rows)
        }
        root.toString(1)
    }

    /** Replaces everything with a backup made by [exportJson]. Returns the number of items restored. */
    suspend fun importJson(json: String): Int = io {
        val root = JSONObject(json)
        require(root.optString("format") == "xolo-memory") { "This is not a Xolo memory backup." }
        require(root.optInt("version", 1) <= 1) { "This backup was made by a newer Xolo." }
        // A backup without any of the tables would only wipe the memory: refuse it.
        require(TABLES.any { root.optJSONArray(it) != null }) { "This backup is empty." }
        val db = helper.writableDatabase
        var count = 0
        db.beginTransaction()
        try {
            TABLES.forEach { db.delete(it, null, null) }
            for (table in TABLES) {
                val rows = root.optJSONArray(table) ?: continue
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = ContentValues()
                    for (key in row.keys()) {
                        if (key !in COLUMNS.getValue(table)) continue // ignore unknown columns
                        when (val v = row.get(key)) {
                            JSONObject.NULL -> values.putNull(key)
                            is Int -> values.put(key, v.toLong())
                            is Long -> values.put(key, v)
                            is Double -> values.put(key, v)
                            else -> values.put(key, v.toString())
                        }
                    }
                    db.insertOrThrow(table, null, values) // a bad row cancels the whole restore
                    count++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        XoloLog.i(TAG, "restored $count items from a backup")
        _changes.value++
        count
    }

    private fun insert(table: String, values: ContentValues) {
        helper.writableDatabase.insert(table, null, values)
        _changes.value++
    }

    private fun delete(table: String, id: Long) {
        helper.writableDatabase.delete(table, "id = ?", arrayOf(id.toString()))
        _changes.value++
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "xolo_memory.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, kind TEXT NOT NULL, detail TEXT, minutes INTEGER)")
            db.execSQL("CREATE INDEX events_at ON events(at)")
            db.execSQL("CREATE TABLE facts (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, text TEXT NOT NULL, source TEXT NOT NULL)")
            // Used from Phase 5c on (nightly diary, "about you" profile, imported notes).
            db.execSQL("CREATE TABLE diary (id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, text TEXT NOT NULL)")
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL)")
            db.execSQL("CREATE TABLE kv (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL UNIQUE, value TEXT)")
            createAlarms(db)
        }

        private fun createAlarms(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS alarms (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, kind TEXT NOT NULL, label TEXT, seconds INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Never drop tables: memory must survive updates. Each version only adds.
            if (oldVersion < 2) createAlarms(db) // Phase 5b: timers, alarms, reminders
        }

        /** An older Xolo installed over a newer one: newer versions only add, so keep everything as it is. */
        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            XoloLog.w(TAG, "memory database is from a newer Xolo (v$oldVersion); keeping it as it is")
        }
    }

    private companion object {
        const val TAG = "Memory"
        val TABLES = listOf("events", "facts", "diary", "notes", "kv")
        val COLUMNS = mapOf(
            "events" to setOf("at", "kind", "detail", "minutes"),
            "facts" to setOf("at", "text", "source"),
            "diary" to setOf("day", "text"),
            "notes" to setOf("at", "title", "text"),
            "kv" to setOf("key", "value"),
        )
    }
}
