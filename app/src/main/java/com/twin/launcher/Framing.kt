package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min

/**
 * Which part of a picture shows in a frame on the top screen.
 *
 * A background picture is very wide (about 3 : 1); a frame on the top screen is about 3 : 2, so
 * only its middle used to show and the important part could be cut off. Now each game can keep
 * its own framing: where the frame looks (moved with the D-pad / by dragging) and how close
 * (zoom out down to the whole picture, the empty sides filled with a soft blur of it).
 * Settings → Look & sound → "Pictures in frames" sets the start for every game: fill the frame, or whole.
 *
 * Each game's framing is kept in the database (see [Db]) and read from memory while drawing.
 * Only that one start setting ("picWhole") stays in SharedPreferences with the other settings.
 */
object Framing {
    /**
     * [fx], [fy]: the point of the picture in the middle of the frame (0 … 1).
     * [zoom]: 1 = the picture just fills the frame; smaller shows more of it (down to all of it); bigger = closer.
     */
    class Frame(val fx: Float, val fy: Float, val zoom: Float)

    private val CENTER = Frame(0.5f, 0.5f, 1f)
    private val WHOLE = Frame(0.5f, 0.5f, 0f)          // 0 → as far out as it goes: the whole picture
    const val MAX_ZOOM = 3f

    private var prefs: SharedPreferences? = null
    private val frames = HashMap<String, Frame>()
    private val boxFirst = HashSet<String>()
    private var loaded = false

    /** Every game starts with the whole picture (true) or the frame filled (false). */
    var whole = false
        set(v) { field = v; prefs?.edit()?.putBoolean("picWhole", v)?.apply() }

    fun init(ctx: Context, p: SharedPreferences) {
        if (loaded) return
        loaded = true
        whole = p.getBoolean("picWhole", false)     // (before prefs is set: reading it must not write it back)
        prefs = p
        Db.init(ctx)
        try { movePrefsToDb(p) } catch (_: Throwable) { }   // if this fails, the old data stays and is tried again next start
        try {
            frames.putAll(Db.loadFrames())
            boxFirst.addAll(Db.loadBoxFirst())
        } catch (_: Throwable) { }
    }

    /** Older versions kept framing in SharedPreferences ("frame:<path>" = "x,y,zoom", "picBox:<path>" = true): move it once. */
    private fun movePrefsToDb(p: SharedPreferences) {
        val all = p.all
        val old = all.keys.filter { it.startsWith("frame:") || it.startsWith("picBox:") }
        if (old.isEmpty()) return
        val found = HashMap<String, Frame>()
        val box = ArrayList<String>()
        for ((k, v) in all) {
            if (k.startsWith("frame:") && v is String) {
                val n = v.split(',').mapNotNull { it.toFloatOrNull() }
                if (n.size == 3) found[k.removePrefix("frame:")] = Frame(n[0], n[1], n[2])
            } else if (k.startsWith("picBox:") && v == true) box += k.removePrefix("picBox:")
        }
        Db.importFraming(found, box)               // if this fails, the old data stays where it was
        val e = p.edit()
        for (k in old) e.remove(k)
        e.apply()
    }

    private fun key(g: Game) = g.path

    /** The top screen redraws when the picture moves (lighter than a full style change). */
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private fun moved() = listeners.forEach { it() }

    fun hasOwn(g: Game) = frames.containsKey(key(g))

    // ---------------------------------------------------------------- which picture

    /** This game shows its box art in the frame instead of its background picture. */
    fun usesBox(g: Game) = key(g) in boxFirst

    /** The top screen styles that show the background picture in a frame (where the box art can go instead). */
    private val FRAMED = setOf(LauncherState.TopStyle.BOARD, LauncherState.TopStyle.MAP, LauncherState.TopStyle.PAPER,
        LauncherState.TopStyle.SECRET, LauncherState.TopStyle.METRO, LauncherState.TopStyle.KAWAII, LauncherState.TopStyle.POSTCARD,
        LauncherState.TopStyle.TERMINAL, LauncherState.TopStyle.VHS)

    /**
     * Choosing background or box art changes something: the top style in use frames the picture, and the
     * game has both a background and a box art (or a square picture / your own image). Already on box art: always.
     */
    fun boxChoiceUseful(g: Game): Boolean {
        if (usesBox(g)) return true
        if (LauncherState.topStyle !in FRAMED) return false
        // (the options redraw often: the files are looked at again only after a moment)
        val now = android.os.SystemClock.uptimeMillis()
        if (bothKey != key(g) || now - bothAt > 1500) {
            bothKey = key(g)
            bothAt = now
            both = Art.has(g, ArtKind.HERO) && (Art.has(g, ArtKind.BOX) || Art.has(g, ArtKind.SQUARE) || Art.hasLocal(g))
        }
        return both
    }
    private var bothKey: String? = null
    private var bothAt = 0L
    private var both = false

