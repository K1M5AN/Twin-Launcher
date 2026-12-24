package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Now playing: while a game you started runs on the top screen, the bottom screen is black (the default,
 * nothing on it), or shows what you put there: the game's icon, logo and tall grid, its background, the
 * play timer, clock, date, battery, your achievements (RetroAchievements: signed in, games that have them), your own
 * text. Touch it: your games, with a "Playing" button to come back; leave them for a while and it comes back by
 * itself. A tap on the Achievements: all of them (the only thing on it a tap does something with). With something
 * on it, it dims after a while, and while dim it moves a little now and then so the screen can't burn in.
 *
 * A default layout for every game (each fills it with its own pictures): Settings → Home & system → While you play.
 * A game can have its own: Y on it → Now playing screen, or hold the screen while it plays; its Default button
 * puts it back on the default. It's laid out on a 1240 × 1080 screen (the Thor's bottom one), wider or taller on a
 * bottom screen of another shape (see [fit]).
 *
 * The background can be black, the game's own background, or a picture of yours from your files ([NpPictures]):
 * chosen in the default it is every game's, chosen in a game's own it is only that game's.
 */
object NowPlaying {
    /** The Thor's bottom screen: what everything on it is sized for. */
    private const val THOR_W = 1240f
    private const val THOR_H = 1080f
    /** The screen it's laid out on, in px of its own: the Thor's, or that one made wider or taller (see [fit]). */
    var W = THOR_W; private set
    var H = THOR_H; private set
    private const val SPAN_MOVE_MS = 60_000L
    /** A game covers the top screen within this time after it's started, or it didn't open. */
    private const val COVER_MS = 30_000L

    /**
     * One thing on the screen: its kind, middle at [x] / [y] (% of the screen), its size ([scale]: 1 = normal), its
     * text (Text), and how far it's turned ([rot], degrees clockwise, around its middle).
     */
    class Thing(val id: String, val kind: String, var x: Float, var y: Float, var scale: Float = 1f, var text: String = "", var rot: Float = 0f)

    /** ("ach": your RetroAchievements for the game, see [achShown]; older versions leave it out when they read a layout.) */
    val KINDS = listOf("icon", "logo", "tall", "name", "timer", "clock", "date", "battery", "ach", "text", "pic")
    /** How many pictures of yours can sit on the screen (each is a file from your files, see [NpPictures]). */
    const val MAX_PICS = 3
    fun label(kind: String) = when (kind) {
        "icon" -> "Icon"; "logo" -> "Logo"; "tall" -> "Tall grid"; "name" -> "Game name"; "timer" -> "Play timer"
        "clock" -> "Clock"; "date" -> "Date"; "battery" -> "Battery"; "ach" -> "Achievements"; "pic" -> "My picture"; else -> "Text"
    }
    /** The sizes older versions had (S M L): their saves still read, and theirs read this one's (the nearest). */
    private val SIZE = floatArrayOf(0.7f, 1f, 1.35f)
    /** Things: from this small to this big. */
    const val MIN_SIZE = 0.3f
    const val MAX_SIZE = 3f
    /** The background: from this small to this big (1 = it just fills the screen). */
    const val BG_MIN = 0.1f
    const val BG_MAX = 4f
    /** This much of the background (px, as far as it reaches) always stays on the screen: it can't be lost. */
    private const val BG_KEEP = 80f
    private fun sizeIndex(scale: Float) = SIZE.indices.minByOrNull { abs(SIZE[it] - scale) } ?: 1
    /** A number from a save (not a number: [d]). */
    private fun num(s: String, d: Float) = s.toFloat().let { if (it.isNaN()) d else it }
    /** Where a new one goes: the first of its spots that's free. */
    private val SPOTS = mapOf(
        "icon" to listOf(50f to 40f, 24f to 45f, 76f to 45f), "logo" to listOf(50f to 16f, 50f to 84f, 50f to 50f),
        "tall" to listOf(24f to 50f, 76f to 50f, 50f to 45f), "clock" to listOf(17f to 9f, 83f to 9f, 17f to 91f, 83f to 91f),
        "date" to listOf(17f to 17f, 83f to 17f, 50f to 95f, 17f to 96f), "battery" to listOf(88f to 5f, 12f to 5f, 88f to 95f),
        "text" to listOf(50f to 95f, 50f to 5f, 17f to 96f, 83f to 96f, 17f to 50f, 83f to 50f),
        "name" to listOf(50f to 69f, 50f to 92f), "timer" to listOf(50f to 81f, 50f to 92f),
        "ach" to listOf(50f to 92f, 80f to 50f, 20f to 50f, 50f to 8f),
        "pic" to listOf(50f to 45f, 25f to 45f, 75f to 45f, 50f to 20f))

    // ---------------------------------------------------------------- the screen's shape

    /**
     * Takes the shape of the bottom screen, so it fills that to its edges ([v] covers it): on one wider than the Thor's (4:3 …)
     * it's laid out wider (1440 × 1080), on a narrower one taller, never smaller. Things keep their size, and their place in %
     * of the screen. The Thor's own shape: always exactly its 1240 × 1080. Any other: the whole screen counts, not Twin's
     * window (that can be smaller for a moment). On the top screen (no bottom one) it stays as it is.
     */
    fun fit(v: View) {
        var w = v.width; var h = v.height
        if (w * THOR_H != h * THOR_W) {
            if ((v.display ?: return).displayId == Display.DEFAULT_DISPLAY) return
            val b = v.context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds ?: return
            w = b.width(); h = b.height()
        }
        if (w <= 0 || h <= 0) return
        val wider = w * THOR_H >= h * THOR_W
        W = if (wider) THOR_H * w / h else THOR_W
        H = if (wider) THOR_H else THOR_W * h / w
    }

    // ---------------------------------------------------------------- settings and the layout

    var enabled = true; private set
    /** Seconds without a touch before it dims (and before your games give way to it again). */
    var dimAfter = 30; private set
    /** How dim it gets, in % (10 … 100; 100 = black). */
    var dimPct = 70; private set
    val DIM_AFTER = listOf(5, 10, 30, 60)
    var burnIn = true; private set
    private var prefs: SharedPreferences? = null

    /** What's on the screen: black or the game's background (framed), and the things on it. */
    class Layout {
        /** A background behind everything (false = black): the game's own, or [custom] if there is one. */
        var gameBg = false
        /** The name of a picture of yours (kept by [NpPictures]) shown as the background instead of the game's; "" = the game's own. */
        var custom = ""
        /** How it's framed until you move, zoom or turn it (as older versions did): the picture's point in the middle … */
        var fx = 0.5f
        var fy = 0.5f
        /** … and zoom: 1 = fills the screen, less shows more (0 = all of it, black around), more = closer (up to 3). */
        var zoom = 1f
        /**
         * Free (once you move, zoom or turn it): its middle at [bgX] × [bgY] of the screen (it can go partly off it),
         * [bgZ] × the size that just fills the screen, turned [bgR]° clockwise.
         */
        var free = false
        var bgX = 0.5f
        var bgY = 0.5f
        var bgZ = 1f
        var bgR = 0f
        val things = ArrayList<Thing>()
        var counter = 0
        val empty get() = !gameBg && things.isEmpty()

        private fun bgText() = "${if (gameBg) 1 else 0}|$fx|$fy|$zoom"
        private fun freeText() = if (free) "|$bgX|$bgY|$bgZ|$bgR" else ""
        /** Its own part after the head (older versions skip it, and show the game's background). */
        private fun customText() = if (gameBg && custom.isNotEmpty()) ";bgimg," + java.net.URLEncoder.encode(custom, "UTF-8") else ""
        private fun thingsText(): String {
            val sb = StringBuilder()
            for (t in things) sb.append(';').append(t.id).append(',').append(t.kind).append(',').append(t.x).append(',').append(t.y)
                .append(',').append(sizeIndex(t.scale)).append(',').append(java.net.URLEncoder.encode(t.text, "UTF-8"))
                .append(',').append(t.scale).append(',').append(t.rot)
            return sb.toString()
        }
        /** Without the id counter: the same picture on the screen gives the same text. */
        fun body(): String = bgText() + freeText() + customText() + thingsText()
        /**
         * "v1|bg|fx|fy|zoom|counter[|bgX|bgY|bgZ|bgR];id,kind,x,y,size,text,scale,rot;…" (text URL-encoded). What came
         * after older versions' fields is added at the ends, so they still read it (with their framing and S M L).
         */
        fun encode(): String = "v1|" + bgText() + "|$counter" + freeText() + customText() + thingsText()
        fun copy(): Layout = decode(encode())

        companion object {
            fun decode(s: String?): Layout {
                val l = Layout()
                if (s.isNullOrEmpty()) return l
                try {
                    val parts = s.split(';')
                    val head = parts[0].split('|')
                    if (head.size < 6 || head[0] != "v1") return l
                    l.gameBg = head[1] == "1"
                    l.fx = head[2].toFloat().coerceIn(0f, 1f)
                    l.fy = head[3].toFloat().coerceIn(0f, 1f)
                    l.zoom = head[4].toFloat().coerceIn(0f, 3f)
                    l.counter = head[5].toInt()
                    if (head.size >= 10) {
                        l.free = true
                        // (far off is fine: a big picture can be moved far, its edge still on the screen; only nonsense is stopped)
                        l.bgX = num(head[6], 0.5f).coerceIn(-1000f, 1000f)
                        l.bgY = num(head[7], 0.5f).coerceIn(-1000f, 1000f)
                        l.bgZ = num(head[8], 1f).coerceIn(BG_MIN, BG_MAX)
                        l.bgR = normRot(num(head[9], 0f))
                    }
                    for (p in parts.drop(1)) {
                        val f = p.split(',')
                        if (f.size == 2 && f[0] == "bgimg") {
                            if (l.gameBg) l.custom = java.net.URLDecoder.decode(f[1], "UTF-8")
                            continue
                        }
                        if (f.size < 6 || f[1] !in KINDS) continue
                        val size = f[4].toInt().coerceIn(0, 2)
                        // Older versions: S M L, straight
                        val scale = if (f.size >= 8) num(f[6], 1f).coerceIn(MIN_SIZE, MAX_SIZE) else SIZE[size]
                        val rot = if (f.size >= 8) normRot(num(f[7], 0f)) else 0f
                        l.things += Thing(f[0], f[1], f[2].toFloat().coerceIn(0f, 100f), f[3].toFloat().coerceIn(0f, 100f),
                            scale, java.net.URLDecoder.decode(f[5], "UTF-8"), rot)
                    }
                } catch (_: Exception) {
                    return Layout()
                }
                return l
            }
        }
    }

    /** The default: every game without its own. */
    var default = Layout(); private set
    /** Games with their own (game key → layout). */
    private val own = HashMap<String, Layout>()
    fun layoutFor(g: Game?): Layout = g?.let { own[it.key] } ?: default
    fun hasOwn(g: Game) = own.containsKey(g.key)

    /** The layout being changed (the default when nothing is). The editor's tools work on it. */
    private var L = default
    val things get() = L.things
    var gameBg: Boolean get() = L.gameBg; set(v) { L.gameBg = v }
    /** The picture of yours used as the background of the layout being changed ("" = the game's own). */
    var customBg: String get() = L.custom; set(v) { L.custom = v }
    var fx: Float get() = L.fx; set(v) { L.fx = v }
    var fy: Float get() = L.fy; set(v) { L.fy = v }
    var zoom: Float get() = L.zoom; set(v) { L.zoom = v }
    var bgFree: Boolean get() = L.free; set(v) { L.free = v }
    var bgX: Float get() = L.bgX; set(v) { L.bgX = v }
    var bgY: Float get() = L.bgY; set(v) { L.bgY = v }
    var bgZ: Float get() = L.bgZ; set(v) { L.bgZ = v }
    var bgR: Float get() = L.bgR; set(v) { L.bgR = v }

    fun init(p: SharedPreferences) {
        prefs = p
        enabled = p.getBoolean("np.on", true)
        dimAfter = p.getInt("np.dim", 30).takeIf { it in DIM_AFTER } ?: 30
        dimPct = p.getInt("np.dimpct", 70).takeIf { it in 10..100 } ?: 70
        burnIn = p.getBoolean("np.burn", true)
        load(p.getString("np.layout", null))
        moveOwnToDb(p)
    }

    /** Where every game's own is kept: the database's list "np.own", one line per game (swapped in tests). */
    internal var ownSave: (List<String>) -> Unit = { Db.saveList("np.own", it) }
    internal var ownImport: (List<String>) -> Unit = { Db.importLists(mapOf("np.own" to it)) }

    /**
     * Older versions kept every game's own in the settings file (all of it written again on every change, and read
     * at every start with the rest): moved to the database once. If that fails, they stay there (and are used).
     */
    private fun moveOwnToDb(p: SharedPreferences) {
        val old = p.getString("np.own", null) ?: return
        try {
            ownImport(old.split('\n').filter { it.isNotEmpty() })
            p.edit().remove("np.own").apply()
        } catch (_: Throwable) { }
    }

    /** Every game's own, read at start from the database ([lines]); the settings file's if they couldn't be moved yet. */
    fun ownFromDb(lines: List<String>?) {
        readOwn(prefs?.getString("np.own", null) ?: lines.orEmpty().joinToString("\n"))
    }

