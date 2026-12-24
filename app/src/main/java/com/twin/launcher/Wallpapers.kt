package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Your own wallpaper for the bottom screen (Settings → Look & sound → Wallpaper): one picture,
 * a background from SteamGridDB (any game) or a picture from your files. A new one replaces the old one.
 *
 * It's behind the games instead of the look's own background (every look; the tiles stay the same).
 * It can be turned off (kept) or deleted, and moved / zoomed right on the bottom screen (see [Framing]).
 */
object Wallpapers {
    /** The screen a wallpaper is for. Only the bottom one has one (the top screen shows the games' own pictures). */
    enum class Screen(val id: String, val label: String) { BOTTOM("bottom", "Bottom screen") }

    /** Behind the games: the wallpaper a little darker (lighter in Light), so names stay easy to read. */
    enum class Shade(val label: String, val alpha: Int) {
        NONE("None", 0), LIGHT("Light", 0x40), MEDIUM("Medium", 0x73), STRONG("Strong", 0xA6)
    }

    private class Slot {
        var bmp: Bitmap? = null
        var exists: Boolean? = null     // its file is there (null = not looked yet)
        var loading = false
        var gen = 0                      // +1 on every change: a late load of the older picture is dropped
    }
    private val slots = Screen.entries.associateWith { Slot() }
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var prefs: SharedPreferences? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veil = Paint()

    fun init(p: SharedPreferences) { prefs = p }

    /** +1 whenever what the wallpaper looks like changes. */
    var rev = 0; private set
    internal fun touched() { rev++ }

    private fun dir() = File(LauncherState.appContext.filesDir, "wallpapers")
    private fun file(s: Screen) = File(dir(), "${s.id}.img")

    /** Its framing (moved / zoomed) is kept with the games' (see [Framing]), under this name. */
    fun frameKey(s: Screen) = "wallpaper:${s.id}"

    fun has(s: Screen): Boolean {
        val slot = slots.getValue(s)
        slot.exists?.let { return it }
        val e = try { file(s).isFile } catch (_: Throwable) { return false }     // (not started yet: look again later)
        slot.exists = e
        return e
    }

    fun isOn(s: Screen) = prefs?.getBoolean("wall.${s.id}.on", true) ?: false

    fun setOn(s: Screen, on: Boolean) {
        prefs?.edit()?.putBoolean("wall.${s.id}.on", on)?.apply()
        rev++
        if (!on && Framing.editingWall == s) Framing.cancel()
        LauncherState.refreshUi()
    }

    /** There is one, and it's on. */
    fun shown(s: Screen) = isOn(s) && has(s)

    fun shade(s: Screen): Shade = Shade.entries.getOrNull(prefs?.getInt("wall.${s.id}.shade", 1) ?: 1) ?: Shade.LIGHT

    fun nextShade(s: Screen) {
        val n = Shade.entries[(shade(s).ordinal + 1) % Shade.entries.size]
        prefs?.edit()?.putInt("wall.${s.id}.shade", n.ordinal)?.apply()
        rev++
        LauncherState.refreshUi()
    }

    /** Settings: "On", "Off" or "None". */
    fun summary(s: Screen) = if (!has(s)) "None" else if (isOn(s)) "On" else "Off"

    /** The picture while it's on (null: off, none, or still loading: the screens redraw when it's ready). */
    fun picture(s: Screen): Bitmap? {
        if (!shown(s)) return null
        val slot = slots.getValue(s)
        slot.bmp?.let { return it }
        load(s)
        return null
    }

    /** The picture if it's loaded, on or off (nothing is loaded): [Framing] knows a wallpaper by it. */
    internal fun loaded(s: Screen): Bitmap? = slots.getValue(s).bmp

    private fun load(s: Screen) {
        val slot = slots.getValue(s)
        if (slot.loading) return
        val f = try { file(s) } catch (_: Throwable) { return }
        slot.loading = true
        val gen = slot.gen
        pool.execute {
            val bmp = try { decode(f) } catch (_: Throwable) { null }
            main.post {
                slot.loading = false
                if (slot.gen != gen) return@post
                if (bmp != null) { slot.bmp = bmp; rev++; LauncherState.refreshUi() }
                else slot.exists = false        // unreadable: as if there were none (no loading it again and again)
            }
        }
    }

