package com.twin.launcher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

/**
 * Twin's small database (Android's built-in SQLite, no extra library): the game list that shows
 * instantly at start, which picture each game uses, what SteamGridDB matched / couldn't find,
 * play time, favorites, how each game's picture is framed on the top screen, and your lists
 * (your own order, hidden items, groups, recent, the dock …), and the Free style grid layouts.
 * Replaces the old library.json / art_choice.json (and the per-game keys and long text lists that used
 * to live in SharedPreferences, which rewrote one big file on every change).
 *
 * Changing the layout later: raise [VERSION] and add the change in [Helper.onUpgrade].
 */
object Db {
    private const val VERSION = 10
    private var helper: Helper? = null
    /** One thread for all writes, so they happen in the order they were asked for. */
    private val writer = Executors.newSingleThreadExecutor()

    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, "twin.db", null, VERSION) {
        init { setWriteAheadLoggingEnabled(true) }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE games (path TEXT PRIMARY KEY, system TEXT NOT NULL, title TEXT NOT NULL)")
            db.execSQL("CREATE TABLE art_choice (key TEXT PRIMARY KEY, file TEXT NOT NULL)")
            createSgdbTables(db)
            createStateTables(db)
            createListTables(db)
            createGridTables(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Version 1: games + art_choice. Version 2: SteamGridDB matches and misses.
            if (oldVersion < 3) createSgdbTables(db)   // 2: matches / misses, 3: no-picture marks
            // 4: play time, favorites, picture framing. 5: your lists (order, hidden, groups, recent, dock …).
            // 6: phones that ran an early build with database version 4 (other table names / columns) are put right.
            // Every create is "IF NOT EXISTS", so running them again on a database that has them is harmless.
            val early = oldVersion in 4..5 && try { hasEarlyLayout(db) } catch (_: Throwable) { false }
            if (early) {
                try { db.execSQL("ALTER TABLE playtime RENAME TO playtime_early") } catch (_: Throwable) { }
            }
            createStateTables(db)
            createListTables(db)
            if (early) {
                try { moveEarlyLayout(db) } catch (_: Throwable) { }     // never stop the app from starting over this
            }
            // 7: which emulator app a running game belongs to (for real play time)
            if (oldVersion < 7) {
                try {
                    if (!hasColumn(db, "play_session", "pkg")) db.execSQL("ALTER TABLE play_session ADD COLUMN pkg TEXT NOT NULL DEFAULT ''")
                } catch (_: Throwable) { }
            }
            // 8: Free style grid layouts. 9: widgets in the Scroll / Pages grid. 10: tile sizes there
            createGridTables(db)
        }

        private fun tableExists(db: SQLiteDatabase, name: String): Boolean =
            db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

        private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
            db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                var found = false
                while (c.moveToNext()) if (c.getString(1) == column) found = true
                found
            }

        /** The early version-4 layout: play time with last_at / sessions, and tables frames / box_first. */
        private fun hasEarlyLayout(db: SQLiteDatabase): Boolean =
            (tableExists(db, "playtime") && hasColumn(db, "playtime", "last_at")) ||
                tableExists(db, "frames") || tableExists(db, "box_first")

        /** Copies what the early layout saved into the current tables, then removes the old ones. */
        private fun moveEarlyLayout(db: SQLiteDatabase) {
            if (tableExists(db, "playtime_early")) {
                db.execSQL("INSERT OR IGNORE INTO playtime (key, total_ms, last_ms, plays) SELECT key, total_ms, last_at, sessions FROM playtime_early")
                db.execSQL("DROP TABLE playtime_early")
            }
            if (tableExists(db, "frames")) {
                db.execSQL("INSERT OR IGNORE INTO frame (path, fx, fy, zoom) SELECT path, fx, fy, zoom FROM frames")
                db.execSQL("DROP TABLE frames")
            }
            if (tableExists(db, "box_first")) {
                db.execSQL("INSERT OR IGNORE INTO frame_box (path) SELECT path FROM box_first")
                db.execSQL("DROP TABLE box_first")
            }
        }

        private fun createListTables(db: SQLiteDatabase) {
            // One row per item, in order. list_name says a list exists even when it is empty (an emptied dock is not "never set").
            db.execSQL("CREATE TABLE IF NOT EXISTS list_item (name TEXT NOT NULL, pos INTEGER NOT NULL, value TEXT NOT NULL, PRIMARY KEY (name, pos))")
            db.execSQL("CREATE TABLE IF NOT EXISTS list_name (name TEXT PRIMARY KEY)")
        }

        private fun createGridTables(db: SQLiteDatabase) {
            // Free style (Settings → Game grid): one row per layout (style + screen + list, and the grid size it was
            // made for), one row per tile in it: where it is (page, column, row), its size, and for widgets what they are.
            db.execSQL("CREATE TABLE IF NOT EXISTS grid_layout (layout TEXT PRIMARY KEY, rows INTEGER NOT NULL, cols INTEGER NOT NULL, pages INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS grid_cell (layout TEXT NOT NULL, id TEXT NOT NULL, page INTEGER NOT NULL, col INTEGER NOT NULL, " +
                "row INTEGER NOT NULL, w INTEGER NOT NULL, h INTEGER NOT NULL, widget TEXT NOT NULL DEFAULT '', extra TEXT NOT NULL DEFAULT '', " +
                "PRIMARY KEY (layout, id))")
            // Widgets in the Scroll / Pages grid: one row per widget of a list (screen + list), in order. pos = how
            // many tiles of the list come before it.
            db.execSQL("CREATE TABLE IF NOT EXISTS flow_widget (list TEXT NOT NULL, id TEXT NOT NULL, ord INTEGER NOT NULL, " +
                "pos INTEGER NOT NULL, kind TEXT NOT NULL, w INTEGER NOT NULL, h INTEGER NOT NULL, extra TEXT NOT NULL DEFAULT '', " +
                "PRIMARY KEY (list, id))")
            // Sizes of games / apps / folders in the Scroll / Pages grid (only the ones that aren't 1×1), per list
            db.execSQL("CREATE TABLE IF NOT EXISTS flow_size (list TEXT NOT NULL, key TEXT NOT NULL, w INTEGER NOT NULL, " +
                "h INTEGER NOT NULL, PRIMARY KEY (list, key))")
        }

        private fun createSgdbTables(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS sgdb_match (key TEXT PRIMARY KEY, id INTEGER NOT NULL, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS sgdb_miss (key TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE IF NOT EXISTS sgdb_nopic (key TEXT PRIMARY KEY)")
        }

        private fun createStateTables(db: SQLiteDatabase) {
            // Times are milliseconds. The one-row play_session is the game running right now.
            db.execSQL("CREATE TABLE IF NOT EXISTS playtime (key TEXT PRIMARY KEY, total_ms INTEGER NOT NULL, last_ms INTEGER NOT NULL, plays INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS play_session (id INTEGER PRIMARY KEY CHECK (id = 1), key TEXT NOT NULL, started_ms INTEGER NOT NULL, paused_ms INTEGER NOT NULL, paused_since_ms INTEGER NOT NULL, covered INTEGER NOT NULL, pkg TEXT NOT NULL DEFAULT '')")
            db.execSQL("CREATE TABLE IF NOT EXISTS favorites (key TEXT PRIMARY KEY, pos INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS frame (path TEXT PRIMARY KEY, fx REAL NOT NULL, fy REAL NOT NULL, zoom REAL NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS frame_box (path TEXT PRIMARY KEY)")
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        if (helper == null) helper = Helper(ctx.applicationContext)
    }

    private fun db(): SQLiteDatabase = helper!!.writableDatabase

    // ---------------------------------------------------------------- games

    fun gameCount(): Int = db().rawQuery("SELECT COUNT(*) FROM games", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun loadGames(): List<Game> {
        val out = ArrayList<Game>()
        db().rawQuery("SELECT path, system, title FROM games ORDER BY title COLLATE NOCASE", null).use { c ->
            while (c.moveToNext()) out.add(Game(c.getString(0), c.getString(1), c.getString(2)))
        }
        return out
    }

    /** The whole list in one step: it's either all there or (if something goes wrong) as it was before. */
    fun replaceGames(games: List<Game>) {
        val d = db()
        d.beginTransaction()
        try {
            d.delete("games", null, null)
            val st = d.compileStatement("INSERT OR REPLACE INTO games (path, system, title) VALUES (?, ?, ?)")
            try {
                for (g in games) {
                    st.clearBindings()
                    st.bindString(1, g.path)
                    st.bindString(2, g.system)
                    st.bindString(3, g.title)
                    st.executeInsert()
                }
            } finally {
                st.close()
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- remembered pictures

    fun loadChoices(): Map<String, String> {
        val out = HashMap<String, String>()
        db().rawQuery("SELECT key, file FROM art_choice", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
        }
        return out
    }

    fun putChoice(key: String, file: String) = background {
        db().insertWithOnConflict("art_choice", null,
            ContentValues().apply { put("key", key); put("file", file) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeChoice(key: String) = background { db().delete("art_choice", "key = ?", arrayOf(key)) }

    fun clearChoices() = background { db().delete("art_choice", null, null) }

    // ---------------------------------------------------------------- SteamGridDB matches / misses

    /** The SteamGridDB game a ROM was matched to. */
    class Match(val id: Int, val name: String)

    fun loadMatches(): Map<String, Match> {
        val out = HashMap<String, Match>()
        db().rawQuery("SELECT key, id, name FROM sgdb_match", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = Match(c.getInt(1), c.getString(2))
        }
        return out
    }

    fun loadMisses(): Set<String> {
        val out = HashSet<String>()
        db().rawQuery("SELECT key FROM sgdb_miss", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun putMatch(key: String, id: Int, name: String) = background {
        db().insertWithOnConflict("sgdb_match", null,
            ContentValues().apply { put("key", key); put("id", id); put("name", name) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeMatch(key: String) = background { db().delete("sgdb_match", "key = ?", arrayOf(key)) }

    fun addMiss(key: String) = background {
        db().insertWithOnConflict("sgdb_miss", null,
            ContentValues().apply { put("key", key) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun removeMiss(key: String) = background { db().delete("sgdb_miss", "key = ?", arrayOf(key)) }

    fun removeNoPic(key: String) = background { db().delete("sgdb_nopic", "key = ?", arrayOf(key)) }

    fun clearMisses() = background {
        db().delete("sgdb_miss", null, null)
        db().delete("sgdb_nopic", null, null)
    }

    /** "game + picture kind" pairs SteamGridDB has nothing for, so auto-scrape doesn't ask again. */
    fun loadNoPics(): Set<String> {
        val out = HashSet<String>()
        db().rawQuery("SELECT key FROM sgdb_nopic", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun addNoPic(key: String) = background {
        db().insertWithOnConflict("sgdb_nopic", null,
            ContentValues().apply { put("key", key) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** One-time move of the old SharedPreferences data: everything or nothing; rows already in the table win. */
    fun importSgdb(matches: Map<String, Match>, misses: Collection<String>) {
        val d = db()
        d.beginTransaction()
        try {
            for ((k, m) in matches) {
                d.insertWithOnConflict("sgdb_match", null,
                    ContentValues().apply { put("key", k); put("id", m.id); put("name", m.name) }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            for (k in misses) {
                d.insertWithOnConflict("sgdb_miss", null,
                    ContentValues().apply { put("key", k) }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- play time

    /** What is known about one game: time played (ms), when it was last played (ms since 1970) and how many times. */
    class Played(val total: Long, val last: Long, val count: Int)

    /** The game running right now, saved so it still counts if Android closes the launcher while you play. */
    data class Session(
        val key: String, val start: Long, val off: Long, val offSince: Long, val covered: Boolean,
        /** The emulator (or app) the game runs in: with Usage access its real time on screen is used. "" = unknown. */
        val pkg: String = "",
    )

    private fun playedValues(key: String, p: Played) = ContentValues().apply {
        put("key", key); put("total_ms", p.total); put("last_ms", p.last); put("plays", p.count)
    }

    private fun sessionValues(s: Session) = ContentValues().apply {
        put("id", 1); put("key", s.key); put("started_ms", s.start); put("paused_ms", s.off)
        put("paused_since_ms", s.offSince); put("covered", if (s.covered) 1 else 0); put("pkg", s.pkg)
    }

    fun loadPlayTime(): Map<String, Played> {
        val out = HashMap<String, Played>()
        db().rawQuery("SELECT key, total_ms, last_ms, plays FROM playtime", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = Played(c.getLong(1), c.getLong(2), c.getInt(3))
        }
        return out
    }

    fun putPlayTime(key: String, p: Played) = background {
        db().insertWithOnConflict("playtime", null, playedValues(key, p), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadSession(): Session? =
        db().rawQuery("SELECT key, started_ms, paused_ms, paused_since_ms, covered, pkg FROM play_session WHERE id = 1", null).use { c ->
            if (c.moveToFirst()) Session(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getInt(4) != 0, c.getString(5) ?: "") else null
        }

    fun putSession(s: Session) = background {
        db().insertWithOnConflict("play_session", null, sessionValues(s), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearSession() = background { db().delete("play_session", null, null) }

    /** One-time move of the old SharedPreferences play time: everything or nothing; rows already in the tables win. */
    fun importPlayTime(times: Map<String, Played>, session: Session?) {
        val d = db()
        d.beginTransaction()
        try {
            for ((k, p) in times) d.insertWithOnConflict("playtime", null, playedValues(k, p), SQLiteDatabase.CONFLICT_IGNORE)
            if (session != null) d.insertWithOnConflict("play_session", null, sessionValues(session), SQLiteDatabase.CONFLICT_IGNORE)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- favorites

    /** Favorite keys, in the order you arranged them. */
    fun loadFavorites(): List<String> {
        val out = ArrayList<String>()
        db().rawQuery("SELECT key FROM favorites ORDER BY pos", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    /** The whole list, in its order (it's short): all of it or (if something goes wrong) as it was before. */
    fun saveFavorites(keys: List<String>) = background { writeFavorites(db(), keys) }

    private fun writeFavorites(d: SQLiteDatabase, keys: List<String>) {
        d.beginTransaction()
        try {
            d.delete("favorites", null, null)
            val st = d.compileStatement("INSERT OR IGNORE INTO favorites (key, pos) VALUES (?, ?)")
            try {
                keys.forEachIndexed { i, k ->
                    st.clearBindings()
                    st.bindString(1, k)
                    st.bindLong(2, i.toLong())
                    st.executeInsert()
                }
            } finally {
                st.close()
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /** One-time move of the old SharedPreferences favorites. A list already in the table is newer, so it wins. */
    fun importFavorites(keys: List<String>) {
        val d = db()
        val has = d.rawQuery("SELECT COUNT(*) FROM favorites", null).use { it.moveToFirst() && it.getInt(0) > 0 }
        if (!has) writeFavorites(d, keys)
    }

    // ---------------------------------------------------------------- picture framing (per game)

    fun loadFrames(): Map<String, Framing.Frame> {
        val out = HashMap<String, Framing.Frame>()
        db().rawQuery("SELECT path, fx, fy, zoom FROM frame", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = Framing.Frame(c.getFloat(1), c.getFloat(2), c.getFloat(3))
        }
        return out
    }

    private fun frameValues(path: String, f: Framing.Frame) = ContentValues().apply {
        put("path", path); put("fx", f.fx); put("fy", f.fy); put("zoom", f.zoom)
    }

    fun putFrame(path: String, f: Framing.Frame) = background {
        db().insertWithOnConflict("frame", null, frameValues(path, f), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeFrame(path: String) = background { db().delete("frame", "path = ?", arrayOf(path)) }

    /** Games that show their box art (not the background picture) in the top screen's frame. */
    fun loadBoxFirst(): Set<String> {
        val out = HashSet<String>()
        db().rawQuery("SELECT path FROM frame_box", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun setBoxFirst(path: String, on: Boolean) = background {
        if (on) db().insertWithOnConflict("frame_box", null,
            ContentValues().apply { put("path", path) }, SQLiteDatabase.CONFLICT_IGNORE)
        else db().delete("frame_box", "path = ?", arrayOf(path))
    }

    /** One-time move of the old SharedPreferences framing: everything or nothing; rows already in the tables win. */
    fun importFraming(frames: Map<String, Framing.Frame>, boxFirst: Collection<String>) {
        val d = db()
        d.beginTransaction()
        try {
            for ((p, f) in frames) d.insertWithOnConflict("frame", null, frameValues(p, f), SQLiteDatabase.CONFLICT_IGNORE)
            for (p in boxFirst) {
                d.insertWithOnConflict("frame_box", null,
                    ContentValues().apply { put("path", p) }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- your lists (order, hidden, groups, recent, dock …)

    fun loadList(name: String): List<String> {
        val out = ArrayList<String>()
        db().rawQuery("SELECT value FROM list_item WHERE name = ? ORDER BY pos", arrayOf(name)).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    /** Every list at once (one look in the database at start instead of one per list): name → values, in order. */
    fun loadAllLists(): Map<String, List<String>> {
        val out = HashMap<String, ArrayList<String>>()
        db().rawQuery("SELECT name, value FROM list_item ORDER BY name, pos", null).use { c ->
            while (c.moveToNext()) out.getOrPut(c.getString(0)) { ArrayList() }.add(c.getString(1))
        }
        return out
    }

    /** True once the list has been saved at least once (even if it is empty now). */
    fun hasList(name: String): Boolean = hasList(db(), name)

    private fun hasList(d: SQLiteDatabase, name: String): Boolean =
        d.rawQuery("SELECT 1 FROM list_name WHERE name = ?", arrayOf(name)).use { it.moveToFirst() }

    /** The whole list, in its order: all of it or (if something goes wrong) as it was before. */
    fun saveList(name: String, values: List<String>) = background { writeList(db(), name, values) }

    private fun writeList(d: SQLiteDatabase, name: String, values: List<String>) {
        d.beginTransaction()
        try {
            d.delete("list_item", "name = ?", arrayOf(name))
            val st = d.compileStatement("INSERT INTO list_item (name, pos, value) VALUES (?, ?, ?)")
            try {
                values.forEachIndexed { i, v ->
                    st.clearBindings()
                    st.bindString(1, name)
                    st.bindLong(2, i.toLong())
                    st.bindString(3, v)
                    st.executeInsert()
                }
            } finally {
                st.close()
            }
            d.insertWithOnConflict("list_name", null, ContentValues().apply { put("name", name) }, SQLiteDatabase.CONFLICT_IGNORE)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /** One-time move of the old SharedPreferences lists: everything or nothing; a list already in the database wins. */
    fun importLists(lists: Map<String, List<String>>) {
        val d = db()
        d.beginTransaction()
        try {
            for ((name, items) in lists) if (!hasList(d, name)) writeList(d, name, items)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- Free style layouts

    /** One tile of a saved Free style layout ([widget] empty for a game / app / folder; [extra] = a widget's game). */
    class GridRow(val id: String, val page: Int, val col: Int, val row: Int, val w: Int, val h: Int, val widget: String, val extra: String)
    class StoredGrid(val rows: Int, val cols: Int, val pages: Int, val cells: List<GridRow>)

    fun loadGrid(layout: String): StoredGrid? {
        val d = db()
        val head = d.rawQuery("SELECT rows, cols, pages FROM grid_layout WHERE layout = ?", arrayOf(layout)).use { c ->
            if (c.moveToFirst()) intArrayOf(c.getInt(0), c.getInt(1), c.getInt(2)) else null
        } ?: return null
        val cells = ArrayList<GridRow>()
        d.rawQuery("SELECT id, page, col, row, w, h, widget, extra FROM grid_cell WHERE layout = ?", arrayOf(layout)).use { c ->
            while (c.moveToNext()) {
                cells.add(GridRow(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getString(6), c.getString(7)))
            }
        }
        return StoredGrid(head[0], head[1], head[2], cells)
    }

    /** The whole layout in one step: all of it or (if something goes wrong) as it was before. */
    fun saveGrid(layout: String, g: StoredGrid) = background {
        val d = db()
        d.beginTransaction()
        try {
            d.delete("grid_cell", "layout = ?", arrayOf(layout))
            val st = d.compileStatement("INSERT OR REPLACE INTO grid_cell (layout, id, page, col, row, w, h, widget, extra) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
            try {
                for (c in g.cells) {
                    st.clearBindings()
                    st.bindString(1, layout)
                    st.bindString(2, c.id)
                    st.bindLong(3, c.page.toLong())
                    st.bindLong(4, c.col.toLong())
                    st.bindLong(5, c.row.toLong())
                    st.bindLong(6, c.w.toLong())
                    st.bindLong(7, c.h.toLong())
                    st.bindString(8, c.widget)
                    st.bindString(9, c.extra)
                    st.executeInsert()
                }
            } finally {
                st.close()
            }
            d.insertWithOnConflict("grid_layout", null, ContentValues().apply {
                put("layout", layout); put("rows", g.rows); put("cols", g.cols); put("pages", g.pages)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    fun deleteGrid(layout: String) = background {
        val d = db()
        d.beginTransaction()
        try {
            d.delete("grid_cell", "layout = ?", arrayOf(layout))
            d.delete("grid_layout", "layout = ?", arrayOf(layout))
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---------------------------------------------------------------- widgets in the Scroll / Pages grid

    class FlowRow(val id: String, val kind: String, val w: Int, val h: Int, val pos: Int, val extra: String)

    fun loadFlow(list: String): List<FlowRow> {
        val out = ArrayList<FlowRow>()
        db().rawQuery("SELECT id, kind, w, h, pos, extra FROM flow_widget WHERE list = ? ORDER BY ord", arrayOf(list)).use { c ->
            while (c.moveToNext()) out.add(FlowRow(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getString(5)))
        }
        return out
    }

    /** All the widgets of a list in one step (none = the list has no widgets). */
    fun saveFlow(list: String, rows: List<FlowRow>) = background {
        val d = db()
        d.beginTransaction()
        try {
            d.delete("flow_widget", "list = ?", arrayOf(list))
            for ((i, r) in rows.withIndex()) {
                d.insertWithOnConflict("flow_widget", null, ContentValues().apply {
                    put("list", list); put("id", r.id); put("ord", i); put("pos", r.pos)
                    put("kind", r.kind); put("w", r.w); put("h", r.h); put("extra", r.extra)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    fun loadFlowSizes(list: String): Map<String, Pair<Int, Int>> {
        val out = HashMap<String, Pair<Int, Int>>()
        db().rawQuery("SELECT key, w, h FROM flow_size WHERE list = ?", arrayOf(list)).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getInt(1) to c.getInt(2)
        }
        return out
    }

    /** All the sizes of a list in one step (empty = every tile 1×1). */
    fun saveFlowSizes(list: String, sizes: Map<String, Pair<Int, Int>>) = background {
        val d = db()
        d.beginTransaction()
        try {
            d.delete("flow_size", "list = ?", arrayOf(list))
            for ((key, s) in sizes) {
                d.insertWithOnConflict("flow_size", null, ContentValues().apply {
                    put("list", list); put("key", key); put("w", s.first); put("h", s.second)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /** The database couldn't be read at start: nothing is written, so what's in it isn't replaced by nothing. */
    @Volatile var hold = false

    private fun background(block: () -> Unit) {
        if (hold) return
        writer.execute { try { block() } catch (_: Throwable) { } }
    }
}