    fun setEnabled(on: Boolean) { enabled = on; prefs?.edit()?.putBoolean("np.on", on)?.apply(); LauncherState.refreshUi() }
    fun setDimAfter(s: Int) { if (s !in DIM_AFTER) return; dimAfter = s; prefs?.edit()?.putInt("np.dim", s)?.apply(); LauncherState.refreshUi() }
    /** How dim, in steps of 10 % (10 … 100). */
    fun setDimPct(v: Int) {
        val n = ((v + 5) / 10 * 10).coerceIn(10, 100)
        if (n == dimPct) return
        dimPct = n; prefs?.edit()?.putInt("np.dimpct", n)?.apply(); LauncherState.refreshUi()
    }
    fun setBurnIn(on: Boolean) { burnIn = on; if (!on) { dx = 0f; dy = 0f }; prefs?.edit()?.putBoolean("np.burn", on)?.apply(); LauncherState.refreshUi() }

    private fun saveDefault() { prefs?.edit()?.putString("np.layout", default.encode())?.apply() }
    /** Every game's own: one line each, "game key (URL-encoded) TAB layout". */
    internal fun ownText(): String = ownLines().joinToString("\n")
    private fun ownLines(): List<String> = own.entries.map { (k, l) -> java.net.URLEncoder.encode(k, "UTF-8") + "\t" + l.encode() }
    private fun saveOwn() { ownSave(ownLines()) }

    /** The layout being changed (or the default), as text. */
    internal fun encode(): String = L.encode()

    /** Sets the default from text. */
    internal fun load(s: String?) {
        default = Layout.decode(s)
        if (!editing) L = default
    }

    internal fun readOwn(s: String?) {
        own.clear()
        for (line in s.orEmpty().split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val key = try { java.net.URLDecoder.decode(line.substring(0, tab), "UTF-8") } catch (_: Exception) { continue }
            own[key] = Layout.decode(line.substring(tab + 1))
        }
    }

    /** The layout being changed (or the default) is black, with nothing on it. */
    val empty get() = L.empty

    // ---------------------------------------------------------------- what's playing

    /** The game you started (null: none, or you're back in Twin). */
    var game: Game? = null; private set
    private var startedAt = 0L
    /** Looking at your games (the "Playing" button takes you back). */
    var peek = false; private set
    var dim = false; private set
    /**
     * Your achievements are open over it (its Achievements widget, tapped): it doesn't dim under them. Left alone for
     * [ACH_IDLE_S] (or the dim time, if that's longer) they close, and it dims as usual: nothing stays lit for long.
     */
    var achievements = false; private set
    private const val ACH_IDLE_S = 60
    /** While you play, the Achievements widget asks for your progress again when it's older than this. */
    private const val ACH_FRESH_MS = 3 * 60_000L
    private var lastAction = 0L
    /** The burn-in guard's shift (screen px) while dim. */
    var dx = 0f; private set
    var dy = 0f; private set
    private var movedAt = 0L