    fun setUsesBox(g: Game, box: Boolean) {
        if (box) boxFirst += key(g) else boxFirst -= key(g)
        Db.setBoxFirst(key(g), box)
        LauncherState.refreshUi()
    }

    // ---------------------------------------------------------------- moving it (live on the top screen)

    /** The game whose picture you're moving right now (null = not moving one). */
    var editing: Game? = null; private set
    /** The wallpaper you're moving right now (null = none, see [Wallpapers]). */
    var editingWall: Wallpapers.Screen? = null; private set
    /** Moving a picture: a game's, or a wallpaper. */
    val active: Boolean get() = editing != null || editingWall != null
    private var live = CENTER
    private var before: Frame? = null

    fun start(g: Game) {
        editingWall = null
        editing = g
        before = frames[key(g)]
        live = before ?: if (whole) WHOLE else CENTER
        LauncherState.refreshUi()
    }

    /** Move / zoom the wallpaper, right on its screen (drag, pinch, or the controller like a game's picture). */
    fun startWall(s: Wallpapers.Screen) {
        editing = null
        editingWall = s
        before = frames[Wallpapers.frameKey(s)]
        live = before ?: plainWall(s)
        geo = null
        LauncherState.refreshUi()
    }

    /** Move what the frame shows by a step (−1 / +1): left / right, up / down. */
    fun nudge(dx: Int, dy: Int) {
        val step = 0.04f / max(1f, live.zoom)
        val f = keepIn(live)
        live = keepIn(Frame((f.fx + dx * step).coerceIn(0f, 1f), (f.fy + dy * step).coerceIn(0f, 1f), f.zoom))
        moved()
    }

    /** Drag: [dx], [dy] as parts of the frame's width / height (finger right = picture moves right). */
    fun drag(dx: Float, dy: Float) {
        val z = max(0.35f, live.zoom)
        val f = keepIn(live)
        live = keepIn(Frame((f.fx - dx / (2.2f * z)).coerceIn(0f, 1f), (f.fy - dy / (1.2f * z)).coerceIn(0f, 1f), live.zoom))
        moved()
    }

