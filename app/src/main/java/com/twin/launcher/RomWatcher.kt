package com.twin.launcher

import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Watches your game folders. When a file is added, moved or removed there, Twin is told once
 * (a few seconds after the last change) and looks again in the background. Best effort: Android
 * doesn't always report changes made from a computer; Settings → Rescan games always works.
 *
 * While a game or app is up there nothing is watched ([sleep]): an emulator writes in these folders, and each time
 * Twin would wake up for it. Back in Twin ([wake]) the folders whose games changed meanwhile are found by their time.
 */
object RomWatcher {
    private const val MAX_DIRS = 250     // inotify watches are cheap, but keep it sane
    private const val MAX_DEPTH = 3      // same depth the scan itself goes
    private const val QUIET_MS = 5000L

    /** File types that can be games (or list games: .cue / .m3u / .gdi). Save files, states, caches, logs: not. */
    private val gameExts: Set<String> by lazy {
        Systems.all.flatMapTo(HashSet<String>()) { it.exts } + setOf("cue", "m3u", "gdi")
    }

    /** A folder (no dot in the name) or a game file. An emulator writing .sav / .state / .log next to a ROM is not news. */
    private fun relevant(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        return dot < 0 || name.substring(dot + 1).lowercase() in gameExts
    }

    private val main = Handler(Looper.getMainLooper())
    private var signature = ""
    private var onChange: (() -> Unit)? = null
    private val fire = Runnable { onChange?.invoke() }

    /** One watched folder: its time, and what games and folders were in it (0: not looked at yet). */
    private class Watched(val dir: File) { var time = 0L; var names = 0; var observer: FileObserver? = null }
    /** The watched folders (only [worker] uses it). */
    private var list: List<Watched> = emptyList()
    /** Starts and stops the watches, at low priority (there can be hundreds). It ends by itself when there's nothing to do. */
    private val worker = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({ lowPriority(); r.run() }, "twin-watch")
    }.apply { allowCoreThreadTimeOut(true) }
    @Volatile private var asleep = false
    /** Something changed that nobody was told about yet. */
    @Volatile private var missed = false
    /** Android's mark on an event about a folder, not a file (IN_ISDIR). */
    private const val IS_FOLDER = 0x40000000

    /** The game folders and the folders inside them to watch. Call off the main thread: it lists folders. */
    fun dirsOf(roots: List<File>): List<File> {
        val out = ArrayList<File>()
        val queue = ArrayDeque<Pair<File, Int>>()
        roots.forEach { if (it.isDirectory) queue.add(it to 0) }
        val seen = HashSet<String>()
        while (queue.isNotEmpty() && out.size < MAX_DIRS) {
            val (d, depth) = queue.removeFirst()
            if (!seen.add(d.path)) continue
            out.add(d)
            if (depth >= MAX_DEPTH) continue
            val kids = d.listFiles() ?: continue
            for (k in kids) {
                val n = k.name.lowercase()
                if (k.isDirectory && !k.name.startsWith(".") && n !in Library.SKIP_DIRS && n != "android") queue.add(k to depth + 1)
            }
        }
        return out
    }

    /** Start watching [dirs] (main thread). Does nothing if it is already watching exactly these. */
    fun start(dirs: List<File>, change: () -> Unit) {
        onChange = change
        val sig = dirs.joinToString("|") { it.path }
        if (sig == signature) return
        main.removeCallbacks(fire)
        signature = sig
        worker.execute {
            watch(false)
            list = dirs.map { Watched(it) }
            if (!asleep) watch(true)
            list.forEach { changed(it) }
        }
    }

    /** An SD card came (back): the watches on it are gone, so the next [start] makes them all again. (Main thread.) */
    fun forget() { signature = "" }

    /** A game or app is up there: nothing is watched. (Main thread, like [wake].) */
    fun sleep() {
        if (asleep) return
        asleep = true
        if (main.hasCallbacks(fire)) { main.removeCallbacks(fire); missed = true }      // told when you're back
        worker.execute { if (asleep) { list.forEach { changed(it) }; watch(false) } }
    }

    /** Twin is back: watching again. If games changed meanwhile Twin is told, a few seconds from now (you may start another game). */
    fun wake() {
        if (!asleep) return
        asleep = false
        worker.execute {
            if (asleep) return@execute
            watch(true)
            for (w in list) if (changed(w)) missed = true
            if (missed) main.post { if (!asleep) { missed = false; tellSoon() } }
        }
    }

    private fun tellSoon() {
        main.removeCallbacks(fire)
        main.postDelayed(fire, QUIET_MS)
    }

    private fun watch(on: Boolean) {
        for (w in list) try {
            if (on && w.observer == null) w.observer = Observer(w.dir).also { it.startWatching() }
            else if (!on) { w.observer?.stopWatching(); w.observer = null }
        } catch (_: Throwable) { }
    }

    private class Observer(d: File) : FileObserver(d, CREATE or MOVED_TO or DELETE or MOVED_FROM or CLOSE_WRITE) {
        override fun onEvent(event: Int, path: String?) {
            if (path == null || path.startsWith(".")) return
            if (event and IS_FOLDER == 0 && !relevant(path)) return
            if (asleep) missed = true else tellSoon()
        }
    }

    /**
     * The games and folders in [w] aren't the ones from the last look (only looked at if its time changed: a new save
     * file changes that too, but isn't news). A folder that isn't there right now (an SD card …) is no change.
     */
    private fun changed(w: Watched): Boolean {
        val t = w.dir.lastModified()
        if (t == 0L || t == w.time) return false
        val names = w.dir.list() ?: return false
        var h = 1
        // (a new folder can have a dot in its name: "Dr. Mario")
        for (n in names) if (!n.startsWith(".") && (relevant(n) || File(w.dir, n).isDirectory)) h += n.hashCode() * 31 + 7
        val news = w.time != 0L && h != w.names
        w.time = t
        w.names = h
        return news
    }
}
