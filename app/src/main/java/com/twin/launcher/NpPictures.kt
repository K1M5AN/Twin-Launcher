package com.twin.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Pictures of yours (from your files): the Now playing background (instead of the game's own), or pictures placed on the screen.
 *
 * Each one is saved once as its own file; a layout only keeps the file's name (see [NowPlaying.Layout.custom], and a
 * "pic" [NowPlaying.Thing]'s text).
 * Chosen in the default layout it shows for every game, chosen in a game's own layout only for that game.
 * A picture that no layout uses any more is deleted by [tidy].
 */
object NpPictures {
    /** Kept no bigger than this on the longest side (the screen is 1240 × 1080). */
    private const val SAVE_PX = 1920
    /** A fresh file is never tidied away for this long (it may be about to be used). */
    private const val FRESH_MS = 60_000L
    /** The background and every picture on the screen (up to [NowPlaying.MAX_PICS]) must fit at once, or they would reload again and again. */
    private val cache = android.util.LruCache<String, Bitmap>(NowPlaying.MAX_PICS + 3)
    /** Names that could not be read (the file is gone). Used on the main thread only. */
    private val gone = HashSet<String>()
    /** Names being read now. Used on the main thread only. */
    private val pending = HashSet<String>()
    /** (Low priority: these are read while a game is starting up.) */
    private val pool = Executors.newSingleThreadExecutor { r -> Thread({ lowPriority(); r.run() }, "twin-np-pictures") }
    private val main = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.filesDir, "np_pictures")
    /** (Only the file's name counts: a name from a save can't point anywhere else.) */
    private fun file(ctx: Context, name: String) = File(dir(ctx), File(name).name)

    /** The picture, or null (still loading: the screens redraw when it's ready; or it's gone, see [isGone]). Main thread. */
    fun get(name: String): Bitmap? {
        cache.get(name)?.let { return it }
        if (name in gone || !pending.add(name)) return null
        val ctx = try { LauncherState.appContext } catch (_: Exception) { pending.remove(name); return null }
        pool.execute {
            val bmp = try { file(ctx, name).takeIf { it.isFile }?.let { decodeSized(it, SAVE_PX) } } catch (_: Throwable) { null }
            main.post {
                pending.remove(name)
                if (bmp != null) cache.put(name, bmp) else gone.add(name)
                LauncherState.refreshUi()
            }
        }
        return null
    }

    /**
     * Android is short of memory (a game may need it): keep only as many as one screen shows; Twin hidden: none
     * (read again when Now playing shows). Main thread.
     */
    fun trim(level: Int) {
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.evictAll()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(NowPlaying.MAX_PICS + 1)
        }
    }

    /** Only these stay in memory (what Now playing shows, see [GameMode]). Main thread. */
    fun keepOnly(names: Set<String>) { for (k in cache.snapshot().keys) if (k !in names) cache.remove(k) }

    /** The file can't be read (deleted, or the layout came from another device): the game's own background shows instead. */
    fun isGone(name: String) = name in gone

    /**
     * A picture from your files: copied (smaller, if it's big) and given a name. [done] gets the name on the main
     * thread, or null if it couldn't be used.
     */
    fun save(ctx: Context, uri: Uri, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        pool.execute {
            val made: Pair<String, Bitmap>? = try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception()
                write(app, bytes)
            } catch (_: Throwable) { null }
            main.post {
                made?.let { (name, bmp) -> cache.put(name, bmp); gone.remove(name) }
                done(made?.first)
            }
        }
    }

    /** Writes the picture ([bytes]) into its own new file. Off the main thread. */
    private fun write(app: Context, bytes: ByteArray): Pair<String, Bitmap> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) throw Exception()
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= SAVE_PX) sample *= 2
        val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw Exception()
        val scale = SAVE_PX.toFloat() / max(full.width, full.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true) else full
        val d = dir(app)
        d.mkdirs()
        val name = "np-" + System.currentTimeMillis().toString(36) + ".img"
        // Written next to it first, then swapped in: a half-written file is never read
        val tmp = File(d, "$name.tmp")
        // Compress pictures (Settings → Box art) off: the file exactly as it came
        if (!Art.compress) tmp.writeBytes(bytes)
        else if (!tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }) throw Exception()   // (the phone is full)
        val dest = File(d, name)
        if (!tmp.renameTo(dest)) { dest.delete(); if (!tmp.renameTo(dest)) throw Exception() }
        return name to bmp
    }

    /** Deletes every picture whose name isn't in [keep] (but not the ones just saved). */
    fun tidy(keep: Set<String>) {
        val ctx = try { LauncherState.appContext } catch (_: Exception) { return }
        for (key in cache.snapshot().keys) if (key !in keep) cache.remove(key)
        val old = System.currentTimeMillis() - FRESH_MS
        pool.execute {
            try {
                dir(ctx).listFiles()?.forEach { f -> if (f.name !in keep && f.lastModified() < old) f.delete() }
            } catch (_: Throwable) { }
        }
    }
}