    /** The screens redraw every second while it's up (clock, timer). */
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    /** The tick is on (it stops by itself when there's nothing to show or change; see [ensureTicking]). */
    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            if (!wanted && !editing) { ticking = false; return }    // off, nothing running, or the bottom screen isn't ours: stop
            val t = SystemClock.uptimeMillis()
            checkOnTop(t)
            if (active && !editing) {
                val idle = t - lastAction > dimAfter * 1000L
                if (achievements) {
                    if (t - lastAction > max(dimAfter, ACH_IDLE_S) * 1000L) { achievements = false; dim = true; movedAt = t; LauncherState.refreshUi() }
                }
                else if (peek && idle && Dialogs.isOpen) lastAction = t       // (you're typing in one of Twin's small windows)
                else if (peek && idle) { peek = false; dim = true; movedAt = t; LauncherState.refreshUi() }
                else if (!peek && !dim && idle) { dim = true; movedAt = t; LauncherState.refreshUi() }
                if (dim && burnIn && !layoutFor(game).empty && t - movedAt > SPAN_MOVE_MS) {
                    movedAt = t
                    dx = (Math.random().toFloat() * 80f - 40f)
                    dy = (Math.random().toFloat() * 60f - 30f)
                }
            }
            listeners.forEach { it() }
            // Every second while it shows; while the game is away (switched in Recents), only to see if it's back
            main.postDelayed(this, if (active || editing) 1000L else CHECK_MS)
        }
    }
    private fun startTicking() { main.removeCallbacks(tick); ticking = true; main.postDelayed(tick, 1000) }
    /** Starts the tick if it's needed and not on (the screens call this when what they show changes). */
    internal fun ensureTicking() { if (!ticking && (wanted || editing)) startTicking() }

    /** On, a game is running up there, and the bottom screen is ours. */
    private val wanted get() = enabled && game != null && LauncherState.topBusy && !LauncherState.bottomBusy && !Rest.on && NowPlayingView.current != null
    /** That, and the game is still the one up there (see [checkOnTop]). */
    val active get() = wanted && gameOnTop
    /** It covers the bottom screen right now. */
    val showing get() = active && !peek && !editing
    /** Nothing to see on it: it's empty, or dimmed all the way. Then it's only black: nothing has to stay in memory for it. */
    val black get() = showing && !achievements && ((dim && dimPct >= 100) || showsNothing(game))
    /** Your games are showing, with the "Playing" button. */
    val pill get() = active && peek && !editing

    /** A game ([g]) or an app (null) was just started on the top screen from Twin. */
    fun started(g: Game?) {
        val was = active
        main.removeCallbacks(over)
        game = g
        startedAt = SystemClock.elapsedRealtime()
        peek = false; dim = false; achievements = false; dx = 0f; dy = 0f
        lastAction = SystemClock.uptimeMillis()
        gamePkg = if (g != null) LauncherState.lastGamePkg.orEmpty() else ""
        startedWall = System.currentTimeMillis(); checkedTo = 0L; lastCheck = lastAction
        screensUp.clear(); seenUp = false; downChecks = 0; gameOnTop = true
        if (g != null) startTicking()
        if (was || active) LauncherState.refreshUi()     // the top screen was already covered: it changes now
    }

    /**
     * Twin's top screen is back (the game was closed or left): nothing of it shows from now on. The game is forgotten in a
     * moment: some emulators open in steps, and Twin can show for an instant in between.
     */
    fun ended() {
        if (game == null) return
        main.removeCallbacks(over)
        main.postDelayed(over, 300L)
        LauncherState.refreshUi()
    }
    private val over = Runnable {
        if (game == null || LauncherState.topBusy) return@Runnable
        game = null; peek = false; dim = false; achievements = false; gameOnTop = true
        LauncherState.refreshUi()
    }

    // ---------------------------------------------------------------- is the game still up there

    /** How often it looks (and ticks while the game is away). */
    private const val CHECK_MS = 5000L
    /** Each look reads Android's records again from this long before the last one (a record can come in late). */
    private const val OVERLAP_MS = 15_000L
    /**
     * The game's app still has a screen up on the top screen. Switched away from it in Recents, Twin's top screen
     * stays covered, so only Android's usage records tell (with Usage access, see [UsageTime]): its screens that
     * started and didn't stop. Seen up once, then away for two looks in a row: your games show instead. When it's
     * back, so is this. Without Usage access, or before it's been seen up, it's always true (as it was).
     */
    private var gameOnTop = true
    private var gamePkg = ""
    private var startedWall = 0L
    private var checkedTo = 0L
    private var lastCheck = 0L
    private val screensUp = HashMap<String, Boolean>()
    private var seenUp = false
    private var downChecks = 0

    /** Reads Android's records of [pkg]'s screens from [from] to [to] into the map: false if they can't be read. (Swapped in tests.) */
    internal var readScreens: (String, Long, Long, HashMap<String, Boolean>) -> Boolean =
        { pkg, from, to, up -> UsageTime.track(LauncherState.appContext, pkg, from, to, up) }
    /** The screen is on and unlocked. (Swapped in tests.) */
    internal var awake: () -> Boolean = {
        val ctx = LauncherState.appContext
        ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false &&
            ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != true
    }

    private fun checkOnTop(t: Long) {
        if (gamePkg.isEmpty() || !PlayTime.usageAllowed || game == null || t - lastCheck < CHECK_MS - 500) return
        lastCheck = t
        // Asleep or locked: the game stops too, and that isn't you leaving it (looked at again once you're back)
        if (!awake()) return
        val now = System.currentTimeMillis()
        val from = max(startedWall - 2000L, checkedTo - OVERLAP_MS)
        if (!readScreens(gamePkg, from, now, screensUp)) return
        checkedTo = now
        val up = screensUp.containsValue(true)
        if (up) { seenUp = true; downChecks = 0 } else if (seenUp) downChecks++
        val on = !seenUp || up || downChecks < 2
        if (on == gameOnTop) return
        gameOnTop = on
        if (on) { peek = false; dim = false; dx = 0f; dy = 0f; lastAction = t } else achievements = false
        LauncherState.refreshUi()
    }

    /** The top screen got covered: it shows now, if a game was just started (not a picker opened much later). */
    fun topCovered() {
        main.removeCallbacks(over)
        if (game == null) return
        if (SystemClock.elapsedRealtime() - startedAt > COVER_MS) { game = null; return }   // the game never came up
        lastAction = SystemClock.uptimeMillis()
        startTicking()
        LauncherState.refreshUi()
    }

    /** When your games have been left alone for long enough (see [dimAfter]). */
    internal val idleAt get() = lastAction + dimAfter * 1000L

    /** A touch or a button on the bottom screen while your games show: they stay a while longer. */
    fun activity() { lastAction = SystemClock.uptimeMillis() }

    /** Touch (or a button) on it: your games, at full light. */
    fun wake() {
        peek = true; dim = false; achievements = false; dx = 0f; dy = 0f
        lastAction = SystemClock.uptimeMillis()
        LauncherState.refreshUi()
    }

    /** The "Playing" button: back to it (it dims again after a while). */
    fun backToIt() {
        Menus.sheet?.close(); Menus.host?.close()
        peek = false; dim = false; achievements = false
        lastAction = SystemClock.uptimeMillis()
        Sounds.ok()
        if (Rest.again()) return         // (a Windows game: Twin steps aside again)
        LauncherState.refreshUi()
    }

    /** Its Achievements widget, tapped: all your achievements for the game, over it, at full light. */
    fun openAchievements() {
        val g = game ?: return
        if (!showing) return
        achievements = true; dim = false; dx = 0f; dy = 0f
        lastAction = SystemClock.uptimeMillis()
        Ra.want(g, now = true, fresh = 60_000L)       // (the newest, if what's known is older than a minute)
        Sounds.ok()
        LauncherState.refreshUi()
    }

    /** Your achievements closed (B, Y, a tap beside them, or by themselves): back to it, at full light for a while. */
    fun closeAchievements() {
        if (!achievements) return
        achievements = false
        lastAction = SystemClock.uptimeMillis()
        NowPlayingView.current?.invalidate()        // (it wasn't drawn under them)
    }

    /**
     * Seconds played since the game started, without the time the screen was off (the play time clock's own
     * count; a sample while you change the screen with nothing running).
     */
    fun seconds(): Long {
        val g = game ?: return 754
        return (PlayTime.runningMs(g.key) ?: (SystemClock.elapsedRealtime() - startedAt)) / 1000
    }

    // ---------------------------------------------------------------- changing it

    var editing = false; private set
    /** The game the screen is shown with while you change it. */
    var preview: Game? = null; private set
    /** Changing this game's own screen (null: the default). */
    var editFor: Game? = null; private set
    var sel: String? = null
    var carry = false

    /** Open the editor (on the bottom screen): the default ([forGame] null), or [forGame]'s own. */
    fun openEditor(ctx: Context, forGame: Game?) {
        if (NowPlayingEditView.current == null || LauncherState.bottomBusy) {       // (another app is over it)
            Notes.show(ctx, "This is changed on the bottom screen"); return
        }
        val show = forGame ?: game ?: ((LauncherState.selectedItem() as? GameItem)?.game) ?: LauncherState.games.firstOrNull()
        if (show == null) { Notes.show(ctx, "Add some games first"); return }
        Menus.sheet?.close(); Menus.host?.close()
        begin(forGame, show)
        Sounds.ok()
        startTicking()
        LauncherState.refreshUi()
    }

    /** Starts changing the default ([forGame] null) or [forGame]'s own (a copy: its own, else the default), shown with [show]. */
    internal fun begin(forGame: Game?, show: Game) {
        editFor = forGame
        preview = show
        L = if (forGame == null) default else (own[forGame.key] ?: default).copy()
        editing = true; sel = null; carry = false; achievements = false
    }

    fun closeEditor(ctx: Context) {
        val msg = finish() ?: return
        if (game != null) { peek = false; dim = false; lastAction = SystemClock.uptimeMillis() }
        Sounds.ok()
        Notes.show(ctx, msg)
        LauncherState.refreshUi()
    }

    /**
     * Saves what was changed. A game's own that ends up the same as the default isn't kept (the game follows the
     * default again). Returns what to tell you (null: nothing was open).
     */
    internal fun finish(): String? {
        if (!editing) return null
        editing = false; sel = null; carry = false
        val g = editFor
        editFor = null
        val lay = L
        L = default
        if (g == null) {
            saveDefault(); tidyPictures()
            return if (own.isEmpty()) "Saved: every game shows like this"
                   else "Saved as the default (" + own.size + (if (own.size == 1) " game has its own)" else " games have their own)")
        }
        return if (lay.body() == default.body()) {
            if (own.remove(g.key) != null) saveOwn()
            tidyPictures()
            g.title + " uses the default"
        } else {
            own[g.key] = lay
            saveOwn(); tidyPictures()
            "Saved for " + g.title + " only"
        }
    }

    /** Back to black, nothing on it. */
    fun reset() { things.clear(); gameBg = false; L.custom = ""; resetBg(); sel = null; carry = false }

    /** Pictures of yours that no layout uses any more are deleted (the default and every game's own keep theirs). */
    private fun tidyPictures() {
        val keep = HashSet<String>()
        for (l in listOf(default) + own.values) {
            if (l.custom.isNotEmpty()) keep += l.custom
            for (t in l.things) if (t.kind == "pic" && t.text.isNotEmpty()) keep += t.text
        }
        NpPictures.tidy(keep)
    }

    /** The background is black. */
    fun chooseBlack() { L.gameBg = false; L.custom = ""; if (sel == "bg") sel = null }

    /** The background is the game's own (framed again if it was a picture of yours). */
    fun chooseGameBackground() {
        if (L.custom.isNotEmpty()) { L.custom = ""; resetBg() }
        L.gameBg = true; clampBg(); sel = "bg"; carry = false
    }

    /** The background is [name], a picture of yours that [NpPictures] saved (filling the screen). False if nothing is being changed. */
    fun useOwnPicture(name: String): Boolean {
        if (!editing) return false
        L.custom = name; L.gameBg = true; resetBg(); sel = "bg"; carry = false
        return true
    }

    /** The background picture to draw for [lay] with [g]: yours, or (none, or it's gone) the game's own. Null while it loads. */
    private fun bgBitmap(lay: Layout, g: Game): Bitmap? {
        if (lay.custom.isNotEmpty()) {
            NpPictures.get(lay.custom)?.let { return it }
            if (!NpPictures.isGone(lay.custom)) return null
        }
        return Art.saved(g, ArtKind.HERO)
    }

    /** Your own pictures (see [NpPictures]) that are on the bottom screen right now. */
    fun pictures(): Set<String> {
        val lay = if (editing) L else if (showing && !black) layoutFor(game) else return emptySet()
        val out = HashSet<String>()
        if (lay.gameBg && lay.custom.isNotEmpty()) out += lay.custom
        for (t in lay.things) if (t.kind == "pic") out += t.text
        return out
    }

    /** Changing a game's own: back to the default (it follows the default again once you're done). */
    fun useDefault() {
        if (editFor == null) return
        L = default.copy()
        sel = null; carry = false
    }

    /** Adds one (pictures and widgets once each, up to 3 texts). Returns a message if it didn't. */
    fun add(kind: String): String? {
        if (kind == "pic") return "Choose \"My picture…\" in the Add list to pick one"
        if (kind == "ach" && !Ra.signedIn) return "Sign in to RetroAchievements first: Settings → Achievements"
        if (kind != "text") {
            things.firstOrNull { it.kind == kind }?.let { sel = it.id; carry = false; return label(kind) + " is already on it" }
        } else if (things.count { it.kind == "text" } >= 3) return "Up to 3 texts"
        val spots = SPOTS[kind] ?: listOf(50f to 50f)
        val (x, y) = spots.firstOrNull { (sx, sy) -> things.none { abs(it.x - sx) < 9f && abs(it.y - sy) < 6f } } ?: spots[0]
        val t = Thing(kind + (++L.counter), kind, x, y, 1f, if (kind == "text") "Back soon!" else "")
        things += t
        sel = t.id; carry = false
        if (kind == "battery") GameMode.look()        // (while a game plays the battery is only followed if it shows)
        val g = preview
        if (kind == "tall" && g != null && tallOf(g) == null) return g.title + " has no tall grid picture yet: its icon shows"
        if (kind == "ach" && g != null && !hasAchievements(g)) return "Shows only on games with achievements (here: an example)"
        return null
    }

    /** Puts [name], a picture of yours that [NpPictures] saved, on the screen as a thing of its own. Returns a message if it didn't. */
    fun addPicture(name: String): String? {
        if (!editing) return "Nothing is being changed"
        if (things.count { it.kind == "pic" } >= MAX_PICS) return "Up to $MAX_PICS pictures"
        val spots = SPOTS["pic"] ?: listOf(50f to 50f)
        val (x, y) = spots.firstOrNull { (sx, sy) -> things.none { abs(it.x - sx) < 9f && abs(it.y - sy) < 6f } } ?: spots[0]
        val t = Thing("pic" + (++L.counter), "pic", x, y, 1f, name)
        things += t
        sel = t.id; carry = false
        return null
    }

    /** Picture [t] shows [name] instead (where it is and how big it is stay). */
    fun changePicture(t: Thing, name: String) { if (editing) { t.text = name; carry = false } }

    fun remove(id: String) { things.removeAll { it.id == id }; if (sel == id) sel = null; carry = false }

    // ---------------------------------------------------------------- the background, framed like "Move the top picture"

    /** Scale of the background picture ([bw] × [bh]) on the screen, at zoom [z]. */
    private fun bgScale(bw: Float, bh: Float, z: Float = zoom): Float {
        val fit = min(W / bw, H / bh)
        val cover = max(W / bw, H / bh)
        return max(fit, cover * z).coerceAtMost(cover * 3f)
    }

    /** (Older versions' framing) Its middle can't go past where its edge meets the screen's. */
    fun clampBg(bw: Float = 3.1f * H, bh: Float = H) {
        val s = bgScale(bw, bh)
        val hx = W / s / bw / 2
        val hy = H / s / bh / 2
        fx = if (hx >= 0.5f) 0.5f else fx.coerceIn(hx, 1 - hx)
        fy = if (hy >= 0.5f) 0.5f else fy.coerceIn(hy, 1 - hy)
    }

    private fun bgSize(): Pair<Float, Float> = preview?.let { bgBitmap(L, it) }?.let { it.width.toFloat() to it.height.toFloat() } ?: (3.1f * H to H)

    /** Back to filling the screen, in the middle, straight (as a new screen has it). */
    fun resetBg() { L.free = false; fx = 0.5f; fy = 0.5f; zoom = 1f; L.bgX = 0.5f; L.bgY = 0.5f; L.bgZ = 1f; L.bgR = 0f }

    /** Framed as older versions did: now free, in the same place and size (for the [bw] × [bh] picture shown). */
    private fun toFree(bw: Float, bh: Float) {
        if (L.free) return
        val s = bgScale(bw, bh)
        val w = bw * s; val h = bh * s
        val left = if (w <= W) (W - w) / 2 else (W / 2 - fx * w).coerceIn(W - w, 0f)
        val top = if (h <= H) (H - h) / 2 else (H / 2 - fy * h).coerceIn(H - h, 0f)
        L.bgX = (left + w / 2) / W
        L.bgY = (top + h / 2) / H
        L.bgZ = (s / max(W / bw, H / bh)).coerceIn(BG_MIN, BG_MAX)
        L.bgR = 0f
        L.free = true
    }

    /** Some of it ([BG_KEEP] px, as far as it reaches when turned) always stays on the screen. */
    private fun clampFree(bw: Float, bh: Float) {
        val s = max(W / bw, H / bh) * L.bgZ
        val a = Math.toRadians(L.bgR.toDouble())
        val co = abs(cos(a)).toFloat(); val si = abs(sin(a)).toFloat()
        val hx = (bw * co + bh * si) * s / 2
        val hy = (bw * si + bh * co) * s / 2
        L.bgX = (L.bgX * W).coerceIn(BG_KEEP - hx, W - BG_KEEP + hx) / W
        L.bgY = (L.bgY * H).coerceIn(BG_KEEP - hy, H - BG_KEEP + hy) / H
    }

    /** Drag the background by [ddx], [ddy] screen px: it follows the finger, anywhere (some of it stays on the screen). */
    fun dragBg(ddx: Float, ddy: Float) {
        if (ddx == 0f && ddy == 0f) return
        val (bw, bh) = bgSize(); toFree(bw, bh)
        L.bgX += ddx / W
        L.bgY += ddy / H
        clampFree(bw, bh)
    }

    /**
     * Two fingers on the background: zoomed by [k] and turned to [rot]° (straight when it's near) around [px], [py],
     * and moved by [ddx], [ddy] (screen px). The picture under the fingers stays under them.
     */
    fun pinchBg(px: Float, py: Float, ddx: Float, ddy: Float, k: Float, rot: Float) {
        val (bw, bh) = bgSize(); toFree(bw, bh)
        val was = if (L.bgZ > 0f) L.bgZ else 1f
        val z = (was * k).coerceIn(BG_MIN, BG_MAX)
        val r = snapRot(rot)
        val (nx, ny) = around(L.bgX * W, L.bgY * H, px, py, z / was, r - L.bgR, ddx, ddy)
        L.bgZ = z; L.bgR = r
        L.bgX = nx / W; L.bgY = ny / H
        clampFree(bw, bh)
    }

    /** Zoom by [k] (− / +, L / R): the middle of the screen stays where it is. */
    fun zoomBy(k: Float) { pinchBg(W / 2, H / 2, 0f, 0f, k, bgR) }

    /** Turn it by [deg]° (L2 / R2) around its own middle. */
    fun turnBg(deg: Float) {
        val (bw, bh) = bgSize(); toFree(bw, bh)
        pinchBg(L.bgX * W, L.bgY * H, 0f, 0f, 1f, L.bgR + deg)
    }

    /** Fill the screen ↔ the whole picture (straight, in the middle): fill first, unless it fills already. */
    fun wholeOrFill() {
        val (bw, bh) = bgSize(); toFree(bw, bh)
        val fills = abs(L.bgZ - 1f) < 1e-4f && L.bgR == 0f && abs(L.bgX - 0.5f) < 1e-4f && abs(L.bgY - 0.5f) < 1e-4f
        L.bgZ = if (fills) (min(W / bw, H / bh) / max(W / bw, H / bh)).coerceIn(BG_MIN, BG_MAX) else 1f
        L.bgX = 0.5f; L.bgY = 0.5f; L.bgR = 0f
    }

    // ---------------------------------------------------------------- things: any size, turned

    /** Two fingers on [t]: sized by [k] and turned to [rot]° (straight when it's near) around [px], [py], moved by [ddx], [ddy]. */
    fun pinchThing(t: Thing, px: Float, py: Float, ddx: Float, ddy: Float, k: Float, rot: Float) {
        val was = if (t.scale > 0f) t.scale else 1f
        val sc = (was * k).coerceIn(MIN_SIZE, MAX_SIZE)
        val r = snapRot(rot)
        val (nx, ny) = around(t.x / 100f * W, t.y / 100f * H, px, py, sc / was, r - t.rot, ddx, ddy)
        t.scale = sc; t.rot = r
        t.x = (nx / W * 100f).coerceIn(2f, 98f)
        t.y = (ny / H * 100f).coerceIn(2f, 98f)
    }

    /** Bigger or smaller by [k] (L / R), where it is. */
    fun sizeThing(t: Thing, k: Float) { t.scale = (t.scale * k).coerceIn(MIN_SIZE, MAX_SIZE) }

    /** Turned by [deg]° (L2 / R2), where it is. */
    fun turnThing(t: Thing, deg: Float) { t.rot = snapRot(t.rot + deg) }

    /** Its normal size, straight. */
    fun normalThing(t: Thing) { t.scale = 1f; t.rot = 0f }

    // ---------------------------------------------------------------- things: which one is in front

    /** Can [t] go further up (in front of more) or down (behind more)? The things are drawn in order, the last one on top. */
    fun canPull(t: Thing, up: Boolean): Boolean {
        // (Only what's on the screen: not the Achievements while you're signed out)
        val shown = things.filter { shownInEditor(it) }
        val i = shown.indexOf(t)
        return i >= 0 && if (up) i < shown.size - 1 else i > 0
    }

    /** [box] (the straight box [t] is drawn in) turned the way [t] is, around its spot: the smallest straight box round it. */
    fun turnedBounds(t: Thing, box: RectF): RectF {
        if (t.rot == 0f) return RectF(box)
        val cx = t.x / 100f * W
        val cy = t.y / 100f * H
        val a = Math.toRadians(t.rot.toDouble())
        val co = cos(a).toFloat(); val si = sin(a).toFloat()
        val out = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in 0 until 4) {
            val dx = (if (i == 0 || i == 3) box.left else box.right) - cx
            val dy = (if (i < 2) box.top else box.bottom) - cy
            val x = cx + dx * co - dy * si
            val y = cy + dx * si + dy * co
            out.left = min(out.left, x); out.right = max(out.right, x)
            out.top = min(out.top, y); out.bottom = max(out.bottom, y)
        }
        return out
    }

    /**
     * Pulls [t] up ([up]: in front of the next thing above it that it overlaps) or down (behind the next one below it that
     * it overlaps); [touching] says whether [t] overlaps another thing on the screen. The things are drawn one after the
     * other, the last on top, so this only changes their order (and it's saved with the layout). A step never stops
     * at things [t] doesn't touch, as nothing would change on the screen; with none left to pass it goes all the way to
     * the front (back). Returns what to tell you.
     */
    fun moveLayer(t: Thing, up: Boolean, touching: (Thing) -> Boolean): String {
        val list = things
        val i = list.indexOf(t)
        if (i < 0) return ""
        val name = label(t.kind)
        if (!canPull(t, up)) return if (up) "$name is in front already" else "$name is at the back already"
        val step = if (up) 1 else -1
        var j = i + step
        while (j in list.indices && !touching(list[j])) j += step
        val past = list.getOrNull(j)       // the one it goes in front of / behind (null: it touches none: all the way)
        val to = if (past != null) j else if (up) list.size - 1 else 0
        list.removeAt(i)
        list.add(to, t)
        return when {
            past == null -> if (up) "$name: in front of everything" else "$name: behind everything"
            up -> "$name: in front of " + label(past.kind)
            else -> "$name: behind " + label(past.kind)
        }
    }

    // ---------------------------------------------------------------- a Clock's look: style and font, as the Clock widget has them

    /**
     * A Clock's look is kept in its text (a Clock has no other), "style|font", with the same codes as the Clock widget
     * ([ClockLooks], [ClockFonts]), and "|transparency" after them when it isn't solid. Nothing saved = Plain (as before),
     * the usual font, solid: older saves look the same.
     */
    fun clockLook(t: Thing): Pair<String, String> = ClockLooks.parse(t.text)

    /** Clock [t]'s background transparency in % (0 = solid … 100 = only its text), as the Clock widget has it. */
    fun clockSee(t: Thing): Int = t.text.split('|').getOrNull(2)?.trim()?.toIntOrNull()?.coerceIn(0, 100) ?: 0

    /** Give Clock [t] style [style], font [font] and / or transparency [see] % (null = keep). */
    fun setClockLook(t: Thing, style: String? = null, font: String? = null, see: Int? = null) {
        val (s0, f0) = clockLook(t)
        val s = style ?: s0
        val f = font ?: f0
        val v = (see ?: clockSee(t)).coerceIn(0, 100)
        t.text = if (v == 0) ClockLooks.join(s, f) else "$s|$f|$v"
    }

    /** Is ([lx], [ly]) ([W] × [H] px) on [t], whose straight box is [box] (it's turned around its spot), with [pad] px round it? */
    fun onThing(t: Thing, box: RectF, lx: Float, ly: Float, pad: Float = 16f): Boolean {
        var px = lx; var py = ly
        if (t.rot != 0f) {
            val (ux, uy) = around(lx, ly, t.x / 100f * W, t.y / 100f * H, 1f, -t.rot, 0f, 0f)
            px = ux; py = uy
        }
        return px >= box.left - pad && px <= box.right + pad && py >= box.top - pad && py <= box.bottom + pad
    }

    /** ([x], [y]) sized by [k] and turned [deg]° clockwise around ([px], [py]), then moved by [ddx], [ddy]. */
    private fun around(x: Float, y: Float, px: Float, py: Float, k: Float, deg: Float, ddx: Float, ddy: Float): Pair<Float, Float> {
        val a = Math.toRadians(deg.toDouble())
        val co = cos(a).toFloat(); val si = sin(a).toFloat()
        val vx = (x - px) * k; val vy = (y - py) * k
        return (px + ddx + vx * co - vy * si) to (py + ddy + vx * si + vy * co)
    }

    /** An angle as -180 … 180 (not a number: 0). */
    internal fun normRot(a: Float): Float {
        if (!a.isFinite()) return 0f
        var r = a % 360f
        if (r > 180f) r -= 360f
        if (r <= -180f) r += 360f
        return r + 0f     // (no -0)
    }

    /** Within 6° of straight or a quarter turn: exactly that, so it's easy to put back straight. */
    internal fun snapRot(a: Float): Float {
        val r = normRot(a)
        val q = Math.round(r / 90f) * 90f
        return if (abs(r - q) < 6f) normRot(q) else r
    }

    // ---------------------------------------------------------------- drawing (the screen, and its picture in the editor)

    private val p = Ui.paint()
    private val tp = Ui.textPaint(bold = true)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outline = Ui.paint(Paint.Style.STROKE)
    private val clip = Path()
    private val r1 = RectF()
    private val src = android.graphics.Rect()
    private val logoFace = Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)
    /** Draws a Clock in one of the Clock widget's styles (the screen and the editor draw one after the other). */
    private val clockFace = ClockFace()
    /** A styled Clock at size 1: the Clock widget's own shape (400 × 190), a little bigger. */
    private const val CLOCK_W = 520f
    private const val CLOCK_H = 247f

    private fun tallOf(g: Game): Bitmap? = Art.box(g)?.takeIf { it.height >= it.width * 1.15f }

    /** One run of the charging light through the battery. */
    private const val LIGHT_MS = 1600L
    /** Where the charging light is in its run while this screen is drawn (-1: still). */
    private var lightAt = -1f
    /**
     * The charging light runs while it charges and the screen is bright (in the editor, too): dim, it holds still
     * (the bolt says it's charging), except for a few seconds after you plug in. Not drawn 30 times a second for hours.
     */
    private fun lightOn(edit: Boolean) = SysStatus.charging && (edit || !dim || SysStatus.sweeping())

    /** [g]'s screen (in the editor: the one being changed) has a battery that moves right now: it wants the next frame soon. */
    fun batteryMoving(g: Game?, edit: Boolean): Boolean {
        val lay = if (edit) L else layoutFor(g)
        if (lay.things.none { it.kind == "battery" }) return false
        return lightOn(edit) || SystemClock.uptimeMillis() - SysStatus.batteryAt < SysStatus.POP_MS
    }
    /** The battery is on the bottom screen right now. */
    val wantsBattery get() = if (editing) showsBattery(null, true) else showing && !black && showsBattery(game, false)
    /** [g]'s screen (or the one being changed) shows the battery. */
    fun showsBattery(g: Game?, edit: Boolean) = (if (edit) L else layoutFor(g)).things.any { it.kind == "battery" }

    /** Text color on it: white (the Departure board: its yellow). */
    private fun ink() = if (LauncherState.boardLook) 0xFFFFCE28.toInt() else 0xFFF2F4F8.toInt()
    private fun sub() = if (LauncherState.boardLook) 0xFFC9A92A.toInt() else 0xFFA3ABB9.toInt()

    /**
     * Draws it into [r] for game [g] (its layout; in the editor, the one being changed): black, the background,
     * then the things. [boxes] gets each thing's box (in [W] × [H] px), for the editor. [edit] draws the
     * editor's marks and no dimming.
     */
    fun draw(c: Canvas, r: RectF, g: Game, edit: Boolean, boxes: MutableMap<String, RectF>? = null) {
        val lay = if (edit) L else layoutFor(g)
        val k = min(r.width() / W, r.height() / H)
        p.color = 0xFF000000.toInt()
        c.drawRect(r, p)
        c.save()
        c.translate(r.centerX() - W * k / 2, r.centerY() - H * k / 2)
        c.scale(k, k)
        c.clipRect(0f, 0f, W, H)
        if (lay.gameBg) bgBitmap(lay, g)?.let { bg ->
            val bw = bg.width.toFloat(); val bh = bg.height.toFloat()
            if (lay.free) {
                // Anywhere, any size, turned around its middle
                val s = max(W / bw, H / bh) * lay.bgZ
                val w = bw * s; val h = bh * s
                c.save()
                c.translate(lay.bgX * W, lay.bgY * H)
                if (lay.bgR != 0f) c.rotate(lay.bgR)
                r1.set(-w / 2, -h / 2, w / 2, h / 2)
                c.drawBitmap(bg, null, r1, bmpPaint)
                if (edit && sel == "bg") {
                    // (its edge, where it doesn't reach past the screen)
                    outline.pathEffect = DashPathEffect(floatArrayOf(22f, 14f), 0f)
                    outline.color = LauncherState.accent; outline.strokeWidth = 5f
                    c.drawRect(r1, outline)
                }
                c.restore()
            } else {
                val s = bgScale(bw, bh, lay.zoom)
                val w = bw * s; val h = bh * s
                val left = if (w <= W) (W - w) / 2 else (W / 2 - lay.fx * w).coerceIn(W - w, 0f)
                val top = if (h <= H) (H - h) / 2 else (H / 2 - lay.fy * h).coerceIn(H - h, 0f)
                r1.set(left, top, left + w, top + h)
                c.drawBitmap(bg, null, r1, bmpPaint)
            }
        }
        if (edit && sel == "bg") {
            outline.pathEffect = if (carry) null else DashPathEffect(floatArrayOf(28f, 18f), 0f)
            outline.color = LauncherState.accent; outline.strokeWidth = 12f
            c.drawRect(6f, 6f, W - 6f, H - 6f, outline)
        }
        lightAt = if (lightOn(edit)) (SystemClock.uptimeMillis() % LIGHT_MS) / LIGHT_MS.toFloat() else -1f
        val shift = !edit && dim
        if (shift) c.translate(dx, dy)
        val shadow = lay.gameBg
        for (t in lay.things) {
            // Achievements: signed out, or (while you play) a game without them: not there at all (not drawn, not touched)
            if (t.kind == "ach" && !achShown(g, edit)) continue
            // Turned around its spot (its box, for the editor, is the straight one)
            val turned = t.rot != 0f
            if (turned) { c.save(); c.rotate(t.rot, t.x / 100f * W, t.y / 100f * H) }
            val box = drawThing(c, t, g, shadow, edit)
            boxes?.put(t.id, RectF(box))
            if (edit && sel == t.id) {
                outline.pathEffect = if (carry) null else DashPathEffect(floatArrayOf(22f, 14f), 0f)
                outline.color = LauncherState.accent; outline.strokeWidth = 7f
                r1.set(box); r1.inset(-18f, -18f)
                c.drawRoundRect(r1, 16f, 16f, outline)
            }
            if (turned) c.restore()
        }
        if (shift) c.translate(-dx, -dy)
        if (!edit && dim) c.drawColor((dimPct * 255 / 100) shl 24)      // dim: [dimPct] % darker
        c.restore()
    }

    private fun text(c: Canvas, s: String, x: Float, cy: Float, size: Float, color: Int, face: Typeface, shadow: Boolean, center: Boolean = true, keepFace: Boolean = false): Float {
        tp.typeface = if (LauncherState.boardLook && !keepFace) Board.mono else face
        tp.textSize = size
        tp.color = color
        if (shadow) tp.setShadowLayer(size * 0.25f, 0f, size * 0.05f, 0xC0000000.toInt()) else tp.clearShadowLayer()
        if (center) Ui.textCentered(c, s, x, cy, tp) else Ui.textLeft(c, s, x, cy, tp)
        return tp.measureText(s)
    }

    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    /** One thing, its middle at its spot ([edit]: in the editor). Returns its box. */
    private fun drawThing(c: Canvas, t: Thing, g: Game, shadow: Boolean, edit: Boolean): RectF {
        val f = t.scale
        val cx = t.x / 100f * W
        val cy = t.y / 100f * H
        val box = RectF()
        fun picture(bmp: Bitmap?, w: Float, h: Float, radius: Float, fallback: (RectF) -> Unit) {
            box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            c.save()
            clip.reset(); clip.addRoundRect(box, radius, radius, Path.Direction.CW)
            c.clipPath(clip)
            if (bmp != null) {
                // fill the box, from the middle
                val s = max(w / bmp.width, h / bmp.height)
                val sw = w / s; val sh = h / s
                src.set(((bmp.width - sw) / 2).toInt(), ((bmp.height - sh) / 2).toInt(), ((bmp.width + sw) / 2).toInt(), ((bmp.height + sh) / 2).toInt())
                c.drawBitmap(bmp, src, box, bmpPaint)
            } else fallback(box)
            c.restore()
        }
        fun icon() {
            val s = 360f * f
            // In the look's style: Departure board square-ish, Galaxy round, Kawaii with a white sticker edge
            val rad = when { SheetStyle.board -> 14f * f; SheetStyle.galaxy -> s / 2; else -> s * LauncherState.cornerFrac }
            if (SheetStyle.kawaii) {
                p.color = 0xFFFFFFFF.toInt()
                c.drawRoundRect(cx - s / 2 - 12f * f, cy - s / 2 - 12f * f, cx + s / 2 + 12f * f, cy + s / 2 + 12f * f, rad + 12f * f, rad + 12f * f, p)
            }
            picture(Art.tile(g), s, s, rad) { b -> TileDraw.game(c, g, b, 0f, badge = false, title = true) }
            if (SheetStyle.kawaii) box.inset(-12f * f, -12f * f)
        }
        when (t.kind) {
            "icon" -> icon()
            "tall" -> {
                val bmp = tallOf(g)
                if (bmp == null) icon() else picture(bmp, 400f * f, 600f * f, 26f * f) {}
            }
            "logo" -> {
                val logo = Art.saved(g, ArtKind.LOGO)
                if (logo != null) {
                    val s = min(1000f * f / logo.width, 320f * f / logo.height)
                    val w = logo.width * s; val h = logo.height * s
                    box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
                    c.drawBitmap(logo, null, box, bmpPaint)
                } else {
                    // No logo yet: the name, big
                    tp.typeface = logoFace; tp.textSize = 112f * f
                    val lines = Ui.wrap(g.title.uppercase(), tp, 1000f * f, 2)
                    val lh = 112f * f * 1.02f
                    var y = cy - lh * (lines.size - 1) / 2
                    var mw = 0f
                    for (l in lines) { mw = max(mw, text(c, l, cx, y, 112f * f, ink(), logoFace, true)); y += lh }
                    box.set(cx - mw / 2, cy - lh * lines.size / 2, cx + mw / 2, cy + lh * lines.size / 2)
                }
            }
            "pic" -> {
                // One of your own pictures, whole (not cropped), its longest side 600 px at normal size
                val bmp = if (t.text.isNotEmpty()) NpPictures.get(t.text) else null
                val m = 600f * f
                val k = if (bmp != null) min(m / bmp.width, m / bmp.height) else 1f
                val w = if (bmp != null) bmp.width * k else m * 0.75f
                val h = if (bmp != null) bmp.height * k else m * 0.75f
                box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
                val rad = 22f * f
                if (bmp != null) {
                    c.save()
                    clip.reset(); clip.addRoundRect(box, rad, rad, Path.Direction.CW)
                    c.clipPath(clip)
                    c.drawBitmap(bmp, null, box, bmpPaint)
                    c.restore()
                } else {
                    // Still loading, or the file is gone: a quiet frame
                    p.color = 0x33FFFFFF
                    c.drawRoundRect(box, rad, rad, p)
                    if (NpPictures.isGone(t.text)) text(c, "Picture missing", cx, cy, 34f * f, sub(), regular, false)
                }
            }
            "name" -> {
                tp.typeface = bold; tp.textSize = 58f * f
                val s = Ui.ellipsize(if (LauncherState.boardLook) g.title.uppercase() else g.title, tp, 1150f)
                val w = text(c, s, cx, cy, 58f * f, ink(), bold, shadow)
                box.set(cx - w / 2, cy - 36f * f, cx + w / 2, cy + 36f * f)
            }
            "timer" -> {
                val secs = seconds()
                val clock = (secs / 3600).let { h -> if (h > 0) "%d:%02d:%02d".format(h, secs % 3600 / 60, secs % 60) else "%d:%02d".format(secs / 60, secs % 60) }
                tp.typeface = bold; tp.textSize = 54f * f
                val cw = tp.measureText(clock)
                tp.typeface = regular; tp.textSize = 30f * f
                val pw = tp.measureText("  playing now")
                val y1 = cy - 30f * f
                val x0 = cx - (cw + pw) / 2
                text(c, clock, x0, y1, 54f * f, LauncherState.accent, bold, shadow, center = false)
                text(c, "  playing now", x0 + cw, y1 + 6f * f, 30f * f, sub(), regular, shadow, center = false)
                val sys = Systems.byId[g.system]
                val total = PlayTime.totalText(PlayTime.total(g.key) + secs * 1000) + " in all"
                tp.typeface = regular; tp.textSize = 30f * f
                val tw = tp.measureText(total)
                tp.typeface = bold; tp.textSize = 25f * f
                val sw = if (sys != null) tp.measureText(sys.short) + 36f * f + 16f * f else 0f
                var x = cx - (sw + tw) / 2
                val y2 = cy + 34f * f
                if (sys != null) {
                    p.color = sys.color
                    c.drawRoundRect(x, y2 - 22f * f, x + sw - 16f * f, y2 + 22f * f, 22f * f, 22f * f, p)
                    text(c, sys.short, x + (sw - 16f * f) / 2, y2, 25f * f, 0xFFFFFFFF.toInt(), bold, false)
                    x += sw
                }
                text(c, total, x, y2, 30f * f, sub(), regular, shadow, center = false)
                val bw = max(cw + pw, sw + tw)
                box.set(cx - bw / 2, cy - 62f * f, cx + bw / 2, cy + 60f * f)
            }
            "clock" -> {
                val ctx = LauncherState.appContext
                val (styleCode, fontCode) = clockLook(t)
                val font = ClockFonts.face(fontCode)            // null: the style's own (or the usual one)
                val style = ClockLooks.resolve(styleCode)       // null: Plain, as before
                if (style != null) {
                    // In one of the Clock widget's styles (time and date, on its own card; its transparency fades the card)
                    val w = CLOCK_W * f; val h = CLOCK_H * f
                    box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
                    clockFace.draw(c, box, style, ClockFace.Moment.now(ctx), font, LauncherState.accent, clockSee(t),
                        h * LauncherState.cornerFrac * ClockLooks.cornerK(style))
                } else {
                    val s = android.text.format.DateFormat.format(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm", java.util.Date()).toString()
                    val w = text(c, s, cx, cy, 150f * f, ink(), font ?: bold, shadow, keepFace = font != null)
                    box.set(cx - w / 2, cy - 78f * f, cx + w / 2, cy + 78f * f)
                }
            }
            "date" -> {
                val s = android.text.format.DateFormat.format("EEE d MMM", java.util.Date()).toString()
                val w = text(c, s, cx, cy, 46f * f, sub(), bold, shadow)
                box.set(cx - w / 2, cy - 28f * f, cx + w / 2, cy + 28f * f)
            }
            "battery" -> {
                val st = SysStatus
                val pct = st.pct
                tp.typeface = bold; tp.textSize = 40f * f
                val label = "$pct%"
                val lw = tp.measureText(label)
                val bh = 36f * f
                val bw = bh * 2.2f
                val w = bw + 22f * f + lw
                val x0 = cx - w / 2
                // Plugged in or out: it pops for a moment; charging: the bolt, and the light runs (see [lightAt])
                val k = st.pop(st.batteryAt)
                if (k != 1f) { c.save(); c.scale(k, k, x0 + bh, cy) }
                Ui.battery(c, x0, cy, bh, pct, st.charging, ink(), LauncherState.accent, p, plugged = st.plugged, light = lightAt)
                if (k != 1f) c.restore()
                text(c, label, x0 + bw + 22f * f, cy, 40f * f, ink(), bold, shadow, center = false)
                box.set(x0, cy - 26f * f, x0 + w, cy + 26f * f)
            }
            "ach" -> drawAchievements(c, g, cx, cy, f, box, shadow, edit)
            else -> {
                val s = t.text.ifBlank { " " }
                val w = text(c, s, cx, cy, 56f * f, ink(), bold, shadow)
                box.set(cx - max(w, 40f) / 2, cy - 36f * f, cx + max(w, 40f) / 2, cy + 36f * f)
            }
        }
        tp.clearShadowLayer()
        return box
    }

    // ---------------------------------------------------------------- the Achievements widget (RetroAchievements)

    /** [g] has achievements you can see: signed in to RetroAchievements, it's found there, and your progress is in. */
    private fun hasAchievements(g: Game): Boolean = Ra.signedIn && (Ra.status(g)?.progress?.total ?: 0) > 0

    /**
     * The Achievements widget is there: only signed in to RetroAchievements, and while you play only for a game that has
     * achievements. In the editor a game without them shows an example, so it can be put in place. Asks RetroAchievements
     * for what's missing (cheap: it's drawn every second).
     */
    private fun achShown(g: Game, edit: Boolean): Boolean {
        if (!Ra.signedIn) return false
        if (edit) { Ra.want(g); return true }
        Ra.want(g, fresh = ACH_FRESH_MS)
        return hasAchievements(g)
    }

    /** [t] can be seen (and picked) in the editor: not the Achievements while you're signed out of RetroAchievements. */
    fun shownInEditor(t: Thing) = t.kind != "ach" || Ra.signedIn

    /**
     * Is ([x], [y]) on [g]'s Achievements widget, on a screen [w] × [h] px last drawn with [boxes] (see [draw])? Only where
     * it's on top (a thing drawn over it isn't it). It's the only thing on Now playing a tap does something with.
     */
    fun achievementsAt(g: Game, w: Float, h: Float, x: Float, y: Float, boxes: Map<String, RectF>): Boolean {
        if (dim && dimPct >= 100) return false       // (dimmed to black it can't be seen: a tap there shows your games)
        val k = min(w / W, h / H)
        if (k <= 0f) return false
        var lx = (x - (w / 2 - W * k / 2)) / k
        var ly = (y - (h / 2 - H * k / 2)) / k
        if (dim) { lx -= dx; ly -= dy }        // (moved a little by the burn-in guard)
        val top = layoutFor(g).things.lastOrNull { t -> boxes[t.id]?.let { onThing(t, it, lx, ly) } == true } ?: return false
        return top.kind == "ach" && hasAchievements(g)        // (and it's still there now)
    }

    /**
     * [g]'s screen shows nothing right now: black with nothing on it, or only an Achievements widget that isn't there
     * (signed out, or a game without achievements; asked about again each time, so it shows once its progress is in).
     * Then it isn't drawn every second for nothing.
     */
    fun showsNothing(g: Game?): Boolean {
        val lay = layoutFor(g)
        if (lay.empty) return true
        if (lay.gameBg || lay.things.any { it.kind != "ach" }) return false
        return g == null || !achShown(g, edit = false)
    }

    /**
     * The Achievements widget, its middle at ([cx], [cy]), [f] its size: the trophy (filled once you have them all),
     * "12 / 45" and "achievements" (or the award: Mastered …), a › (tap it: all of them), and under it a bar of how far
     * you are, with the %. In the look's letters and colors, like the play timer. In the editor, for a game without
     * achievements: an example, faded (while you play it isn't there).
     */
    private fun drawAchievements(c: Canvas, g: Game, cx: Float, cy: Float, f: Float, box: RectF, shadow: Boolean, edit: Boolean) {
        val pr = Ra.status(g)?.progress?.takeIf { it.total > 0 }
        // (While you play, the progress is there (see [achShown]); if it went in the meantime: nothing, never the example)
        if (pr == null && !edit) { box.set(cx, cy, cx, cy); return }
        val example = pr == null                       // (only in the editor)
        val earned = pr?.earned ?: 12
        val total = pr?.total ?: 45
        val pct = (earned * 100 / total).coerceIn(0, 100)
        val all = pr != null && earned >= total
        val award = pr?.let { Ra.awardText(it.award) }.orEmpty()
        val word = award.ifEmpty { "achievements" }
        val board = LauncherState.boardLook
        fun width(s: String, size: Float, face: Typeface): Float {
            tp.typeface = if (board) Board.mono else face; tp.textSize = size
            return tp.measureText(s)
        }
        // Line 1: trophy, count, word, ›   Line 2: the bar, the %
        val count = "$earned / $total"
        val iconS = 60f * f
        val chevS = 34f * f
        val nw = width(count, 54f * f, bold)
        val ww = width("  $word", 30f * f, regular)
        val line1 = iconS + 16f * f + nw + ww + 10f * f + chevS
        val pctText = "$pct %"
        val pw = width(pctText, 30f * f, bold)
        val barH = 14f * f
        val barW = max(line1 - 18f * f - pw, 220f * f)
        val line2 = barW + 18f * f + pw
        val full = max(line1, line2)
        box.set(cx - full / 2, cy - 64f * f, cx + full / 2, cy + 56f * f)
        if (example) c.saveLayerAlpha(box.left - 40f * f, box.top - 40f * f, box.right + 40f * f, box.bottom + 40f * f, 110)
        val y1 = cy - 26f * f
        var x = cx - line1 / 2
        val icon = if (all) "trophyF" else "trophy"
        if (shadow) Icons.draw(c, icon, x + iconS / 2, y1 + 3f * f, iconS, 0x80000000.toInt())
        Icons.draw(c, icon, x + iconS / 2, y1, iconS, if (board) ink() else LauncherState.accent)
        x += iconS + 16f * f
        text(c, count, x, y1, 54f * f, ink(), bold, shadow, center = false)
        x += nw
        text(c, "  $word", x, y1 + 6f * f, 30f * f, if (award.isNotEmpty()) LauncherState.accent else sub(), regular, shadow, center = false)
        x += ww + 10f * f
        if (shadow) Icons.draw(c, "chev", x + chevS / 2, y1 + 2f * f, chevS, 0x80000000.toInt())
        Icons.draw(c, "chev", x + chevS / 2, y1, chevS, sub())
        // How far you are
        val y2 = cy + 34f * f
        val bx = cx - line2 / 2
        val rad = if (board) 2f * f else barH / 2
        if (shadow) {
            p.color = 0x55000000
            c.drawRoundRect(bx, y2 - barH / 2 + 2f * f, bx + barW, y2 + barH / 2 + 2f * f, rad, rad, p)
        }
        p.color = (ink() and 0x00FFFFFF) or 0x40000000
        c.drawRoundRect(bx, y2 - barH / 2, bx + barW, y2 + barH / 2, rad, rad, p)
        if (pct > 0) {
            p.color = LauncherState.accent
            c.drawRoundRect(bx, y2 - barH / 2, bx + max(barW * pct / 100f, barH), y2 + barH / 2, rad, rad, p)
        }
        text(c, pctText, bx + barW + 18f * f, y2, 30f * f, sub(), bold, shadow, center = false)
        if (example) c.restore()
    }
}

