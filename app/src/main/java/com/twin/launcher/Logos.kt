package com.twin.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The game's logo (Y → Pictures → Logo) where a top-screen style shows it instead of the game's name: Showcase, Card,
 * Glass card, Galaxy, Underwater, Treasure map, Metro map, Kawaii pastel, Paper cut-out. A game without one shows its name, and so does every
 * game with Settings → Game logo on the top screen off.
 * An edge in the logo's own shape (a sticker's, a paper cut-out's) is the logo's shape drawn around it, never blurred.
 */
object Logos {
    /** The game's saved logo, or null (logos off, a folder, an app, a game without one, or not loaded yet). */
    fun of(item: Item?): Bitmap? = if (!LauncherState.showLogo) null else (item as? GameItem)?.game?.let { Art.saved(it, ArtKind.LOGO) }

    /** The size of [bmp] fitted into [maxW] × [maxH], its shape kept. */
    fun fit(bmp: Bitmap, maxW: Float, maxH: Float): Pair<Float, Float> {
        val s = min(maxW / bmp.width, maxH / bmp.height).coerceAtLeast(0f)
        return bmp.width * s to bmp.height * s
    }

    /** How much of a logo is nearly white, and how much nearly black (0 … 1; what's see-through doesn't count). */
    private val tones = java.util.WeakHashMap<Bitmap, FloatArray>()
    private fun tone(bmp: Bitmap): FloatArray = tones.getOrPut(bmp) {
        val n = 32
        val px = IntArray(n * n)
        try { Bitmap.createScaledBitmap(bmp, n, n, true).getPixels(px, 0, n, 0, 0, n, n) } catch (_: Exception) { }
        var all = 0f; var white = 0f; var black = 0f
        for (v in px) {
            val a = (v ushr 24) / 255f
            if (a < 0.1f) continue
            all += a
            val l = light(v)
            if (l > 0.8f) white += a else if (l < 0.25f) black += a
        }
        if (all <= 0f) floatArrayOf(0f, 0f) else floatArrayOf(white / all, black / all)
    }
    /** A white logo (many are): it can't be read on something white. */
    fun pale(bmp: Bitmap) = tone(bmp)[0] > 0.4f
    /** A black one: it can't be read on something dark. */
    fun dark(bmp: Bitmap) = tone(bmp)[1] > 0.7f
    /** How light [color] looks, 0 (black) … 1 (white). */
    fun light(color: Int): Float =
        ((color shr 16 and 0xFF) * 0.299f + (color shr 8 and 0xFF) * 0.587f + (color and 0xFF) * 0.114f) / 255f

    /** For [draw]: a thin line ([width] px) round a white logo on a light [color], or a black one on a dark one. Else nothing. */
    fun edgeOn(bmp: Bitmap, color: Int, width: Float): List<Pair<Int, Float>> = when {
        light(color) > 0.6f -> if (pale(bmp)) listOf(0xFF101014.toInt() to width) else emptyList()
        light(color) < 0.4f -> if (dark(bmp)) listOf(0xFFF2F3F6.toInt() to width) else emptyList()
        else -> emptyList()
    }

    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val filters = HashMap<Int, ColorFilter>()
    private val r = RectF()
    private val layer = RectF()

    /**
     * Draws [bmp] into [dst], at [alpha] (0 … 255). Around it, [edges]: its own shape in a color, this many px out,
     * outermost first (color, width, color, width …). Under all of it, [shadow] (0: none): its shape this many px out
     * ([shadowW]), moved by [sx], [sy]. Colors may be see-through: each is drawn whole, then laid on at its own alpha.
     * [filter] colors the logo itself (not its edges).
     */
    fun draw(c: Canvas, bmp: Bitmap, dst: RectF, alpha: Int = 255, edges: List<Pair<Int, Float>> = emptyList(),
             shadow: Int = 0, shadowW: Float = 0f, sx: Float = 0f, sy: Float = 0f, filter: ColorFilter? = null) {
        val a = alpha.coerceIn(0, 255)
        if (a == 0) return
        val out = max(edges.maxOfOrNull { it.second } ?: 0f, shadowW) + max(kotlin.math.abs(sx), kotlin.math.abs(sy)) + 2f
        layer.set(dst.left - out, dst.top - out, dst.right + out, dst.bottom + out)
        // Fading in (or out): the whole of it at once, so where the edges overlap it doesn't show darker
        val faded = a < 255 && (edges.isNotEmpty() || shadow != 0)
        if (faded) c.saveLayerAlpha(layer, a)
        if (shadow != 0) shape(c, bmp, dst, shadow, shadowW, sx, sy)
        for ((color, width) in edges) shape(c, bmp, dst, color, width, 0f, 0f)
        img.alpha = if (faded) 255 else a
        img.colorFilter = filter
        c.drawBitmap(bmp, null, dst, img)
        img.colorFilter = null
        img.alpha = 255
        if (faded) c.restore()
    }

    /** The logo's shape in [color], [width] px out all round, moved by [dx], [dy]. */
    private fun shape(c: Canvas, bmp: Bitmap, dst: RectF, color: Int, width: Float, dx: Float, dy: Float) {
        val see = (color ushr 24) < 255
        if (see) c.saveLayerAlpha(layer, color ushr 24)
        shape.colorFilter = filters.getOrPut(color or (0xFF shl 24)) { PorterDuffColorFilter(color or (0xFF shl 24), PorterDuff.Mode.SRC_IN) }
        if (width <= 0f) {
            r.set(dst); r.offset(dx, dy); c.drawBitmap(bmp, null, r, shape)
        } else {
            // Out to [width] in 16 directions, and halfway in 8: a solid edge, no gaps
            for ((n, k) in RINGS) for (i in 0 until n) {
                val t = 2.0 * Math.PI * i / n
                r.set(dst)
                r.offset(dx + (cos(t) * width * k).toFloat(), dy + (sin(t) * width * k).toFloat())
                c.drawBitmap(bmp, null, r, shape)
            }
        }
        shape.colorFilter = null
        if (see) c.restore()
    }
    private val RINGS = listOf(16 to 1f, 8 to 0.5f)
}