    /**
     * Drag right on the picture itself (a wallpaper behind the games): it follows the finger.
     * [dx], [dy] in pixels; [bmp] is drawn in [r].
     */
    fun dragOn(dx: Float, dy: Float, bmp: Bitmap, r: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || r.isEmpty) return
        geo = floatArrayOf(bw, bh, r.width(), r.height())
        val f = keepIn(live)
        val s = scaleFor(bw, bh, r.width(), r.height(), f)
        // Finger right → the picture moves right: the point in the middle is further left in it
        live = keepIn(Frame((f.fx - dx / (s * bw)).coerceIn(0f, 1f), (f.fy - dy / (s * bh)).coerceIn(0f, 1f), f.zoom))
        moved()
    }

    fun zoomBy(k: Float) {
        // Below 1 the drawing stops at "whole" by itself; keep the number near that so zooming back in is quick
        // (a wallpaper: exactly from where it's whole, so every step shows)
        val lo = geo?.takeIf { editingWall != null && it.all { v -> v > 0f } }
            ?.let { g -> val a = g[2] / g[0]; val b = g[3] / g[1]; min(a, b) / max(a, b) } ?: 0.3f
        val z = (max(live.zoom, lo) * k).coerceIn(lo, MAX_ZOOM)
        live = keepIn(Frame(live.fx, live.fy, if (z < lo * 1.03f) 0f else z))
        moved()
    }

    /** Whole picture ↔ fill the frame. */
    fun toggleWhole() {
        live = keepIn(if (live.zoom < 1f) Frame(live.fx, live.fy, 1f) else Frame(0.5f, 0.5f, 0f))
        moved()
    }

    fun resetLive() {
        live = editingWall?.let { plainWall(it) } ?: if (whole) WHOLE else CENTER
        moved()
    }

    fun save() {
        val w = editingWall
        val g = editing
        val k = when {
            w != null -> Wallpapers.frameKey(w)
            g != null -> key(g)
            else -> return
        }
        val f = live
        val plain = if (w != null) plainWall(w) else if (whole) WHOLE else CENTER
        if (f.fx == plain.fx && f.fy == plain.fy && f.zoom == plain.zoom) {
            frames -= k; Db.removeFrame(k)
        } else {
            frames[k] = f
            Db.putFrame(k, f)
        }
        if (w != null) Wallpapers.touched()
        editing = null
        editingWall = null
        LauncherState.refreshUi()
    }

    fun cancel() {
        editing = null
        editingWall = null
        LauncherState.refreshUi()
    }

    // ---------------------------------------------------------------- wallpapers

    /** Where a wallpaper starts: filling the screen, from the middle. */
    @Suppress("UNUSED_PARAMETER")
    private fun plainWall(s: Wallpapers.Screen) = CENTER

    private fun wallFrame(s: Wallpapers.Screen): Frame =
        if (editingWall == s) live else frames[Wallpapers.frameKey(s)] ?: plainWall(s)

    /** A new wallpaper, or none: its old framing goes. */
    fun forgetWall(s: Wallpapers.Screen) {
        val k = Wallpapers.frameKey(s)
        if (frames.remove(k) != null) Db.removeFrame(k)
    }

    /** The last drawing of the wallpaper being moved: picture width, height; frame width, height. */
    private var geo: FloatArray? = null

    private fun scaleFor(bw: Float, bh: Float, rw: Float, rh: Float, f: Frame?): Float {
        val cover = max(rw / bw, rh / bh)
        val fit = min(rw / bw, rh / bh)
        return if (f == null) cover else max(fit, cover * f.zoom).coerceAtMost(cover * MAX_ZOOM)
    }

    /**
     * A wallpaper's middle stays where the picture's edge would meet the frame's edge: no presses or
     * drags that do nothing (games keep the old way).
     */
    private fun keepIn(f: Frame): Frame {
        if (editingWall == null) return f
        val g = geo ?: return f
        val s = scaleFor(g[0], g[1], g[2], g[3], f)
        val hx = g[2] / s / g[0] / 2       // half of what the frame shows, as a part of the picture
        val hy = g[3] / s / g[1] / 2
        val fx = if (hx >= 0.5f) 0.5f else f.fx.coerceIn(hx, 1f - hx)
        val fy = if (hy >= 0.5f) 0.5f else f.fy.coerceIn(hy, 1f - hy)
        return if (fx == f.fx && fy == f.fy) f else Frame(fx, fy, f.zoom)
    }

    fun forget(g: Game) {
        frames -= key(g)
        Db.removeFrame(key(g))
        LauncherState.refreshUi()
    }

    // ---------------------------------------------------------------- drawing

    private val r2 = RectF()
    private val washPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veil = Paint()

    private fun frameFor(g: Game?): Frame? = when {
        g == null -> null
        g.path == editing?.path -> live
        else -> frames[key(g)] ?: if (whole) WHOLE else null
    }

    /**
     * Draws [bmp] in [r] the way [g]'s frame says (or filling it, from the middle). Parts of the
     * frame the picture doesn't reach (zoomed out) get a soft blur of the same picture.
     */
    fun draw(c: Canvas, bmp: Bitmap, r: RectF, g: Game?, paint: Paint) {
        // The wallpaper has its own frame
        val wall = Wallpapers.Screen.entries.firstOrNull { bmp === Wallpapers.loaded(it) }
        val f = if (wall != null) wallFrame(wall) else frameFor(g)
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || r.isEmpty) return
        if (wall != null && wall == editingWall) geo = floatArrayOf(bw, bh, r.width(), r.height())
        val cover = max(r.width() / bw, r.height() / bh)
        val fit = min(r.width() / bw, r.height() / bh)
        val s = if (f == null) cover else max(fit, cover * f.zoom).coerceAtMost(cover * MAX_ZOOM)
        val vw = r.width() / s          // what the frame sees, in picture pixels
        val vh = r.height() / s
        val fx = f?.fx ?: 0.5f
        val fy = f?.fy ?: 0.5f
        val cx = if (vw >= bw) bw / 2 else (fx * bw).coerceIn(vw / 2, bw - vw / 2)
        val cy = if (vh >= bh) bh / 2 else (fy * bh).coerceIn(vh / 2, bh - vh / 2)
        val left = r.centerX() - cx * s
        val top = r.centerY() - cy * s
        r2.set(left, top, left + bw * s, top + bh * s)
        c.save()
        c.clipRect(r)
        if (r2.left > r.left + 0.5f || r2.top > r.top + 0.5f || r2.right < r.right - 0.5f || r2.bottom < r.bottom - 0.5f) {
            // Zoomed out: a soft blur of the picture behind it, so the frame never has empty bars
            val wash = Art.wash(bmp)
            val ws = max(r.width() / wash.width, r.height() / wash.height)
            val ww = wash.width * ws
            val wh = wash.height * ws
            washPaint.alpha = paint.alpha
            c.drawBitmap(wash, null, RectF(r.centerX() - ww / 2, r.centerY() - wh / 2, r.centerX() + ww / 2, r.centerY() + wh / 2), washPaint)
            veil.color = 0x33000000
            c.drawRect(r, veil)
        }
        c.drawBitmap(bmp, null, r2, paint)
        c.restore()
    }
}