/**
 * The bottom screen while a game runs up there: black, or what you put on it. Touch: your games. Hold: change it.
 * A tap on its Achievements widget: all your achievements for the game ([achList], over it).
 */
class NowPlayingView(ctx: Context) : View(ctx), LauncherState.Listener {
    companion object { var current: NowPlayingView? = null; private set }
    /** Where your achievements show when its Achievements widget is tapped (an options card of its own, over it). */
    var achList: ItemSheetView? = null
    private val box = RectF()
    /** Where each thing was drawn last (in its own px, see [NowPlaying.W]): what a tap is on. */
    private val boxes = HashMap<String, RectF>()
    private val main = Handler(Looper.getMainLooper())
    /** A finger is down (a touch shows your games when it lifts). */
    private var touching = false
    /** Still a hold: the finger hasn't moved (a swipe never opens the editor). */
    private var holding = false
    /** The finger went down on the Achievements widget (lifted there, still: your achievements open). */
    private var downOnAch = false
    private var downX = 0f
    private var downY = 0f
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private val hold = Runnable { holding = false; touching = false; if (NowPlaying.showing) NowPlaying.openEditor(context, NowPlaying.game) }
    /** Every second (clock, timer) – not while your achievements cover it: nothing of it shows then, so it isn't drawn for nothing. */
    private val tick: () -> Unit = {
        // (Also once more after something went, so it never stays on the screen)
        if (visibility == VISIBLE && achList?.isOpen != true && (drawn || !NowPlaying.black)) invalidate()
    }
    /** The last frame showed something (not just black). */
    private var drawn = false
    private val artListener: () -> Unit = { if (visibility == VISIBLE) invalidate() }
    /** Plugged in or out, a new %: at once (not at the next second), if the battery is on it. */
    private val batteryChanged: () -> Unit = { if (visibility == VISIBLE && NowPlaying.showsBattery(NowPlaying.game, edit = false)) invalidate() }
    /** The charging light's next step (one at a time). */
    private val frame = Runnable { invalidate() }
    /** The game's pictures it shows (see [Art.keepers]). */
    private val keys = ArrayList<String>()
    private val keeper: (ArrayList<String>) -> Unit = { if (windowVisibility == VISIBLE && isShown && !NowPlaying.black) it.addAll(keys) }

