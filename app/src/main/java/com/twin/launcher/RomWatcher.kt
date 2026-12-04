package com.twin.launcher

import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Watches your game folders. When a file is added, moved or removed there, Twin is told once
 * (a few seconds after the last change) and looks again in the background. Best effort: Android
 * doesn't always report changes made from a computer; Settings → Rescan games always works.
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
    private var observers: List<FileObserver> = emptyList()
    private var signature = ""
    private var onChange: (() -> Unit)? = null
    private val fire = Runnable { onChange?.invoke() }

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
        stop()
        signature = sig
        val mask = FileObserver.CREATE or FileObserver.MOVED_TO or FileObserver.DELETE or
            FileObserver.MOVED_FROM or FileObserver.CLOSE_WRITE
        observers = dirs.map { d ->
            object : FileObserver(d, mask) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == null || path.startsWith(".")) return
                    if (!relevant(path) && !File(d, path).isDirectory) return
                    main.removeCallbacks(fire)
                    main.postDelayed(fire, QUIET_MS)
                }
            }
        }.onEach { try { it.startWatching() } catch (_: Throwable) { } }
    }

    fun stop() {
        main.removeCallbacks(fire)
        observers.forEach { try { it.stopWatching() } catch (_: Throwable) { } }
        observers = emptyList()
        signature = ""
    }
}
