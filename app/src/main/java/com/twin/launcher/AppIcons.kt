package com.twin.launcher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * App icons, made when they're first shown and kept for the ones shown lately (about 80), instead of every app's
 * icon all the time. A new one is made off the screen's thread (four at a time); it shows a moment later (the
 * screens that drew without it are drawn again, like pictures). Each one made is also kept as a small file, so
 * the next time it's only read back (much quicker than asking Android to draw it). An updated app gets its new
 * icon (its install folder changes). One that couldn't be made is tried again later (30 s, then longer).
 * Settings' app list uses small ones of its own ([forList]), so a long list doesn't push out the grid's.
 */
object AppIcons {
    private const val PX = 160
    private const val SMALL_PX = 80
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    /** Settings' app list (80 px, about 80 of them). */
    private val small = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    /** Being made (screen's thread only); the list's small ones start with "s:". */
    private val loading = HashSet<String>()
    /** Icons that couldn't be made: when to try again, and how long it waited (it doubles, up to 10 min). */
    private class Fail(val next: Long, val wait: Long)
    private val failed = HashMap<String, Fail>()
    private val main = Handler(Looper.getMainLooper())
    /** Four workers; they end by themselves when there's nothing to do. */
    private val worker = ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    /** Makes one icon at [px] (its own file, else Android). Swapped in tests. */
    internal var loader: (AppEntry, Int) -> Bitmap? = { app, px -> load(app, px) }

    private fun key(app: AppEntry) = app.key + "@" + app.src

    /** The app's icon, or null while it's being made (the screen is drawn again when it's there). */
    fun get(app: AppEntry): Bitmap? {
        val k = key(app)
        Art.noting?.add(Art.ICON + k)
        cache.get(k)?.let { return it }
        request(app, k, false)
        return null
    }

    /** A small icon for Settings' app list: the big one if it's there, else one of its own (null while it's made). */
    fun forList(app: AppEntry): Bitmap? {
        val k = key(app)
        cache.get(k)?.let { return it }
        small.get(k)?.let { return it }
        request(app, k, true)
        return null
    }

    private fun request(app: AppEntry, k: String, toSmall: Boolean) {
        // Couldn't be made a moment ago: not until it's time to try again (and no redrawing for it meanwhile)
        failed[k]?.let { if (SystemClock.uptimeMillis() < it.next) return }
        Art.missed = true                // whoever drew without it draws again when it comes
        val id = if (toSmall) "s:$k" else k
        if (!loading.add(id)) return
        worker.execute {
            var bmp: Bitmap? = null
            GameMode.gentle { bmp = try { loader(app, if (toSmall) SMALL_PX else PX) } catch (_: Throwable) { null } }
            main.post {
                loading.remove(id)
                if (bmp != null) {
                    failed.remove(k)
                    if (!toSmall) Art.touchKept()        // the icons the screens still show stay
                    (if (toSmall) small else cache).put(k, bmp)
                } else {
                    val w = failed[k]?.let { minOf(it.wait * 2, 600_000L) } ?: 30_000L
                    failed[k] = Fail(SystemClock.uptimeMillis() + w, w)
                }
                Art.iconArrived()
            }
        }
    }

    /**
     * Read back from its file, else drawn by Android (and kept as a file for next time). On a worker. An app whose
     * install folder isn't known gets no file (an update couldn't be told apart).
     */
    private fun load(app: AppEntry, px: Int): Bitmap? {
        val ctx = LauncherState.appContext
        val f = if (app.src.isNotEmpty()) fileFor(ctx, key(app)) else null
        if (f != null && f.isFile) {
            val o = BitmapFactory.Options().apply { inSampleSize = PX / px }
            try { BitmapFactory.decodeFile(f.path, o) } catch (_: Throwable) { null }?.let { return it }
        }
        val pm = ctx.packageManager
        val d = try { pm.getActivityIcon(ComponentName(app.pkg, app.cls)) } catch (_: Exception) { pm.getApplicationIcon(app.pkg) }
        val b = render(d)
        if (f != null) try {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp" + Thread.currentThread().id)
            val written = tmp.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!written || !tmp.renameTo(f)) tmp.delete()
        } catch (_: Throwable) { }
        return if (px == PX) b else Bitmap.createScaledBitmap(b, px, px, true)
    }

    /**
     * What icons are drawn with (their shape, the screen's density, their size, the system's build: an Android
     * update can bring new icons for its own apps): files kept from another one aren't used.
     */
    private val look: String by lazy {
        val r = android.content.res.Resources.getSystem()
        val mask = try {
            r.getIdentifier("config_icon_mask", "string", "android").takeIf { it != 0 }?.let { r.getString(it) }.orEmpty()
        } catch (_: Throwable) { "" }
        mask + "|" + r.displayMetrics.densityDpi + "|" + PX + "|" + android.os.Build.FINGERPRINT
    }

    private fun fileName(k: String): String =
        MessageDigest.getInstance("SHA-1").digest("$k|$look".toByteArray()).joinToString("") { "%02x".format(it) } + ".png"

    private fun fileFor(ctx: Context, k: String) = File(File(ctx.cacheDir, "app_icons"), fileName(k))

    /** After the app list is read: removes the files of apps that are gone or were updated (off the screen's thread). */
    fun keepOnly(apps: List<AppEntry>) {
        try {
            val dir = File(LauncherState.appContext.cacheDir, "app_icons")
            val files = dir.listFiles() ?: return
            val keep = apps.filter { it.shortcut == null && it.src.isNotEmpty() }.mapTo(HashSet()) { fileName(key(it)) }
            val old = System.currentTimeMillis() - 60_000L
            for (f in files) {
                val gone = if (f.name.endsWith(".png")) f.name !in keep else f.lastModified() < old   // a half-written one: once it's old
                if (gone) f.delete()
            }
        } catch (_: Throwable) { }
    }

    fun render(d: Drawable): Bitmap {
        val b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, PX, PX)
        d.draw(Canvas(b))
        return b
    }

    /** A kept screen still shows this one: it counts as used (see [Art.touchKept]). */
    fun touch(k: String) { cache.get(k) }

    /** Memory is short: let them go (they're made again when shown). */
    fun trim() { cache.evictAll(); small.evictAll() }

    /** Only the ones a screen shows ([shown]: noted keys, see [Art.noting]) and the [dock]'s stay (see [GameMode]). */
    fun keep(shown: Set<String>, dock: List<AppEntry>) {
        val docked = dock.mapTo(HashSet()) { key(it) }
        for (k in cache.snapshot().keys) if (k !in docked && Art.ICON + k !in shown) cache.remove(k)
        small.evictAll()
    }
}