    init { visibility = GONE }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); current = this
        LauncherState.addListener(this); NowPlaying.listeners += tick; Art.listeners.add(artListener); SysStatus.addListener(batteryChanged); sync()
        Art.keepers.add(keeper)
    }
    override fun onDetachedFromWindow() {
        if (current === this) current = null
        LauncherState.removeListener(this); NowPlaying.listeners -= tick; Art.listeners.remove(artListener); SysStatus.removeListener(batteryChanged)
        Art.keepers.remove(keeper)
        main.removeCallbacks(hold)
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }
    override fun onStyleChanged() = sync()
    override fun onItemsChanged() = sync()

    private fun sync() {
        NowPlaying.ensureTicking()       // (the bottom screen came free again, it was turned on …)
        val v = if (NowPlaying.showing) VISIBLE else GONE
        if (visibility != v) {
            visibility = v
            // Options or a list left open underneath would still get the buttons: close them
            if (v == VISIBLE) { Menus.sheet?.close(); Menus.host?.close() }
        }
        // Your achievements (its Achievements widget, tapped): over it while it shows, gone with it
        achList?.let { list ->
            val g = NowPlaying.game?.takeIf { NowPlaying.showing && NowPlaying.achievements }
            if (g != null) { if (!list.isOpen) list.show { RaSheets.nowPlayingPage(context, g) } }
            else if (list.isOpen) list.close()
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        NowPlaying.fit(this)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF000000.toInt())
        removeCallbacks(frame)
        drawn = false
        val g = NowPlaying.game ?: return
        if (NowPlaying.layoutFor(g).empty) return
        if (achList?.isOpen == true) return       // (your achievements cover all of it: nothing is drawn under them)
        if (NowPlaying.black) { boxes.clear(); keys.clear(); return }       // (dimmed all the way: only black, no picture is loaded for it)
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        boxes.clear()
        keys.clear()
        Art.noting = keys
        try { NowPlaying.draw(c, box, g, edit = false, boxes = boxes) } finally { Art.noting = null }
        drawn = boxes.isNotEmpty() || NowPlaying.layoutFor(g).gameBg
        if (NowPlaying.batteryMoving(g, edit = false)) postDelayed(frame, 28)       // 30 a second, only while it moves
    }

    /** ([x], [y]) is on the Achievements widget (as it was drawn last). */
    private fun onAchievements(x: Float, y: Float): Boolean {
        val g = NowPlaying.game ?: return false
        return NowPlaying.achievementsAt(g, width.toFloat(), height.toFloat(), x, y, boxes)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; holding = true; downX = e.x; downY = e.y
                downOnAch = onAchievements(e.x, e.y)
                main.removeCallbacks(hold); main.postDelayed(hold, 600)
            }
            MotionEvent.ACTION_MOVE -> if (holding && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) {
                holding = false; main.removeCallbacks(hold)        // a swipe: no editor (it still shows your games)
            }
            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(hold)
                if (touching) {
                    // A tap on the Achievements widget: all your achievements (nothing else on it does anything);
                    // anywhere else, or a swipe: your games, as always
                    if (downOnAch && holding && onAchievements(e.x, e.y)) NowPlaying.openAchievements() else NowPlaying.wake()
                }
                touching = false; holding = false; downOnAch = false
            }
            MotionEvent.ACTION_CANCEL -> { touching = false; holding = false; downOnAch = false; main.removeCallbacks(hold) }
        }
        return true      // nothing behind it gets touches
    }
}