    /**
     * Size it's kept at: just big enough to fill a 1920×1080 screen (never bigger than it came),
     * and not more than about 4 megapixels (a huge photo would only use memory).
     */
    private fun fitScale(w: Int, h: Int): Float {
        val cover = max(1920f / w, 1080f / h)
        return min(1f, min(cover, sqrt(4_200_000f / (w.toFloat() * h))))
    }

    private fun scaled(w: Int, h: Int, decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        if (w <= 0 || h <= 0) return null
        val s = fitScale(w, h)
        var sample = 1
        while (1f / (sample * 2) >= s) sample *= 2
        val full = decode(BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val tw = max(1, (w * s).roundToInt())
        val th = max(1, (h * s).roundToInt())
        if (full.width <= tw && full.height <= th) return full
        return Bitmap.createScaledBitmap(full, tw, th, true)
    }

    private fun decode(f: File): Bitmap? {
        if (!f.isFile) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return scaled(o.outWidth, o.outHeight) { BitmapFactory.decodeFile(f.path, it) }
    }

    /** Save a new wallpaper (a SteamGridDB download, or a file): it replaces the old one and is turned on. Call off the main thread. */
    fun saveBytes(s: Screen, bytes: ByteArray): Boolean = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        val bmp = scaled(o.outWidth, o.outHeight) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) } ?: throw Exception()
        val d = dir()
        d.mkdirs()
        // Written next to it first, then swapped in: a half-written file is never read
        val tmp = File(d, "${s.id}.tmp")
        // Compress pictures (Settings → Box art) off: the file exactly as it came
        // (compress says false, it doesn't throw, when the phone is full: the one you had stays then)
        if (!Art.compress) tmp.writeBytes(bytes)
        else if (!tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }) throw Exception()
        val dest = file(s)
        if (!tmp.renameTo(dest)) { dest.delete(); if (!tmp.renameTo(dest)) throw Exception() }
        main.post {
            val slot = slots.getValue(s)
            slot.gen++
            slot.bmp = bmp
            slot.exists = true
            rev++
            prefs?.edit()?.putBoolean("wall.${s.id}.on", true)?.apply()
            if (Framing.editingWall == s) Framing.cancel()
            Framing.forgetWall(s)       // a new picture starts in the middle
            LauncherState.refreshUi()
        }
        true
    } catch (_: Throwable) { false }

    /** A picture from your files. */
    fun save(ctx: Context, s: Screen, uri: Uri) {
        val app = ctx.applicationContext
        pool.execute {
            val ok = try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception()
                saveBytes(s, bytes)
            } catch (_: Throwable) { false }
            if (!ok) main.post { Notes.show(app, "Couldn't use that picture") }
        }
    }

    fun delete(s: Screen) {
        val slot = slots.getValue(s)
        slot.gen++
        slot.bmp = null
        slot.exists = false
        rev++
        try { file(s).delete() } catch (_: Throwable) { }
        if (Framing.editingWall == s) Framing.cancel()
        Framing.forgetWall(s)
        LauncherState.refreshUi()
    }

    /**
     * Behind the games: the wallpaper of [s] in [r], moved / zoomed the way you set it, with its shade.
     * False if there's none to draw (off, none, still loading): draw the usual background then.
     */
    fun drawBehind(c: Canvas, r: RectF, s: Screen): Boolean {
        val bmp = picture(s) ?: return false
        veil.color = Palette.bg()
        c.drawRect(r, veil)                 // (under a picture with see-through parts)
        Framing.draw(c, bmp, r, null, paint)
        val a = shade(s).alpha
        if (a > 0) {
            veil.color = (if (LauncherState.uiTone == Tone.LIGHT) 0xFFFFFF else 0x000000) or (a shl 24)
            c.drawRect(r, veil)
        }
        return true
    }

    /** Nothing of Twin's shows it: let go of the picture (read again from its file when it's shown). Main thread. */
    fun release() { for (slot in slots.values) slot.bmp = null }
}
