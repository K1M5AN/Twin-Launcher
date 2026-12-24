package com.twin.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/** The 4 pictures a game can have (like Cocoon). */
enum class ArtKind(val label: String, val file: String, val saveMaxPx: Int, val showPx: Int) {
    SQUARE("Square tile", "sq", 720, 420),     // bottom-screen grid
    BOX("Box art", "box", 900, 640),           // top screen, left
    HERO("Background", "bg", 1920, 1280),      // top screen, behind everything
    LOGO("Logo", "logo", 900, 700),            // top screen, instead of the title text
}

/**
 * Game art. Where pictures come from:
 *  1. Art you picked / scraped from SteamGridDB, saved inside the app (4 kinds, see [ArtKind])
 *  2. Images you already have next to your ROMs (used as box art / tile if nothing is saved):
 *       ROMs/gba/Game.png   ROMs/gba/media/covers/Game.png   ROMs/gba/images/Game-image.png
 *  3. ES-DE scraped media: ES-DE/downloaded_media/<folder>/covers/Game.png
 */
object Art {
    // Pictures kept in memory: 50 MB until [init] knows the device ([cacheSizeFor]: 100 MB on the Thor).
    // Grid tiles are kept a bit smaller than they used to be; see [TILE_PX].
    private val cache = object : LruCache<String, Bitmap>(50 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /**
     * How much memory pictures may use, from the device's RAM: 100 MB with 8 GB or more (the Thor), 75 MB with 6 GB,
     * else 50 MB. (Pictures live outside the app's own memory limit; Android asks for them back when it's short.)
     */
    internal fun cacheSizeFor(totalRam: Long, lowRam: Boolean): Int {
        val gib = 1024L * 1024 * 1024
        val mb = when {
            lowRam -> 50
            totalRam >= 7 * gib -> 100            // "8 GB" devices report a little less than 8
            totalRam >= 5 * gib -> 75
            else -> 50
        }
        return mb * 1024 * 1024
    }
    /** What [cacheSizeFor] says for this device. */
    private var full = 50 * 1024 * 1024
    /** While a game or app is up there: room next to what the screens show (lists that ask for theirs each time they're drawn). */
    private const val GAME_ROOM = 26 * 1024 * 1024

    /** How much pictures may use now: all of it in Twin; while a game or app is up there ([GameMode]) what's shown ([shown] bytes) and a little room. */
    private fun fit(shown: Int) {
        val size = if (GameMode.on) min(full, shown + GAME_ROOM) else full
        if (cache.maxSize() != size) cache.resize(size)
    }
    /** Grid tiles are never decoded bigger than this (a tile is shown at about 300 px): about a third less memory. */
    private const val TILE_PX = 340
    private val missing = HashSet<String>()
    /** Four workers (they end by themselves when there's nothing to do). Pictures go through [queue] first. */
    private const val WORKERS = 4
    private val pool = ThreadPoolExecutor(WORKERS, WORKERS, 30, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    private val main = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- which picture loads first
    // Pictures wait in [queue] (screen's thread) and go to a worker one at a time, the most urgent first: the
    // screens' own (top screen, the selected tile, lists: rank 0), then the grid's tiles nearest the selected one,
    // then the next games' top-screen pictures ([prefetch]), then the tiles off the screen's edges. The same rank:
    // the one asked for last first. A picture nobody asked for again for a while (scrolled past) is dropped.

    /** How urgent the pictures asked for now are (0 = most). The grid sets it while it draws its tiles. */
    var rank = 0
    /** The next games' top-screen pictures, loaded while you rest on a game: after the tiles you can see. */
    const val PREFETCH_RANK = 25
    /** Not asked for again in this long: dropped (whoever still needs it asks again when it redraws). */
    private const val STALE_MS = 2500L
    private class Req(val key: String, val px: Int, val small: Boolean, val find: () -> File?, var rank: Int, var asked: Long, var byView: Boolean, val gen: Int)
    private val queue = HashMap<String, Req>()
    private val running = HashMap<String, Req>()
    private var prefetching = false
    /** Reads one picture file at [px] ([small]: a grid tile, from its small copy). Swapped in tests. */
    internal var reader: (File, Int, Boolean) -> Bitmap? = { f, px, small -> read(f, px, small) }

    /** What the top screen asks for (see [asking]), so the same can be loaded for the next games. */
    enum class Ask { TILE, BOX, SQUARE, WIDE, SAVED_SQUARE, SAVED_BOX, SAVED_HERO, SAVED_LOGO }
    /** While the top screen is recorded: which of the loaders it used. */
    var asking: MutableSet<Ask>? = null

    /**
     * Loads [games]' pictures of the kinds in [asks] in the background (the top screen's, for the games next to the
     * selected one), after the tiles on the screen. Nothing redraws for them; they're just there when you get there.
     */
    fun prefetch(games: List<Game>, asks: Set<Ask>) {
        if (GameMode.on || SystemClock.uptimeMillis() < quietUntil) return      // a game is up there, or just started: not now
        val r = rank
        prefetching = true
        rank = PREFETCH_RANK
        try {
            for (g in games) for (a in asks) when (a) {
                Ask.TILE -> tile(g)
                Ask.BOX -> box(g)
                Ask.SQUARE -> square(g)
                Ask.WIDE -> wide(g)
                Ask.SAVED_SQUARE -> saved(g, ArtKind.SQUARE)
                Ask.SAVED_BOX -> saved(g, ArtKind.BOX)
                Ask.SAVED_HERO -> saved(g, ArtKind.HERO)
                Ask.SAVED_LOGO -> saved(g, ArtKind.LOGO)
            }
        } finally {
            prefetching = false
            rank = r
        }
    }
    val listeners = LinkedHashSet<() -> Unit>()

    /**
     * Set when a picture was asked for but is still loading. A screen clears it before drawing and
     * checks it after: only then does it need to redraw when pictures arrive (so the top screen
     * isn't redrawn for every tile loading on the bottom screen).
     */
    var missed = false
    /** Goes up when pictures are changed or removed (everything that shows them redraws). */
    var epoch = 0
        private set
    /** Goes up when one game's pictures change ([changedPath]): only what shows that game redraws. */
    var gameRev = 0
        private set
    var changedPath: String? = null
        private set

    /** While a kept picture is recorded (a grid tile, the top screen): every picture it asks for (its key) is noted here. */
    var noting: ArrayList<String>? = null
    /** Noted app icons (their own cache, see [AppIcons]) start with this. */
    const val ICON = "icon|"
    /**
     * Screens that keep pictures drawn (the grid's tiles, the top screen): each adds the keys of the pictures it still
     * shows. Those count as used: a new picture never pushes one of them out first (see [touchKept]).
     */
    val keepers = LinkedHashSet<(ArrayList<String>) -> Unit>()
    /** Screens that keep pictures drawn let go of them (memory is short while Twin is hidden): they draw them again. */
    val dropKept = LinkedHashSet<() -> Unit>()
    /** The same, but only screens that aren't on screen right now (see [dropHidden]); each says if it is. */
    val dropIfHidden = LinkedHashSet<() -> Boolean>()

    /** The keys of every picture the kept screens still show (app icons too, see [ICON]). */
    internal fun shownKeys(): HashSet<String> {
        val out = ArrayList<String>()
        for (k in keepers) k(out)
        return HashSet(out)
    }

    /**
     * Marks every picture a kept screen still shows as used, and makes the memory for pictures fit (see [fit]; screen's
     * thread, before a new one of [more] bytes goes in).
     */
    internal fun touchKept(more: Int = 0) {
        var shown = more
        for (key in shownKeys()) {
            if (key.startsWith(ICON)) AppIcons.touch(key.substring(ICON.length))
            else shown += cache.get(key)?.byteCount ?: 0
        }
        fit(shown)
    }

    /** Hidden screens let go of the pictures they keep drawn. True: one of them is on a screen. */
    internal fun dropHidden(): Boolean {
        var shown = false
        for (d in dropIfHidden.toList()) if (d()) shown = true
        return shown
    }

    /** Only these pictures stay in memory (their keys); the rest loads again when it's shown. */
    internal fun keepOnly(keys: Set<String>) {
        for (k in cache.snapshot().keys) if (k !in keys) cache.remove(k)
        queue.values.removeAll { !it.byView }
        touchKept()
    }

    /** The game a noted key ([noting]) is about (null: an app icon). */
    fun pathOf(key: String): String? = if (key.startsWith(ICON)) null else key.substring(key.indexOf(':') + 1)
    private var dir: File? = null
    private var defaultDir: File? = null
    private var prefs: android.content.SharedPreferences? = null

    private val SUBDIRS = listOf(
        "", "media/covers", "media/box2dfront", "media/images", "media/miximages",
        "images", "covers", "boxart", "box2dfront", "media",
    )
    private val EXTS = listOf("png", "jpg", "jpeg", "webp")

    fun init(ctx: Context) {
        if (dir != null) return
        val app = ctx.applicationContext
        prefs = app.getSharedPreferences("twin", Context.MODE_PRIVATE)
        defaultDir = File(app.filesDir, "art").apply { mkdirs() }
        Db.init(app)
        File(app.filesDir, "art_choice.json").delete()    // from an earlier build: choices are in the database now
        loadChoices()
        try {
            val am = app.getSystemService(android.app.ActivityManager::class.java)
            if (am != null) {
                val mi = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                full = cacheSizeFor(mi.totalMem, am.isLowRamDevice)
                fit(0)
            }
        } catch (_: Throwable) { }
        thumbDir = File(app.cacheDir, "tiles")
        pool.execute { GameMode.gentle(always = true) { tidyThumbs() } }
        val chosen = prefs?.getString("artDir", null)?.let { File(it) }
        dir = if (chosen != null && (chosen.isDirectory || chosen.mkdirs())) chosen else defaultDir
        startedAt = SystemClock.elapsedRealtime()
    }

    private var startedAt = 0L
    /** The folder you chose for your pictures isn't there (yet): an SD card can come up after Twin does. */
    private val folderAway: Boolean get() = prefs?.getString("artDir", null)?.let { File(it) != dir } ?: false
    /** False just after a start while [folderAway]: then nothing downloads all your pictures again to somewhere else. */
    val folderReady: Boolean get() = !folderAway || SystemClock.elapsedRealtime() - startedAt > 60_000L

    /** An SD card is there (again): your pictures folder on it is used from now on, and pictures that weren't found are looked for. */
    fun cardBack() {
        if (folderAway) {
            val want = File(prefs?.getString("artDir", null) ?: return)
            if (want.isDirectory) { forgetMarks(); dir = want }
        }
        clear()
        notifyChanged()
    }

    // ---------------------------------------------------------------- where pictures are saved

    /** The folder pictures are saved in (shown in Settings). */
    val folderPath: String get() = dir?.path ?: ""
    val isDefaultFolder: Boolean get() = dir == defaultDir

    /**
     * Only Twin's own picture files: "Title [1a2b3c4d] box.webp" (or .png / .jpg / .gif when kept as downloaded,
     * see [compress]), and older "<hash>_box.webp" / "<hash>.webp".
     */
    private val OWN = Regex("""(.* \[[0-9a-f]{8}] (sq|box|bg|logo)\.(webp|png|jpg|gif))|([0-9a-f]{20}(_(sq|box|bg|logo))?\.webp)""")
    /** The formats a saved picture can have (compressed ones are always .webp). */
    private val SAVED_EXTS = listOf("webp", "png", "jpg", "gif")

    /**
     * Settings → Box art → Compress pictures. On (default): every picture you save (from SteamGridDB or your
     * own files) is stored as a smaller WebP at the size it's shown at – it looks the same, the file is much
     * smaller. Off: the file is kept exactly as downloaded (same format, size and pixels).
     */
    var compress: Boolean
        get() = prefs?.getBoolean("compressArt", true) ?: true
        set(v) { prefs?.edit()?.putBoolean("compressArt", v)?.apply() }
    private fun ownFiles(d: File?): List<File> = d?.listFiles()?.filter { it.isFile && OWN.matches(it.name) } ?: emptyList()
    val savedCount: Int get() = ownFiles(dir).size

    /**
     * Save pictures in another folder (or null = inside the app) and move the ones you have there.
     * Runs in the background; [done] gets (moved, ok). Never touches other files in either folder.
     */
    fun changeFolder(newDir: File?, done: (Int, Boolean) -> Unit) {
        val from = dir
        val to = newDir ?: defaultDir ?: return
        if (to == from) { done(0, true); return }
        // Twin made the .nomedia in the folder it leaves: that goes too (it would hide your own pictures there from Gallery)
        val oldMark = from?.takeIf { prefs?.getString("artNoMedia", null) == it.path }?.let { File(it, ".nomedia") }
        pool.execute {
            var moved = 0
            var mark: File? = null
            val put = ArrayList<Pair<File, File>>()      // (where each was, and where it is now)
            val ok = try {
                to.mkdirs()
                // Can we write here?
                val test = File(to, ".twin-write-test")
                test.writeText("ok")
                test.delete()
                if (newDir != null) File(to, ".nomedia").let { if (it.createNewFile()) mark = it }     // keep them out of Gallery
                for (f in ownFiles(from)) {
                    val target = File(to, f.name)
                    put += f to target
                    // Other drive (e.g. SD card): a copy; the one here is deleted once all of them are there (see below)
                    if (!f.renameTo(target)) f.inputStream().use { i -> target.outputStream().use { o -> i.copyTo(o) } }
                    moved++
                }
                true
            } catch (_: Exception) {
                // Full, or the card was taken out: everything stays where it was
                for ((f, target) in put) try { if (f.isFile) target.delete() else target.renameTo(f) } catch (_: Exception) { }
                File(to, ".twin-write-test").delete()
                mark?.delete()
                false
            }
            main.post {
                if (ok) {
                    forgetMarks()
                    dir = to
                    forgetAllChoices()
                    prefs?.edit()?.apply {
                        if (newDir == null) remove("artDir") else putString("artDir", to.path)
                        if (mark == null) remove("artNoMedia") else putString("artNoMedia", to.path)
                    }?.apply()
                    clear()
                    notifyChanged()
                    pool.execute { leaveFolder(from, to, put); if (oldMark?.length() == 0L) oldMark.delete() }
                }
                done(moved, ok)
            }
        }
    }

    /** Pictures are in [to] now: the copied ones in [from] go, and one saved there during the move comes along. */
    private fun leaveFolder(from: File?, to: File, put: List<Pair<File, File>>) {
        val copied = put.mapTo(HashSet()) { it.first.name }
        var late = false
        for (f in ownFiles(from)) try {
            val target = File(to, f.name)
            if (f.name !in copied && !target.exists()) {
                if (!f.renameTo(target)) { f.copyTo(target); f.delete() }
                late = true
            } else if (target.length() == f.length()) f.delete()
        } catch (_: Exception) { }
        if (late) main.post { forgetMarks(); clear(); notifyChanged() }
    }

    // ---------------------------------------------------------------- file names

    private fun hash(g: Game) = hashOf(g.path)
    private fun hashOf(path: String) = MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
        .take(10).joinToString("") { "%02x".format(it) }

    /** "Golden Sun" → safe for any file system (SD cards too). */
    private fun safeName(title: String) = title.replace(Regex("""[\\/:*?"<>|\[\]]"""), "").trim().take(60).ifEmpty { "Game" }

    /**
     * Where the picture of this kind is stored: "Golden Sun [1a2b3c4d] box.webp" (easy to find in the folder).
     * Always the name from the file (or app), not one you gave the game in Twin: renaming keeps its pictures.
     */
    private fun file(g: Game, kind: ArtKind, ext: String = "webp"): File? =
        dir?.let { File(it, "${safeName(g.fileTitle)} [${hash(g).take(8)}] ${kind.file}.$ext") }

    /** The saved picture of this kind, whatever its format, or null. */
    private fun stored(g: Game, kind: ArtKind): File? = SAVED_EXTS.firstNotNullOfOrNull { e -> file(g, kind, e)?.takeIf { it.isFile } }

    /** Older versions used other names: rename them once (and sort the very old single picture by shape). */
    @Synchronized private fun migrate(g: Game) {
        val d = dir ?: return
        val h = hash(g)
        renamed(d, g, h.take(8))
        for (k in ArtKind.entries) {
            val old = File(d, "${h}_${k.file}.webp")
            if (old.isFile) file(g, k)?.let { if (it.exists()) old.delete() else old.renameTo(it) }
        }
        val oldest = File(d, "$h.webp")
        if (!oldest.isFile) return
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(oldest.path, o)
        val kind = if (o.outHeight > 0 && o.outWidth.toFloat() / o.outHeight >= 0.8f) ArtKind.SQUARE else ArtKind.BOX
        val target = file(g, kind) ?: return
        if (target.exists()) oldest.delete() else oldest.renameTo(target)
    }

    /**
     * A game whose name changed (an Android / Windows game its app renamed …) still has its pictures: their names
     * carry its mark "[1a2b3c4d]" with the old name. They get the new name (once), so it keeps them, and replacing
     * or removing one deletes it as usual. (Only Twin's own files; looked up in a list of them, made once.)
     */
    private fun renamed(d: File, g: Game, h8: String) {
        // A ROM's name comes from its file: a new name is a new file, a new game. Only app games are renamed by their app.
        if (!g.isApp) return
        val index = marks ?: buildMarks(d).also { marks = it }
        for (k in ArtKind.entries) {
            val names = index[h8 + "|" + k.file] ?: continue
            // Already under its name (the usual case): nothing to do, nothing looked at on disk
            if (names.any { n -> n == file(g, k, n.substringAfterLast('.'))?.name }) continue
            // The mark is short: another game can have the same one. Its pictures (under its own name) stay its own.
            val others = gamesWithMark(h8).filter { it.path != g.path }
            val theirs = others.flatMapTo(HashSet()) { o -> SAVED_EXTS.mapNotNull { file(o, k, it)?.name } }
            val files = names.filter { it !in theirs }.map { File(d, it) }.filter { it.isFile }.sortedByDescending { it.lastModified() }
            val newest = files.firstOrNull() ?: continue
            val target = file(g, k, newest.extension) ?: continue
            if (target.exists() || !newest.renameTo(target)) continue
            // Older copies under other old names: the renamed one replaces them (like saving a new picture does)
            files.drop(1).forEach { it.delete() }
            names.clear()
            names.add(target.name)
        }
    }

    /** Every game by its mark (made again when the game list changes; only needed when a picture is renamed). */
    private var markGames: Pair<List<Game>, Map<String, List<Game>>>? = null

    private fun gamesWithMark(h8: String): List<Game> {
        val all = LauncherState.games
        val m = markGames?.takeIf { it.first === all }?.second
            ?: all.groupBy { hashOf(it.path).take(8) }.also { markGames = all to it }
        return m[h8].orEmpty()
    }

    /** Twin's own pictures by mark and kind ("1a2b3c4d|box" → file names), or null until it's needed. */
    private var marks: HashMap<String, MutableList<String>>? = null

    private fun buildMarks(d: File): HashMap<String, MutableList<String>> {
        val out = HashMap<String, MutableList<String>>()
        for (n in d.list().orEmpty()) noteMark(out, n)
        return out
    }

    private fun noteMark(index: HashMap<String, MutableList<String>>, name: String) {
        val m = MARKED.matchEntire(name) ?: return
        val list = index.getOrPut(m.groupValues[1] + "|" + m.groupValues[2]) { ArrayList(1) }
        if (name !in list) list.add(name)
    }

    /** A picture was just saved under [name]: in the list too (if it's been made). */
    @Synchronized private fun noted(name: String) { marks?.let { noteMark(it, name) } }

    /** The folder or its files changed a lot: the list is made again when needed. */
    @Synchronized private fun forgetMarks() { marks = null }

    /** Is a picture of this kind saved? (checks a file: fine on any thread, it's quick) */
    fun has(g: Game, kind: ArtKind): Boolean {
        migrate(g)
        return stored(g, kind) != null
    }

    // ---------------------------------------------------------------- what the screens ask for

    /** Bottom grid tile: square → box → your own images. */
    fun tile(g: Game) = load("tile", g, TILE_PX, small = true, ask = Ask.TILE) {
        migrate(g)
        stored(g, ArtKind.SQUARE) ?: stored(g, ArtKind.BOX) ?: findLocal(g)
    }

    /** Top screen box: box → your own images → square. */
    fun box(g: Game) = load("box", g, ArtKind.BOX.showPx, ask = Ask.BOX) {
        migrate(g)
        stored(g, ArtKind.BOX) ?: findLocal(g) ?: stored(g, ArtKind.SQUARE)
    }

    /**
     * Top screen, round frames (Galaxy's planet, Underwater's porthole): the square picture at its full
     * saved size (sharp when shown big) → box art → your own images. Never the wide background.
     */
    fun square(g: Game) = load("sqtop", g, ArtKind.SQUARE.saveMaxPx, ask = Ask.SQUARE) {
        migrate(g)
        stored(g, ArtKind.SQUARE) ?: stored(g, ArtKind.BOX) ?: findLocal(g)
    }

    /**
     * A wide (2×1) Free style tile: the game's background picture, at about tile size (the full-size one for the
     * top screen is much bigger). Null if it has none (the tile then shows its square picture).
     */
    fun wide(g: Game) = load("wide", g, 640, small = true, ask = Ask.WIDE) {
        migrate(g)
        stored(g, ArtKind.HERO)
    }

    /**
     * The name a saved picture of [kind] has in memory. (Not "box": that's the top screen's box art ([box]), which can
     * be another picture when the game has none saved.)
     */
    private fun savedSlot(kind: ArtKind) = if (kind == ArtKind.BOX) "boxonly" else kind.file

    /** Only the saved picture of one kind (used for the background, the logo, and the picker's 4 boxes). */
    fun saved(g: Game, kind: ArtKind) = load(savedSlot(kind), g, kind.showPx, ask = when (kind) {
        ArtKind.SQUARE -> Ask.SAVED_SQUARE
        ArtKind.BOX -> Ask.SAVED_BOX
        ArtKind.HERO -> Ask.SAVED_HERO
        ArtKind.LOGO -> Ask.SAVED_LOGO
    }) {
        migrate(g)
        stored(g, kind)
    }

    // ---------------------------------------------------------------- remembered choices
    // Which picture file each game uses on each screen ("tile:<rom path>" → file). Saved on disk, so after a
    // restart (or when the cache is emptied) a tile goes straight to its picture: no searching, no switching
    // between box / square / your own image. Changed or removed pictures drop the choice (see [forget]).

    private val choice = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun loadChoices() {
        pool.execute {
            try { for ((k, v) in Db.loadChoices()) choice.putIfAbsent(k, v) } catch (_: Throwable) { }
        }
    }

    private fun rememberedFile(key: String): File? =
        choice[key]?.let { File(it) }?.takeIf { it.isFile }

    private fun remember(key: String, f: File) {
        if (choice.put(key, f.path) != f.path) Db.putChoice(key, f.path)
    }

    private fun dropChoice(key: String) {
        if (choice.remove(key) != null) Db.removeChoice(key)
    }

    private fun forgetAllChoices() {
        choice.clear()
        Db.clearChoices()
    }

    /** Cached bitmap, or null while it loads in the background (screens redraw when it's ready). */
    private fun load(slot: String, g: Game, px: Int, small: Boolean = false, ask: Ask, find: () -> File?): Bitmap? {
        val key = "$slot:${g.path}"
        if (!prefetching) { noting?.add(key); asking?.add(ask) }
        cache.get(key)?.let { return it }
        if (key in missing) return null
        if (!prefetching) missed = true
        val now = SystemClock.uptimeMillis()
        // Already waiting: asked for again (by a screen) → as urgent as it is now, and not old any more
        queue[key]?.let { q ->
            if (!prefetching) { q.rank = rank; q.asked = now; q.byView = true }
            return null
        }
        running[key]?.let { q -> if (!prefetching) q.byView = true; return null }
        queue[key] = Req(key, px, small, find, rank, now, !prefetching, prefetchGen)
        schedulePump()           // after this drawing: everything it asks for is waiting, the most urgent goes first
        return null
    }

    private var pumpPosted = false
    private val pumpRun = Runnable { pumpPosted = false; pump() }
    private fun schedulePump() {
        if (pumpPosted) return
        pumpPosted = true
        main.post(pumpRun)
    }

    /** Starts the most urgent waiting pictures while a worker is free (screen's thread). */
    private fun pump() {
        while (running.size < WORKERS && queue.isNotEmpty()) {
            val now = SystemClock.uptimeMillis()
            var best: Req? = null
            var dropped = false
            val it = queue.values.iterator()
            while (it.hasNext()) {
                val q = it.next()
                if (now - q.asked > STALE_MS) { it.remove(); if (q.byView) dropped = true; continue }
                if (best == null || q.rank < best.rank || (q.rank == best.rank && q.asked > best.asked)) best = q
            }
            // Whoever still needs a dropped one redraws and asks for it again (with how urgent it is now)
            if (dropped) notifySoon()
            val q = best ?: break
            queue.remove(q.key)
            running[q.key] = q
            pool.execute { GameMode.gentle { work(q) } }
        }
    }

    private val LOGO_KEY = ArtKind.LOGO.file + ":"

    /** On a worker: finds and reads one picture, then hands it to the screen's thread. */
    private fun work(q: Req) {
        var failed = false
        val bmp = try {
            val f0 = rememberedFile(q.key) ?: q.find()
            // (a see-through logo, saved by an older version: like none, the game's name shows)
            val b = f0?.let { reader(it, q.px, q.small) }?.takeIf { !q.key.startsWith(LOGO_KEY) || !nothingToSee(it) }
            if (f0 != null) { if (b != null) remember(q.key, f0) else dropChoice(q.key) }
            b
        } catch (_: Throwable) { failed = true; null }
        main.post {
            running.remove(q.key)
            if (bmp != null) {
                // (the next games' pictures that came after a game started aren't kept: the game gets the memory)
                if (q.byView || q.gen == prefetchGen) { touchKept(bmp.byteCount); cache.put(q.key, bmp); if (q.byView) notifySoon() }
            }
            // "No picture" and "a file that isn't a picture" are remembered (until the art changes or a rescan).
            // Only a read that threw (file busy, low memory) is tried again.
            else if (!failed) missing.add(q.key)
            pump()
        }
    }

    // ---------------------------------------------------------------- saving / removing

    /**
     * Save a picture (a SteamGridDB download or one of your own files; call off the main thread).
     * [compress] on: a WebP no bigger than it's ever shown, at high quality (looks the same, much smaller);
     * a picture that's already smaller than that is kept as it is. Off: the bytes exactly as they came.
     */
    fun save(g: Game, kind: ArtKind, bytes: ByteArray): Boolean {
        val type = imageType(bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false           // not a picture
        if (nothingToSee(bytes, bounds)) return false
        var out = bytes
        var ext = type
        if (compress || type == null) {          // (a format we can't keep as a file: compressed)
            val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            val scale = kind.saveMaxPx.toFloat() / max(full.width, full.height)
            val bmp = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true) else full
            val webp = java.io.ByteArrayOutputStream().use {
                bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, if (kind == ArtKind.LOGO) 95 else 90, it)
                it.toByteArray()
            }
            // Already small (a little JPEG …) and not bigger than it's shown: keep the original
            if (type == null || scale < 1f || webp.size < bytes.size) { out = webp; ext = "webp" }
        }
        val f = file(g, kind, ext) ?: return false
        val tmp = File(f.parentFile, f.name + ".part")
        tmp.writeBytes(out)
        // The new picture replaces the old one of this kind (which may have another format)
        for (e in SAVED_EXTS) if (e != ext) file(g, kind, e)?.delete()
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) { tmp.delete(); return false } }
        noted(f.name)
        main.post { forget(g) }
        return true
    }

    /** A picture that is see-through all over (SteamGridDB has a few such logos): it would only hide the game's name. */
    private fun nothingToSee(bytes: ByteArray, size: BitmapFactory.Options): Boolean {
        var sample = 1
        while (max(size.outWidth, size.outHeight) / (sample * 2) >= 300) sample *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        return nothingToSee(b).also { b.recycle() }
    }

    private fun nothingToSee(b: Bitmap): Boolean {
        if (!b.hasAlpha()) return false
        val row = IntArray(b.width)
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            if (row.any { it ushr 24 > 8 }) return false
        }
        return true
    }

    /** The picture's format from its first bytes: "png", "jpg", "gif", "webp", or null (something else). */
    private fun imageType(b: ByteArray): String? {
        fun at(i: Int, s: String) = b.size >= i + s.length && s.indices.all { b[i + it] == s[it].code.toByte() }
        return when {
            b.size >= 4 && b[0] == 0x89.toByte() && at(1, "PNG") -> "png"
            b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> "jpg"
            at(0, "GIF8") -> "gif"
            at(0, "RIFF") && at(8, "WEBP") -> "webp"
            else -> null
        }
    }

    fun remove(g: Game, kind: ArtKind) {
        for (e in SAVED_EXTS) file(g, kind, e)?.delete()
        forget(g)
    }

    fun removeAll(g: Game) {
        ArtKind.entries.forEach { k -> for (e in SAVED_EXTS) file(g, k, e)?.delete() }
        forget(g)
    }

    /** Deletes only Twin's own picture files — never anything else in your folder. */
    fun removeAllSaved() {
        val d = dir
        // (Off the screen's thread: thousands of files on an SD card take a while)
        pool.execute {
            ownFiles(d).forEach { it.delete() }
            thumbDir?.listFiles()?.forEach { it.delete() }     // their small copies too
            main.post {
                forgetMarks()
                forgetAllChoices()
                clear()
                notifyChanged()
            }
        }
    }

    /** "Title [1a2b3c4d] box.webp": the game's mark is in the brackets. */
    private val MARKED = Regex(""".* \[([0-9a-f]{8})] (sq|box|bg|logo)\.(webp|png|jpg|gif)""")

    /**
     * Twin's own pictures of games that aren't in your games any more. [keepPaths]: every game you have (their
     * paths). Looked for off the screen's thread; [done] gets the files and their size in bytes. Only Twin's own
     * files are ever looked at (never other files in the folder, never your images next to the ROMs).
     */
    fun findGone(keepPaths: Collection<String>, done: (List<File>, Long) -> Unit) {
        val d = dir
        pool.execute {
            val keep = keepPaths.mapTo(HashSet()) { hashOf(it).take(8) }
            val gone = try {
                ownFiles(d).filter { f -> MARKED.matchEntire(f.name)?.groupValues?.get(1)?.let { it !in keep } == true }
            } catch (_: Exception) { emptyList() }
            val bytes = gone.sumOf { it.length() }
            main.post { done(gone, bytes) }
        }
    }

    /** Deletes these picture files (from [findGone]); [done] gets how many went. */
    fun removeFiles(files: List<File>, done: (Int) -> Unit) {
        pool.execute {
            val n = files.count { OWN.matches(it.name) && it.delete() }
            main.post {
                clear()
                notifyChanged()
                done(n)
            }
        }
    }

    /** Drop this game's pictures from memory so they load again. */
    private fun forget(g: Game) {
        gameRev++
        changedPath = g.path
        dropWash(GAME_WASH + g.path)
        for (slot in listOf("tile", "box", "sqtop", "wide") + ArtKind.entries.map { savedSlot(it) }) {
            val key = "$slot:${g.path}"
            cache.remove(key)
            missing.remove(key)
            dropChoice(key)
        }
        notifyChanged()
    }

    /**
     * Twin is hidden (half of the pictures go), or stopped in the background and Android wants memory (all of them).
     * While a game or app is up there, or Android is short of memory: see [GameMode.trim].
     */
    fun trim(level: Int) {
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) { cache.evictAll(); AppIcons.trim() }
        else cache.trimToSize(cache.maxSize() / 2)
        // The screens' kept pictures still hold theirs: let go of them too (Twin is hidden; drawn again when it shows)
        dropKept.toList().forEach { it() }
    }

    /**
     * A game was just started: 3/4 of the pictures in memory go back at once, the quarter used last stays (what the
     * screens show); the rest follows, see [GameMode]. The next games' pictures that were loading are dropped (and
     * none load for a few seconds).
     */
    fun gameStarted() {
        stopPrefetch()
        quietUntil = SystemClock.uptimeMillis() + 5000
        touchKept()
        cache.trimToSize(cache.maxSize() / 4)
    }
    private var prefetchGen = 0
    private var quietUntil = 0L

    /** The next games' pictures that are still loading aren't kept (none load while [GameMode] is on). */
    internal fun stopPrefetch() {
        prefetchGen++
        queue.values.removeAll { !it.byView }
    }

    /** The bottom screen got covered (see [LauncherState.onBottomHidden]). */
    fun screenCovered() = GameMode.changed()

    /** The game list changed (a rescan): games that had no picture may have one now. The pictures in memory stay. */
    fun forgetMissing() { missing.clear(); backs.evictAll() }

    /** Rescan games: look again for every picture (e.g. images you copied next to your ROMs). */
    fun refreshChoices() {
        forgetAllChoices()
        clear()
    }

    fun clear() {
        epoch++
        cache.evictAll()
        backs.evictAll()
        missing.clear()
    }

    private fun notifyChanged() = listeners.toList().forEach { it() }

    // Many pictures loading at once (scrolling through new games): tell the screens once for the
    // whole batch instead of once per picture.
    private var notifyPosted = false
    private val notifyRun = Runnable { notifyPosted = false; notifyChanged() }
    /** An app icon is ready (see [AppIcons]): the screens that drew without it draw again, with the pictures. */
    fun iconArrived() = notifySoon()
    private fun notifySoon() {
        if (notifyPosted) return
        notifyPosted = true
        main.postDelayed(notifyRun, 40)
    }

    private val washes = java.util.WeakHashMap<Bitmap, Bitmap>()

    /** A very soft, blurry copy of a picture (shrink it a lot, then let the GPU smooth it back up). */
    fun wash(src: Bitmap): Bitmap = washes.getOrPut(src) {
        val tiny = Bitmap.createScaledBitmap(src, 24, max(6, 24 * src.height / max(1, src.width)), true)
        Bitmap.createScaledBitmap(tiny, 192, max(48, 192 * tiny.height / tiny.width), true)
    }

    // The bottom screen's blurred backgrounds of the last few games (tiny): shown again, or drawn again while a game
    // plays, they don't need the big picture they were made from.
    private val backs = LruCache<String, Bitmap>(8)
    private const val GAME_WASH = "game|"

    /** The soft, blurry copy of [item]'s background (a game without one: of its box art), or null while it loads / none. */
    fun backWash(item: Item?): Bitmap? {
        if (item == null) return null
        val g = (item as? GameItem)?.game
        val key = if (g != null) GAME_WASH + g.path else item.key
        backs.get(key)?.let { return it }
        val hero = if (g != null) saved(g, ArtKind.HERO) else Backgrounds.get(item.key)
        val w = wash(hero ?: g?.let { box(it) } ?: return null)
        // (its background may still be loading: the box art's is only for the moment then)
        if (hero != null || (g != null && "${ArtKind.HERO.file}:${g.path}" in missing)) backs.put(key, w)
        return w
    }

    /** This item's background changed (see [backWash]). */
    internal fun dropWash(key: String) { backs.remove(key) }

    // ---------------------------------------------------------------- your own images

    /** True if you have your own image next to the ROM (call off the main thread). */
    fun hasLocal(g: Game) = findLocal(g) != null

    private fun findLocal(g: Game): File? {
        val rom = File(g.path)
        val dir = rom.parentFile ?: return null
        val base = rom.nameWithoutExtension
        val names = listOf(base, "$base-image", "$base-thumb")
        for (sub in SUBDIRS) {
            val d = if (sub.isEmpty()) dir else File(dir, sub)
            if (sub.isNotEmpty() && !d.isDirectory) continue
            for (n in names) for (e in EXTS) File(d, "$n.$e").let { if (it.isFile) return it }
        }
        // ES-DE scraped media: <storage>/ES-DE/downloaded_media/<system folder>/covers/<name>.png
        val storage = Library.volumeDirs.firstOrNull { rom.path.startsWith(it.path + "/") } ?: return null
        for (kind in listOf("covers", "miximages", "screenshots")) {
            for (e in EXTS) File(storage, "ES-DE/downloaded_media/${dir.name}/$kind/$base.$e").let { if (it.isFile) return it }
        }
        return null
    }

    // ---------------------------------------------------------------- reading a picture

    /**
     * Grid tiles (and Free style's wide tiles) are read from a small copy of their picture, kept in Twin's cache
     * folder: made the first time (from the full picture), then only that is read (much less to read and decode).
     * A copy is named after its picture's path, size and time, so a changed picture gets a new one; old ones go
     * when there are too many ([tidyThumbs]), or when Android empties the cache folder (they're made again).
     */
    private fun read(f: File, px: Int, small: Boolean): Bitmap? {
        val t = if (small && f.length() > THUMB_MIN_BYTES) thumbFor(f, px) else null
        if (t != null && t.isFile) BitmapFactory.decodeFile(t.path)?.let { return it }
        val b = if (px <= ArtKind.SQUARE.showPx) decodeSized(f, px) else decode(f, px)
        if (b != null && t != null) writeThumb(b, t)
        return b
    }

    private var thumbDir: File? = null
    /** Pictures smaller than this are quick to read as they are: no copy. */
    private const val THUMB_MIN_BYTES = 40 * 1024L
    /** The small copies kept: at most this many bytes / files (the oldest go first). */
    private const val THUMBS_MAX_BYTES = 64L * 1024 * 1024
    private const val THUMBS_MAX_FILES = 4000

    /** Where [f]'s small copy for [px] is (or goes). */
    internal fun thumbFor(f: File, px: Int): File? {
        val d = thumbDir ?: return null
        val id = "${f.path}|${f.length()}|${f.lastModified()}|$px"
        val h = MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(d, h.take(32) + ".webp")
    }

    private fun writeThumb(b: Bitmap, t: File) {
        try {
            t.parentFile?.mkdirs()
            val tmp = File(t.path + ".tmp" + Thread.currentThread().id)
            val ok = tmp.outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 95, it) }
            if (!ok || !tmp.renameTo(t)) tmp.delete()
        } catch (_: Throwable) { }
    }

    /** Too many small copies: the oldest go (down to three quarters). Half-written ones go once they're old. */
    internal fun tidyThumbs() {
        try {
            val files = thumbDir?.listFiles() ?: return
            val old = System.currentTimeMillis() - 60_000L
            val keep = ArrayList<File>()
            for (f in files) {
                if (f.name.endsWith(".webp")) keep.add(f) else if (f.lastModified() < old) f.delete()
            }
            var bytes = keep.sumOf { it.length() }
            if (bytes <= THUMBS_MAX_BYTES && keep.size <= THUMBS_MAX_FILES) return
            keep.sortBy { it.lastModified() }
            var n = keep.size
            for (f in keep) {
                if (bytes <= THUMBS_MAX_BYTES * 3 / 4 && n <= THUMBS_MAX_FILES * 3 / 4) break
                val len = f.length()
                if (f.delete()) { bytes -= len; n-- }
            }
        } catch (_: Throwable) { }
    }

    /**
     * A grid tile read straight at its size (one step, no bigger copy first). The same size as [decode] gives:
     * shrunk by halves while still at least [target], then to [target] if it's still a lot bigger. In normal
     * memory (not graphics memory: Settings' little previews draw them), 8 bits per colour, like before; a
     * damaged file shows what could be read, a file that isn't a picture gives null (as before).
     */
    private fun decodeSized(f: File, target: Int): Bitmap? {
        // A photo turned by its camera tag: read as before (this way of reading would turn it; the top screen's
        // pictures aren't), so it looks the same everywhere
        if (exifTurned(f)) return decode(f, target)
        val bmp = try {
            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)) { dec, info, _ ->
                dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                dec.setOnPartialImageListener { true }
                val w = info.size.width
                val h = info.size.height
                var sample = 1
                while (max(w, h) / (sample * 2) >= target) sample *= 2
                val sw = (w + sample - 1) / sample
                val sh = (h + sample - 1) / sample
                val big = max(sw, sh)
                if (big <= target * 1.25f) {
                    if (sample > 1) dec.setTargetSampleSize(sample)
                } else {
                    val s = target.toFloat() / big
                    dec.setTargetSize(max(1, (sw * s).toInt()), max(1, (sh * s).toInt()))
                }
            }
        } catch (e: Exception) {
            return null              // not a picture (or not readable): as before
        }
        // 16-bit pictures come as 16 bits per colour: back to 8, like before (half the memory)
        if (bmp.config != Bitmap.Config.ARGB_8888 && bmp.config != Bitmap.Config.RGB_565) {
            val c = bmp.copy(Bitmap.Config.ARGB_8888, false)
            if (c != null) { bmp.recycle(); return c }
        }
        return bmp
    }

    /** A JPEG whose camera tag says to show it turned or flipped. */
    private fun exifTurned(f: File): Boolean = try {
        val head = ByteArray(3)
        val n = f.inputStream().use { it.read(head) }
        n == 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() &&
            android.media.ExifInterface(f.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL) !in listOf(android.media.ExifInterface.ORIENTATION_NORMAL,
                android.media.ExifInterface.ORIENTATION_UNDEFINED)
    } catch (_: Throwable) { false }

    private fun decode(f: File, target: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= target) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        // A grid tile much bigger than it's ever shown (e.g. 720 px for a ~300 px tile): shrink it, so more
        // tiles fit in memory (less loading again while you scroll) and the graphics chip gets less to copy.
        // (Top-screen pictures keep their full size, they're shown big.)
        val big = max(bmp.width, bmp.height)
        if (target > ArtKind.SQUARE.showPx || big <= target * 1.25f) return bmp
        val s = target.toFloat() / big
        val small = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * s).toInt()), max(1, (bmp.height * s).toInt()), true)
        if (small !== bmp) bmp.recycle()
        return small
    }
}