/** While your games show: a "Playing …" button at the bottom; tap it to go back. Only the button takes touches. */
class NowPlayingPillView(ctx: Context) : View(ctx), LauncherState.Listener {
    private val pill = RectF()
    private val p = Ui.paint()
    private val tp = Ui.textPaint(bold = true)
    private var down = false
    private val tick: () -> Unit = { if (visibility == VISIBLE) invalidate() }
    /** The game's picture on it (see [Art.keepers]). */
    private val keys = ArrayList<String>()
    private val keeper: (ArrayList<String>) -> Unit = { if (windowVisibility == VISIBLE && isShown) it.addAll(keys) }

    init { visibility = GONE }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); LauncherState.addListener(this); NowPlaying.listeners += tick; Art.keepers.add(keeper); sync() }
    override fun onDetachedFromWindow() { LauncherState.removeListener(this); NowPlaying.listeners -= tick; Art.keepers.remove(keeper); super.onDetachedFromWindow() }
    override fun onStyleChanged() = sync()

    private fun sync() {
        val v = if (NowPlaying.pill) VISIBLE else GONE
        if (visibility != v) visibility = v
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val g = NowPlaying.game ?: return
        val s = height / 1080f
        val secs = NowPlaying.seconds()
        val time = if (secs >= 3600) "%d:%02d:%02d".format(secs / 3600, secs % 3600 / 60, secs % 60) else "%d:%02d".format(secs / 60, secs % 60)
        tp.typeface = SheetStyle.face(2)
        tp.textSize = 32 * s
        val label = SheetStyle.label("Playing ") + Ui.ellipsize(SheetStyle.label(g.title), tp, width * 0.45f) + " · " + time
        val h = 88 * s
        val w = min(width * 0.94f, tp.measureText(label) + 14 * s + 60 * s + 18 * s + 36 * s + 50 * s)
        pill.set(width / 2f - w / 2, height - 54 * s - h, width / 2f + w / 2, height - 54 * s)
        p.color = Palette.shadow()
        val r = if (SheetStyle.board) 12 * s else h / 2
        c.drawRoundRect(pill.left, pill.top + 6 * s, pill.right, pill.bottom + 6 * s, r, r, p)
        p.color = if (down) SheetStyle.mix(LauncherState.accent, 0xFF000000.toInt(), 0.15f) else LauncherState.accent
        c.drawRoundRect(pill, r, r, p)
        val ic = 60 * s
        val icx = pill.left + 14 * s + ic / 2
        keys.clear()
        Art.noting = keys
        val pic = Art.tile(g)
        Art.noting = null
        if (pic != null) {
            c.save()
            val cp = Path(); cp.addCircle(icx, pill.centerY(), ic / 2, Path.Direction.CW); c.clipPath(cp)
            c.drawBitmap(pic, null, RectF(icx - ic / 2, pill.centerY() - ic / 2, icx + ic / 2, pill.centerY() + ic / 2), p)
            c.restore()
        } else {
            p.color = 0x33FFFFFF
            c.drawCircle(icx, pill.centerY(), ic / 2, p)
        }
        tp.color = Palette.onAccent()
        Ui.textLeft(c, Ui.ellipsize(label, tp, pill.right - 70 * s - (icx + ic / 2 + 18 * s)), icx + ic / 2 + 18 * s, pill.centerY(), tp)
        Icons.draw(c, "back", pill.right - 40 * s, pill.centerY(), 36 * s, Palette.onAccent())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val inside = pill.contains(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!inside) return false; down = true; invalidate() }
            MotionEvent.ACTION_UP -> { if (down && inside) NowPlaying.backToIt(); down = false; invalidate() }
            MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
        }
        return true
    }
}

/**
 * Changing the Now playing screen (the default, or one game's own): the screen in the middle, tools above
 * (background, + Add, Reset, Done; a game's own also has Default)
 * and below (the one you picked: Normal, ▲ ▼ (pull it up in front of what it covers / down behind what covers it),
 * text, Remove; the background: zoom, whole / fill, Reset). Drag anything
 * anywhere (it snaps to the middle), the background too; two fingers on it: pinch for its size (zoom), twist to turn it.
 * Controller: D-pad chooses, A picks up, D-pad moves, L R size (zoom), L2 R2 turn, X normal (background: whole / fill),
 * SELECT + Add, START: everything in the tool bar (with Pull up / Pull down), Y done.
 */
class NowPlayingEditView(ctx: Context) : View(ctx), LauncherState.Listener {
    companion object { var current: NowPlayingEditView? = null; private set }

    private class Chip(val id: String, val r: RectF)
    private val chips = ArrayList<Chip>()
    private val stage = RectF()
    private val boxes = HashMap<String, RectF>()
    private val p = Ui.paint()
    private val tp = Ui.textPaint(bold = true)
    private var pressed: String? = null
    private var dragId: String? = null
    private var lastX = 0f
    private var lastY = 0f
    private var grabX = 0f
    private var grabY = 0f
    /** The finger a one-finger drag follows. */
    private var trackId = -1
    /** Two fingers on what the first one picked: [pA] and [pB], last seen this far apart, at this angle, around here. */
    private var pinching = false
    private var pA = -1
    private var pB = -1
    private var pSpan = 0f
    private var pAngle = 0f
    private var pMidX = 0f
    private var pMidY = 0f
    /** The turn the fingers ask for (it's put straight when it's near). */
    private var pRot = 0f
    private val tick: () -> Unit = { if (visibility == VISIBLE) invalidate() }
    private val artListener: () -> Unit = { if (visibility == VISIBLE) invalidate() }
    private val batteryChanged: () -> Unit = { if (visibility == VISIBLE && NowPlaying.showsBattery(null, edit = true)) invalidate() }
    private val frame = Runnable { invalidate() }
    /** The game's pictures it shows (see [Art.keepers]). */
    private val keys = ArrayList<String>()
    private val keeper: (ArrayList<String>) -> Unit = { if (windowVisibility == VISIBLE && isShown) it.addAll(keys) }

