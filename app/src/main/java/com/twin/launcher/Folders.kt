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
 * Your own pictures for system folder tiles (Y on a folder → Change icon).
 * Kept inside the app (small square-ish pictures, up to 512 px).
 */
object FolderIcons {
    private const val MAX_PX = 512
    private val cache = HashMap<String, Bitmap>()
    private val missing = HashSet<String>()
    private val pending = HashSet<String>()
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.filesDir, "folder_icons")
    private fun file(ctx: Context, id: String) = File(dir(ctx), "$id.webp")

    fun has(id: String): Boolean = try { file(LauncherState.appContext, id).isFile } catch (_: Exception) { false }

    /** Let go of the pictures in memory (a game was started); they load again when they're shown. Main thread. */
    fun clear() { cache.clear() }

    /** Look without your own picture: the platform picture (default) or the first 4 game covers. */
    enum class Style { PLATFORM, COVERS }

    private fun prefs() = LauncherState.appContext.getSharedPreferences("folder_icons", Context.MODE_PRIVATE)

    fun style(id: String): Style = try {
        if (prefs().getString("style:$id", null) == "covers") Style.COVERS else Style.PLATFORM
    } catch (_: Exception) { Style.PLATFORM }

    /** Use the platform picture or the covers (and forget your own picture). */
    fun setStyle(id: String, st: Style) {
        try { prefs().edit().putString("style:$id", if (st == Style.COVERS) "covers" else "platform").apply() } catch (_: Exception) { }
        remove(id)
    }

    /** The custom icon, or null (none, or still loading: the screens redraw when it's ready). */
    fun get(id: String): Bitmap? {
        cache[id]?.let { return it }
        if (id in missing || !pending.add(id)) return null
        val ctx = try { LauncherState.appContext } catch (_: Exception) { pending.remove(id); return null }
        pool.execute {
            val bmp = try { file(ctx, id).takeIf { it.isFile }?.let { decodeSized(it, MAX_PX) } } catch (_: Throwable) { null }
            main.post {
                pending.remove(id)
                if (bmp != null) cache[id] = bmp else missing.add(id)
                if (bmp != null) LauncherState.refreshUi()
            }
        }
        return null
    }

    /** Use a picture you picked as the folder's icon. */
    fun save(ctx: Context, id: String, uri: Uri) {
        val app = ctx.applicationContext
        pool.execute {
            val ok = try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception()
                saveBytes(id, bytes)
            } catch (_: Throwable) { false }
            if (!ok) main.post { Notes.show(app, "Couldn't use that picture") }
        }
    }

    /** Save picture bytes (a file, or a SteamGridDB download) as the folder's icon. Call off the main thread. */
    fun saveBytes(id: String, bytes: ByteArray): Boolean = try {
        val app = LauncherState.appContext
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= MAX_PX) sample *= 2
        val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw Exception()
        val scale = MAX_PX.toFloat() / max(full.width, full.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true) else full
        dir(app).mkdirs()
        // Compress pictures (Settings → Box art) off: the file exactly as it came
        writePicture(file(app, id), bmp, bytes)
        main.post { cache[id] = bmp; missing.remove(id); LauncherState.refreshUi() }
        true
    } catch (_: Throwable) { false }

    /** Forget your own picture (back to the platform picture or covers). */
    fun remove(id: String) {
        try { file(LauncherState.appContext, id).delete() } catch (_: Exception) { }
        cache.remove(id)
        missing.add(id)
        LauncherState.refreshUi()
    }
}

/**
 * Top-screen background pictures for things that aren't games: system folders and apps
 * (games use their SteamGridDB / own "background" art). Y → Top screen background.
 */
object Backgrounds {
    private const val SAVE_PX = 1920
    private val cache = android.util.LruCache<String, Bitmap>(4)
    private val missing = HashSet<String>()
    private val pending = HashSet<String>()
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.filesDir, "backgrounds")
    private fun file(ctx: Context, key: String): File {
        val safe = key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        return File(dir(ctx), "$safe-${Integer.toHexString(key.hashCode())}.webp")
    }

    fun has(key: String): Boolean = try { file(LauncherState.appContext, key).isFile } catch (_: Exception) { false }

    /** Let go of the pictures in memory (a game was started); they load again when they're shown. Main thread. */
    fun clear() { cache.evictAll() }

    /** The picture, or null (none yet, or still loading: the screens redraw when it's ready). */
    fun get(key: String): Bitmap? {
        cache.get(key)?.let { return it }
        if (key in missing || !pending.add(key)) return null
        val ctx = try { LauncherState.appContext } catch (_: Exception) { pending.remove(key); return null }
        pool.execute {
            val bmp = try { file(ctx, key).takeIf { it.isFile }?.let { decodeSized(it, SAVE_PX) } } catch (_: Throwable) { null }
            main.post {
                pending.remove(key)
                if (bmp != null) { cache.put(key, bmp); LauncherState.refreshUi() } else missing.add(key)
            }
        }
        return null
    }

    /** A picture from your files. */
    fun save(ctx: Context, key: String, uri: Uri) {
        val app = ctx.applicationContext
        pool.execute {
            val ok = try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception()
                saveBytes(key, bytes)
            } catch (_: Throwable) { false }
            if (!ok) main.post { Notes.show(app, "Couldn't use that picture") }
        }
    }

    /** Save picture bytes (a file, or a SteamGridDB download). Call off the main thread. */
    fun saveBytes(key: String, bytes: ByteArray): Boolean = try {
        val app = LauncherState.appContext
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= SAVE_PX) sample *= 2
        val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw Exception()
        val scale = SAVE_PX.toFloat() / max(full.width, full.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true) else full
        dir(app).mkdirs()
        // Compress pictures (Settings → Box art) off: the file exactly as it came
        writePicture(file(app, key), bmp, bytes)
        main.post { cache.put(key, bmp); missing.remove(key); Art.dropWash(key); LauncherState.refreshUi() }
        true
    } catch (_: Throwable) { false }

    fun remove(key: String) {
        try { file(LauncherState.appContext, key).delete() } catch (_: Exception) { }
        cache.remove(key)
        missing.add(key)
        Art.dropWash(key)
        LauncherState.refreshUi()
    }
}

/**
 * Saves a picture as [to]: [bmp], or [bytes] as they came (Compress pictures off). Written next to it first, then
 * swapped in: if it can't be written (the phone is full), this throws and the picture you had stays.
 */
private fun writePicture(to: File, bmp: Bitmap, bytes: ByteArray) {
    val tmp = File(to.path + ".tmp")
    try {
        if (!Art.compress) tmp.writeBytes(bytes)
        else if (!tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }) throw Exception()
        if (!tmp.renameTo(to)) throw Exception()
    } finally {
        tmp.delete()        // (gone already when it was swapped in)
    }
}

/**
 * A saved picture, no bigger than [maxPx] on its longest side (an original kept as downloaded can be huge,
 * see Settings → Box art → Compress pictures).
 */
internal fun decodeSized(f: java.io.File, maxPx: Int): android.graphics.Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth <= 0 || o.outHeight <= 0) return null
    var sample = 1
    while (kotlin.math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val scale = maxPx.toFloat() / kotlin.math.max(bmp.width, bmp.height)
    if (scale >= 1f) return bmp
    return android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
}