    init { visibility = GONE }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); current = this
        LauncherState.addListener(this); NowPlaying.listeners += tick; Art.listeners.add(artListener); SysStatus.addListener(batteryChanged); sync()
        Art.keepers.add(keeper)
    }
    override fun onDetachedFromWindow() {
        if (current === this) current = null
        LauncherState.removeListener(this); NowPlaying.listeners -= tick; Art.listeners.remove(artListener); SysStatus.removeListener(batteryChanged)
        Art.keepers.remove(keeper)
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }
    override fun onStyleChanged() = sync()

    private fun sync() {
        val v = if (NowPlaying.editing) VISIBLE else GONE
        if (visibility != v) visibility = v
        invalidate()
    }

    private fun chip(c: Canvas, id: String, x: Float, cy: Float, h: Float, label: String, icon: String?, on: Boolean = false, red: Boolean = false, right: Boolean = false): Float {
        tp.typeface = SheetStyle.face(2)
        tp.textSize = h * 0.4f
        val l = SheetStyle.label(label)
        val w = tp.measureText(l) + h * 0.7f + (if (icon != null) h * 0.62f else 0f)
        val left = if (right) x - w else x
        val r = RectF(left, cy - h / 2, left + w, cy + h / 2)
        val rad = if (SheetStyle.board) h * 0.16f else h / 2
        p.color = when { on -> LauncherState.accent; id == pressed -> SheetStyle.mix(Palette.card(), Palette.text(), 0.14f); else -> SheetStyle.mix(Palette.bg(), Palette.text(), 0.09f) }
        c.drawRoundRect(r, rad, rad, p)
        val ink = when { on -> Palette.onAccent(); red -> 0xFFE5484D.toInt(); else -> Palette.text() }
        var tx = left + h * 0.35f
        if (icon != null) { Icons.draw(c, icon, tx + h * 0.25f, cy, h * 0.5f, ink); tx += h * 0.62f }
        tp.color = ink
        Ui.textLeft(c, l, tx, cy, tp)
        chips += Chip(id, r)
        return if (right) left else r.right
    }

    /**
     * Two arrow buttons for the picked [t], ending at [right] (the bar is full when a Clock is picked, so no words): ▲ pulls it
     * up, in front of what it covers; ▼ pulls it down, behind what covers it. Faint when it can't go further. Returns their left edge.
     */
    private fun layerChips(c: Canvas, right: Float, cy: Float, h: Float, t: NowPlaying.Thing): Float {
        val w = h * 0.86f
        val gap = h * 0.08f
        val left = right - (w * 2 + gap)
        val rad = if (SheetStyle.board) h * 0.16f else h / 2
        for (i in 0..1) {
            val up = i == 0
            val id = if (up) "lyup" else "lydn"
            val can = NowPlaying.canPull(t, up)
            val x = left + i * (w + gap)
            val r = RectF(x, cy - h / 2, x + w, cy + h / 2)
            p.color = if (can && id == pressed) SheetStyle.mix(Palette.card(), Palette.text(), 0.14f) else SheetStyle.mix(Palette.bg(), Palette.text(), 0.09f)
            c.drawRoundRect(r, rad, rad, p)
            Icons.draw(c, if (up) "up" else "down", r.centerX(), cy, h * 0.5f, if (can) Palette.text() else SheetStyle.mix(Palette.bg(), Palette.text(), 0.3f))
            chips += Chip(id, r)
        }
        return left
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        NowPlaying.fit(this)
    }

    override fun onDraw(c: Canvas) {
        chips.clear()
        val g = NowPlaying.preview ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val s = h / 1080f
        c.drawColor(Palette.bg())
        // Tools above
        val ch = 76 * s
        val by = 62 * s
        var x = 30 * s
        x = chip(c, "bg", x, by, ch, if (!NowPlaying.gameBg) "Black" else if (NowPlaying.customBg.isNotEmpty()) "My picture" else "Game background", "wall") + 16 * s
        x = chip(c, "add", x, by, ch, "Add", "plus") + 16 * s
        var rx = w - 30 * s
        rx = chip(c, "done", rx, by, ch, "Done", null, on = true, right = true) - 16 * s
        rx = chip(c, "reset", rx, by, ch, "Reset", null, right = true) - 16 * s
        val forGame = NowPlaying.editFor
        // A game's own: Default puts it back on the default
        if (forGame != null) rx = chip(c, "default", rx, by, ch, "Default", null, right = true) - 16 * s
        // What you're changing: the default (every game without its own), or this game's own
        tp.typeface = SheetStyle.face(2); tp.textSize = 27 * s
        val what = SheetStyle.label(if (forGame == null) "Default · all games" else forGame.title + " only")
        if (rx - x > 70 * s) {
            tp.color = if (forGame == null) Palette.subText() else LauncherState.accent
            Ui.textCentered(c, Ui.ellipsize(what, tp, rx - x), (x + rx) / 2, by, tp)
        }
        // The screen (as it will look, smaller)
        val k = min((w - 80 * s) / NowPlaying.W, (h - 124 * s - 150 * s) / NowPlaying.H)
        val sw = NowPlaying.W * k
        val sh = NowPlaying.H * k
        stage.set((w - sw) / 2, 124 * s, (w + sw) / 2, 124 * s + sh)
        p.color = SheetStyle.mix(Palette.bg(), Palette.text(), 0.15f)
        c.drawRoundRect(stage.left - 5 * s, stage.top - 5 * s, stage.right + 5 * s, stage.bottom + 5 * s, 26 * s, 26 * s, p)
        c.save()
        val clip = Path(); clip.addRoundRect(stage, 22 * s, 22 * s, Path.Direction.CW); c.clipPath(clip)
        boxes.clear()
        keys.clear()
        Art.noting = keys
        try { NowPlaying.draw(c, stage, g, edit = true, boxes = boxes) } finally { Art.noting = null }
        c.restore()
        removeCallbacks(frame)
        if (NowPlaying.batteryMoving(g, edit = true)) postDelayed(frame, 28)
        // Tools below: the one you picked
        val ty = stage.bottom + (h - stage.bottom) / 2
        val sel = NowPlaying.sel
        val thing = NowPlaying.things.firstOrNull { it.id == sel }
        tp.typeface = SheetStyle.face(2)
        when {
            sel == "bg" -> {
                var r = w - 30 * s
                r = chip(c, "bgreset", r, ty, ch, "Reset", null, right = true) - 12 * s
                r = chip(c, "whole", r, ty, ch, "Whole / fill", null, right = true) - 12 * s
                r = chip(c, "zin", r, ty, ch, "+", null, right = true) - 12 * s
                r = chip(c, "zout", r, ty, ch, "−", null, right = true)
                picked(c, "Background", "Drag · pinch: zoom · twist: turn · L R zoom · L2 R2 turn · X whole / fill", r - 22 * s, ty, s)
            }
            thing != null -> {
                var r = w - 30 * s
                r = chip(c, "rm", r, ty, ch, "Remove", "trash", red = true, right = true) - 12 * s
                r = chip(c, "normal", r, ty, ch, "Normal", null, right = true)
                r = layerChips(c, r - 12 * s, ty, ch, thing)
                if (thing.kind == "text") r = chip(c, "edtext", r - 12 * s, ty, ch, "Edit text", "text", right = true)
                if (thing.kind == "pic") r = chip(c, "chpic", r - 12 * s, ty, ch, "Change picture", "plus", right = true)
                if (thing.kind == "clock") {
                    r = chip(c, "clstyle", r - 12 * s, ty, ch, "Style", null, right = true)
                    r = chip(c, "clfont", r - 12 * s, ty, ch, "Font", null, right = true)
                    r = chip(c, "clsee", r - 12 * s, ty, ch, "Transparency", null, right = true)
                }
                picked(c, NowPlaying.label(thing.kind),
                    when (thing.kind) {
                        "clock" -> "Drag · pinch: size · twist: turn · START: style, font, transparency"
                        "ach" -> "Only on games with achievements · tap it while you play: all of them · L R size · L2 R2 turn · X normal"
                        else -> "Drag · pinch: size · twist: turn · L R size · L2 R2 turn · X normal"
                    }, r - 22 * s, ty, s)
            }
            else -> {
                tp.typeface = SheetStyle.face(1); tp.textSize = 27 * s; tp.color = Palette.subText()
                val msg = if (!NowPlaying.gameBg && NowPlaying.things.none { NowPlaying.shownInEditor(it) }) "Black, nothing on it. + Add puts pictures and widgets on it."
                          else "Tap something to change it · drag it, pinch it, twist it"
                // The controller: START has everything in the tool bar, Y is Done
                val hints = listOf("START" to "More", "Y" to "Done")
                val hw = SheetStyle.hintsWidth(hints, 26 * s, tp)
                SheetStyle.hints(c, hints, w - 30 * s, ty, 26 * s, tp, p)
                tp.typeface = SheetStyle.face(1); tp.textSize = 27 * s; tp.color = Palette.subText()
                Ui.textLeft(c, Ui.ellipsize(msg, tp, max(0f, w - 60 * s - hw - 24 * s)), 30 * s, ty, tp)
            }
        }
    }

    /** What's picked ([title]) and, smaller under it, how to change it: left of [right]. */
    private fun picked(c: Canvas, title: String, how: String, right: Float, ty: Float, s: Float) {
        val room = max(0f, right - 30 * s)
        tp.typeface = SheetStyle.face(2); tp.textSize = 32 * s; tp.color = Palette.text()
        Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(title), tp, room), 30 * s, ty - 19 * s, tp)
        tp.typeface = SheetStyle.face(1); tp.textSize = 24 * s; tp.color = Palette.subText()
        Ui.textLeft(c, Ui.ellipsize(how, tp, room), 30 * s, ty + 21 * s, tp)
    }

    private fun chipAt(x: Float, y: Float) = chips.lastOrNull { it.r.contains(x, y) }?.id

    /** Screen px → the layout's own px (see [NowPlaying.W]). */
    private fun toLayout(x: Float, y: Float): Pair<Float, Float> {
        val k = stage.width() / NowPlaying.W
        return (x - stage.left) / k to (y - stage.top) / k
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // (Done with a button while a finger still moves something: the rest of that touch changes nothing)
        if (!NowPlaying.editing) { pressed = null; dragId = null; pinching = false; return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pinching = false
                trackId = e.getPointerId(0)
                pressed = chipAt(e.x, e.y)
                dragId = null
                if (pressed == null && stage.contains(e.x, e.y)) {
                    val (lx, ly) = toLayout(e.x, e.y)
                    val hit = NowPlaying.things.lastOrNull { t -> boxes[t.id]?.let { b -> NowPlaying.onThing(t, b, lx, ly) } == true }
                    NowPlaying.carry = false
                    when {
                        hit != null -> { NowPlaying.sel = hit.id; dragId = hit.id; grab(hit, lx, ly) }
                        NowPlaying.gameBg -> { NowPlaying.sel = "bg"; dragId = "bg" }
                        else -> NowPlaying.sel = null
                    }
                }
                lastX = e.x; lastY = e.y
                invalidate()
            }
            // A second finger on what the first one picked: pinch and twist it
            MotionEvent.ACTION_POINTER_DOWN -> if (dragId != null) { startPinch(e, -1); invalidate() }
            MotionEvent.ACTION_MOVE -> {
                val id = dragId
                if (id != null && pinching) pinch(e)
                else if (id != null) {
                    val i = e.findPointerIndex(trackId)
                    if (i >= 0) { drag(id, e.getX(i), e.getY(i)); lastX = e.getX(i); lastY = e.getY(i) }
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> if (dragId != null) {
                val up = e.actionIndex
                if (e.pointerCount - 1 >= 2) startPinch(e, up)       // still two fingers: they go on from here
                else {
                    // One finger left: it drags from where it is
                    pinching = false
                    val i = if (up == 0) 1 else 0
                    trackId = e.getPointerId(i)
                    lastX = e.getX(i); lastY = e.getY(i)
                    NowPlaying.things.firstOrNull { it.id == dragId }?.let { t -> val (lx, ly) = toLayout(lastX, lastY); grab(t, lx, ly) }
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val b = pressed
                pressed = null; dragId = null; pinching = false
                if (b != null && b == chipAt(e.x, e.y)) tap(b)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; dragId = null; pinching = false; invalidate() }
        }
        return true
    }

    /** One finger on [t] at ([lx], [ly]): it keeps its place under the finger. */
    private fun grab(t: NowPlaying.Thing, lx: Float, ly: Float) {
        grabX = t.x - lx / NowPlaying.W * 100f
        grabY = t.y - ly / NowPlaying.H * 100f
    }

    /** One finger moved to ([x], [y]): what it picked ([id]) follows. */
    private fun drag(id: String, x: Float, y: Float) {
        if (id == "bg") {
            val k = stage.width() / NowPlaying.W
            NowPlaying.dragBg((x - lastX) / k, (y - lastY) / k)
            return
        }
        val t = NowPlaying.things.firstOrNull { it.id == id } ?: return
        val (lx, ly) = toLayout(x, y)
        var nx = (lx / NowPlaying.W * 100f + grabX).coerceIn(2f, 98f)
        if (abs(nx - 50f) < 1.5f) nx = 50f     // snaps to the middle
        t.x = nx
        t.y = (ly / NowPlaying.H * 100f + grabY).coerceIn(2f, 98f)
    }

    /** Two fingers (not [skip], the one lifting) from here on. */
    private fun startPinch(e: MotionEvent, skip: Int) {
        val idx = (0 until e.pointerCount).filter { it != skip }
        if (idx.size < 2) return
        pA = e.getPointerId(idx[0]); pB = e.getPointerId(idx[1])
        val x1 = e.getX(idx[0]); val y1 = e.getY(idx[0]); val x2 = e.getX(idx[1]); val y2 = e.getY(idx[1])
        pSpan = hypot(x2 - x1, y2 - y1)
        pAngle = Math.toDegrees(atan2(y2 - y1, x2 - x1).toDouble()).toFloat()
        pMidX = (x1 + x2) / 2; pMidY = (y1 + y2) / 2
        pRot = if (dragId == "bg") NowPlaying.bgR else NowPlaying.things.firstOrNull { it.id == dragId }?.rot ?: 0f
        pinching = true
        NowPlaying.carry = false
    }

    /** The two fingers moved: what they hold is sized, turned and moved with them. */
    private fun pinch(e: MotionEvent) {
        val a = e.findPointerIndex(pA); val b = e.findPointerIndex(pB)
        if (a < 0 || b < 0) return
        val x1 = e.getX(a); val y1 = e.getY(a); val x2 = e.getX(b); val y2 = e.getY(b)
        val span = hypot(x2 - x1, y2 - y1)
        val angle = Math.toDegrees(atan2(y2 - y1, x2 - x1).toDouble()).toFloat()
        val midX = (x1 + x2) / 2; val midY = (y1 + y2) / 2
        // Fingers almost on each other: no size or turn from that (it jumps), only where they are
        val k = if (pSpan >= 24f && span >= 24f) span / pSpan else 1f
        var d = if (pSpan >= 24f && span >= 24f) angle - pAngle else 0f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        pRot += d
        val sk = stage.width() / NowPlaying.W
        val (lx, ly) = toLayout(pMidX, pMidY)
        val ddx = (midX - pMidX) / sk; val ddy = (midY - pMidY) / sk
        val id = dragId
        if (id == "bg") NowPlaying.pinchBg(lx, ly, ddx, ddy, k, pRot)
        else NowPlaying.things.firstOrNull { it.id == id }?.let { NowPlaying.pinchThing(it, lx, ly, ddx, ddy, k, pRot) }
        pSpan = span; pAngle = angle; pMidX = midX; pMidY = midY
    }

    private fun tap(id: String) {
        val np = NowPlaying
        val t = np.things.firstOrNull { it.id == np.sel }
        when {
            id == "done" -> { np.closeEditor(context); return }
            id == "reset" -> { np.reset(); Sounds.ok(); Notes.show(context, "Back to black, nothing on it") }
            id == "default" -> { np.useDefault(); Sounds.ok(); Notes.show(context, "Back to the default · Done keeps it") }
            id == "bg" -> { backgroundMenu(); return }
            id == "add" -> { addMenu(); return }
            id == "rm" && t != null -> { np.remove(t.id); Sounds.ok() }
            id == "normal" && t != null -> { np.normalThing(t); Sounds.ok() }
            id == "lyup" && t != null -> pullThing(t, up = true)
            id == "lydn" && t != null -> pullThing(t, up = false)
            id == "edtext" && t != null -> editText(t)
            id == "chpic" && t != null && t.kind == "pic" -> { pickPicture(t); return }
            id == "clstyle" && t != null && t.kind == "clock" -> { clockStyleMenu(t); return }
            id == "clfont" && t != null && t.kind == "clock" -> { clockFontMenu(t); return }
            id == "clsee" && t != null && t.kind == "clock" -> { clockSeeDialog(t); return }
            id == "zin" -> np.zoomBy(1.15f)
            id == "zout" -> np.zoomBy(1f / 1.15f)
            id == "whole" -> np.wholeOrFill()
            id == "bgreset" -> np.resetBg()
        }
        invalidate()
    }

    /**
     * Pull [t] up (in front of the next thing it covers) or down (behind the next one that covers it). Only things that
     * really overlap it on the screen count, so each tap shows a change (a box not drawn yet counts as overlapping).
     */
    private fun pullThing(t: NowPlaying.Thing, up: Boolean) {
        val can = NowPlaying.canPull(t, up)
        val mine = boxes[t.id]?.let { NowPlaying.turnedBounds(t, it) }
        val msg = NowPlaying.moveLayer(t, up) { other ->
            val theirs = boxes[other.id]?.let { NowPlaying.turnedBounds(other, it) }
            // (one that isn't on the screen at all – the Achievements, signed out – never counts)
            NowPlaying.shownInEditor(other) && (mine == null || theirs == null || RectF.intersects(mine, theirs))
        }
        if (can) Sounds.ok() else Sounds.move()          // (the soft one: it was at the end already)
        if (msg.isNotEmpty()) Notes.show(context, msg)
    }

    private fun backgroundMenu() {
        Sounds.ok()
        val np = NowPlaying
        val mine = np.gameBg && np.customBg.isNotEmpty()
        val game = np.gameBg && !mine
        val who = np.editFor?.let { it.title + " only" } ?: "all games"
        val list = listOf(
            (if (!np.gameBg) "✓  " else "     ") + "Black" to { np.chooseBlack(); invalidate() },
            (if (game) "✓  " else "     ") + "The game's background" to { np.chooseGameBackground(); invalidate() },
            (if (mine) "✓  " else "     ") + (if (mine) "My picture: choose another…" else "My own picture…") to { pickOwnPicture() },
        )
        Menus.host?.show("Background · $who", list, at = if (mine) 2 else if (game) 1 else 0)
    }

    /** A picture from your files becomes the background: of every game (the default), or of this game only. */
    private fun pickOwnPicture() {
        val host = context as? ImagePicking
        if (host == null) { Notes.show(context, "No file picker here"); return }
        host.pickImage { uri ->
            NpPictures.save(context, uri) { name ->
                when {
                    name == null -> Notes.show(context, "Couldn't use that picture")
                    NowPlaying.useOwnPicture(name) -> { Sounds.ok(); invalidate() }
                }
            }
        }
    }

    /** START: everything in the tool bar, for the controller (Background, Add, Default, Reset, Done). */
    private fun toolsMenu() {
        Sounds.ok()
        val np = NowPlaying
        val list = ArrayList<Pair<String, () -> Unit>>()
        // A Clock picked: its style and font
        np.things.firstOrNull { it.id == np.sel && it.kind == "clock" }?.let { clock ->
            val (s, f) = np.clockLook(clock)
            list += "Clock style: " + ClockLooks.name(s) + "  ›" to { clockStyleMenu(clock) }
            list += "Clock font: " + ClockFonts.name(f) + "  ›" to { clockFontMenu(clock) }
            list += "Clock transparency: " + np.clockSee(clock) + " %  ›" to { clockSeeDialog(clock) }
        }
        // Anything picked: which one is in front (the buttons ▲ ▼ in the tool bar)
        val one = np.things.firstOrNull { it.id == np.sel }
        if (one != null) {
            if (one.kind == "text") list += "Edit text…" to { tap("edtext") }
            if (one.kind == "pic") list += "Change picture…" to { tap("chpic") }
            if (np.canPull(one, true)) list += "Pull up  (in front)" to { pullThing(one, up = true); invalidate() }
            if (np.canPull(one, false)) list += "Pull down  (behind)" to { pullThing(one, up = false); invalidate() }
            list += "Remove " + np.label(one.kind).lowercase() to { tap("rm") }
        }
        if (np.sel == "bg") list += "Reset the background's place and size" to { tap("bgreset") }
        list += "Background: " + (if (!np.gameBg) "black" else if (np.customBg.isNotEmpty()) "my picture" else "the game's") + "  ›" to { backgroundMenu() }
        list += "Add  ›" to { addMenu() }
        if (np.editFor != null) list += "Default (back to the default)" to { tap("default") }
        list += "Reset (black, nothing on it)" to { tap("reset") }
        list += "Done" to { np.closeEditor(context) }
        Menus.host?.show("Now playing", list)
    }

    /** Pick Clock [t]'s style: Plain (as before), Match the top screen, 1–20 (as the Clock widget's). */
    private fun clockStyleMenu(t: NowPlaying.Thing) {
        Sounds.ok()
        val now = NowPlaying.clockLook(t).first
        val codes = listOf(ClockLooks.PLAIN, ClockLooks.MATCH) + ClockLooks.Style.entries.map { it.code }
        val list = codes.map { code ->
            val name = ClockLooks.name(code) + if (code == ClockLooks.MATCH) "  (now ${ClockLooks.forTop(LauncherState.topStyle).label})" else ""
            (if (code == now) "$name  ✓" else name) to {
                NowPlaying.setClockLook(t, style = code)
                Notes.show(context, "Clock: " + ClockLooks.name(code))
                invalidate()
            }
        }
        Menus.host?.show("Clock style", list, codes.indexOf(now).coerceAtLeast(0))
    }

    /** Pick Clock [t]'s font (A = the style's own); each row is written in its font. */
    private fun clockFontMenu(t: NowPlaying.Thing) {
        Sounds.ok()
        val now = NowPlaying.clockLook(t).second
        val fonts = ClockFonts.all
        val list = fonts.map { f ->
            val name = "${f.letter} · ${f.label}"
            (if (f.code == now) "$name  ✓" else name) to {
                NowPlaying.setClockLook(t, font = f.code)
                Notes.show(context, "Clock font: $name")
                invalidate()
            }
        }
        Menus.host?.show("Clock font", list, fonts.indexOfFirst { it.code == now }.coerceAtLeast(0), fonts.map { ClockFonts.face(it.code) })
    }

    /**
     * A slider for Clock [t]'s background transparency, as the Clock widget has it: 0 % (solid) to 100 % (only its text;
     * D-pad ◀ ▶: 10 % at a time). The screen changes behind it as you slide.
     */
    private fun clockSeeDialog(t: NowPlaying.Thing) {
        Sounds.ok()
        val b = Dialogs.builder(context)
        val ctx = b.context             // (with the window's own colors)
        val label = android.widget.TextView(ctx).apply {
            textSize = 22f
            gravity = android.view.Gravity.CENTER
            setTextColor(Palette.text())
        }
        fun show(v: Int) { label.text = when (v) { 0 -> "0 %  (solid)"; 100 -> "100 %  (only its text)"; else -> "$v %" } }
        val bar = android.widget.SeekBar(ctx).apply {
            max = 100
            progress = NowPlaying.clockSee(t)
            keyProgressIncrement = 10
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    NowPlaying.setClockLook(t, see = p); show(p); this@NowPlayingEditView.invalidate()
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        show(bar.progress)
        val dp = ctx.resources.displayMetrics.density
        val box = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(label)
            addView(bar)
        }
        val d = b
            .setTitle("Clock: background transparency")
            .setView(box)
            .setPositiveButton("Done", null)
            .setNeutralButton("Solid (0 %)") { _, _ -> bar.progress = 0 }
            .create()
        d.window?.setDimAmount(0f)                    // the clock changes behind it as you slide
        Dialogs.show(d)
        bar.requestFocus()
    }

    private fun addMenu() {
        Sounds.ok()
        // (Achievements: only signed in to RetroAchievements)
        val list = NowPlaying.KINDS.filter { it != "pic" && (it != "ach" || Ra.signedIn) }.map { k ->
            val on = k != "text" && NowPlaying.things.any { it.kind == k }
            (if (on) "✓  " else "     ") + NowPlaying.label(k) to {
                NowPlaying.add(k)?.let { msg -> Notes.show(context, msg) }
                invalidate()
            }
        }.toMutableList()
        // First in the list: a picture you downloaded (or any image in your files), as many as you like up to MAX_PICS
        val pics = NowPlaying.things.count { it.kind == "pic" }
        list.add(0, "     My picture…  ($pics / ${NowPlaying.MAX_PICS})" to { pickPicture(null) })
        Menus.host?.show("Add to the screen (✓ = on it already)", list)
    }

    /**
     * An image from your files (Downloads too) goes on the screen: as a new picture, or, with [change], in place of
     * what that picture shows. It is moved, sized and turned like the rest.
     */
    private fun pickPicture(change: NowPlaying.Thing?) {
        if (change == null && NowPlaying.things.count { it.kind == "pic" } >= NowPlaying.MAX_PICS) {
            Notes.show(context, "Up to ${NowPlaying.MAX_PICS} pictures")
            return
        }
        val host = context as? ImagePicking
        if (host == null) { Notes.show(context, "No file picker here"); return }
        host.pickImage { uri ->
            NpPictures.save(context, uri) { name ->
                if (name == null) { Notes.show(context, "Couldn't use that picture"); return@save }
                val msg = if (change != null) { NowPlaying.changePicture(change, name); null } else NowPlaying.addPicture(name)
                if (msg != null) Notes.show(context, msg) else Sounds.ok()
                invalidate()
            }
        }
    }

    private fun editText(t: NowPlaying.Thing) {
        Picker.textDialog(context, "Text", t.text, "Done", maxLen = 40) { t.text = it; invalidate() }
    }

    /** Every button while it's open. */
    fun key(keyCode: Int, first: Boolean): Boolean {
        val np = NowPlaying
        val list = np.things.filter { np.shownInEditor(it) }.map { it.id } + if (np.gameBg) listOf("bg") else emptyList()
        val t = np.things.firstOrNull { it.id == np.sel }
        val dir = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0
            KeyEvent.KEYCODE_DPAD_UP -> 0 to -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1
            else -> null
        }
        if (dir != null) {
            when {
                np.carry && np.sel == "bg" -> np.dragBg(dir.first * 40f, dir.second * 40f)     // (the way you press, like the others)
                np.carry && t != null -> { t.x = (t.x + dir.first * 2f).coerceIn(2f, 98f); t.y = (t.y + dir.second * 2f).coerceIn(2f, 98f) }
                list.isNotEmpty() -> {
                    val i = list.indexOf(np.sel)
                    np.sel = list[if (i < 0) 0 else (i + (if (dir.first + dir.second > 0) 1 else -1) + list.size) % list.size]
                    Sounds.move()
                }
            }
            invalidate()
            return true
        }
        if (!first) return true
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (np.sel != null) { np.carry = !np.carry; Sounds.ok() } else if (list.isNotEmpty()) { np.sel = list[0]; Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_X -> when {
                t != null -> { np.normalThing(t); Sounds.ok() }
                np.sel == "bg" -> { np.wholeOrFill(); Sounds.ok() }
            }
            KeyEvent.KEYCODE_BUTTON_L1 -> when { np.sel == "bg" -> np.zoomBy(1f / 1.12f); t != null -> np.sizeThing(t, 1f / 1.12f) }
            KeyEvent.KEYCODE_BUTTON_R1 -> when { np.sel == "bg" -> np.zoomBy(1.12f); t != null -> np.sizeThing(t, 1.12f) }
            KeyEvent.KEYCODE_BUTTON_L2 -> when { np.sel == "bg" -> np.turnBg(-15f); t != null -> np.turnThing(t, -15f) }
            KeyEvent.KEYCODE_BUTTON_R2 -> when { np.sel == "bg" -> np.turnBg(15f); t != null -> np.turnThing(t, 15f) }
            KeyEvent.KEYCODE_BUTTON_SELECT -> addMenu()
            KeyEvent.KEYCODE_BUTTON_START -> toolsMenu()
            KeyEvent.KEYCODE_BUTTON_Y -> np.closeEditor(context)
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (np.carry) { np.carry = false; Sounds.move() } else np.closeEditor(context)
        }
        invalidate()
        return true
    }
}
