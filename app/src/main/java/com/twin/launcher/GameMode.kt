package com.twin.launcher

import android.content.ComponentCallbacks2
import android.os.Handler
import android.os.Looper
import android.os.Process

/**
 * A game or app is on the top screen, however it was started (from Twin, from Recents, a PC game from inside its own
 * app …): Twin makes itself as small as it can. Twin's bottom screen can still be on show then, so Android keeps Twin at
 * full priority and never asks for its memory: Twin has to let go by itself. The rules are here; the caches only know
 * how to let go.
 *
 * A second after the cover everything that isn't on one of Twin's screens goes (on both, if both are covered), and only
 * about what the bottom screen shows is kept from then on (see [Art.touchKept]). The same again when what's down there is
 * covered, or was used and left alone. With the screen off nothing counts as covered (see [LauncherState.onTopHidden]).
 * Main thread only.
 */
object GameMode {
    /** Something is on the top screen, and Twin is small. */
    @Volatile var on = false; private set

    /** Once the covered screen is really hidden. */
    private const val LET_GO_MS = 1000L
    /** The bottom screen was used and is left alone this long: small again. */
    private const val IDLE_MS = 30_000L
    private const val FRAME_MS = 600L
    private const val STATUS_MS = 250L

    private val main = Handler(Looper.getMainLooper())
    private val letGoRun = Runnable { letGo() }
    private val idleRun = Runnable {
        FreeGrid.stopEditing()                  // (left in Edit mode: it's saved, like Done; its tiles move all the time)
        LauncherState.refreshUi()               // (the grid keeps only the page you see again)
        letGoSoon()
    }
    /** The battery, Wi-Fi …: only while something of Twin's shows them (see [SysStatus.listen]). */
    private val statusRun = Runnable {
        SysStatus.listen(when {
            !on -> SysStatus.Listen.ALL
            NowPlaying.wantsBattery -> SysStatus.Listen.BATTERY
            else -> SysStatus.Listen.NOTHING
        })
    }
    /** One frame on the bottom screen: the graphics chip's copies of the pictures that went can go with it. */
    private val frameRun = Runnable { BottomActivity.current()?.window?.decorView?.invalidate() }

    /** Twin's top screen got covered (or Twin was started again behind a game). */
    fun covered() {
        if (!on) {
            on = true
            Art.stopPrefetch()
            FreeGrid.stopEditing()              // (it's saved, like Done; its tiles would move all through the game)
            RomWatcher.sleep()
            LauncherState.refreshUi()           // the bottom grid keeps only the page you see
        }
        changed()
    }

    /** Twin's top screen is back. */
    fun uncovered() {
        if (!on) return
        on = false
        main.removeCallbacks(letGoRun)
        main.removeCallbacks(idleRun)
        main.removeCallbacks(frameRun)
        Art.touchKept()                         // (room for more pictures again)
        if (!NowPlaying.editing) NpPictures.keepOnly(emptySet())      // (only shown while a game plays)
        RomWatcher.wake()
        main.removeCallbacks(statusRun)
        main.postDelayed(statusRun, STATUS_MS)  // (the home screen first)
        LauncherState.refreshUi()
    }

    /** One of Twin's screens got covered: what it showed can go. */
    fun changed() { shows = -1; look() }

    /** The bottom screen was put together again: if it shows something else now (your games, Now playing …), the rest goes. */
    fun look() {
        if (!on) return
        main.removeCallbacks(statusRun)
        statusRun.run()
        val s = if (NowPlaying.editing) 3 else if (NowPlaying.black) 2 else if (NowPlaying.showing) 1 else 0
        if (s == shows) return
        shows = s
        letGoSoon()
    }
    /** What the bottom screen showed at the last [look] (-1: look again). */
    private var shows = -1

    /** The bottom screen is being used while a game or app is up there. */
    fun used() {
        if (!on) return
        main.removeCallbacks(idleRun)
        main.postDelayed(idleRun, IDLE_MS)
    }

    /**
     * Runs [task] on this background thread (reading a picture …): at low priority while a game or app is up there (or
     * [always]), so the game gets the CPU first. Else as it was: they're the pictures you're looking at.
     */
    fun gentle(always: Boolean = false, task: () -> Unit) {
        if (!on && !always) { task(); return }
        lowPriority()
        try { task() } finally {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT) } catch (_: Throwable) { }
        }
    }

    /** Android is short of memory, or Twin is hidden. */
    fun trim(level: Int) {
        Art.trim(level)
        NpPictures.trim(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) Ra.dropPictures()
        // (just hidden, the screen went off …: half is enough then, so Twin is there at once when it's back)
        @Suppress("DEPRECATION")
        if (on || (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)) letGo()
    }

    private fun letGoSoon() {
        main.removeCallbacks(letGoRun)
        main.postDelayed(letGoRun, LET_GO_MS)
    }

    /**
     * Everything that isn't on one of Twin's screens right now goes. What is stays, so nothing blinks: your games and
     * the dock on the bottom screen, or what Now playing shows. The rest loads again when it's shown.
     */
    private fun letGo() {
        val games = Art.dropHidden()                       // (your games are on a screen: the dock is with them)
        val shown = Art.shownKeys()
        Art.keepOnly(shown)
        AppIcons.keep(shown, if (games) LauncherState.dockApps() else emptyList())
        if (!games) { FolderIcons.clear(); Wallpapers.release() }
        if (PreviewView.shown == null) Backgrounds.clear()
        NpPictures.keepOnly(NowPlaying.pictures())
        if (Menus.sheet?.isShown != true && NowPlayingView.current?.achList?.isShown != true) Ra.dropPictures()       // (achievement badges)
        OptionsView.host?.dropHidden()                     // (Settings' pictures of the looks)
        // The memory really goes back now (Twin is idle while you play, so it might not for a long time)
        try {
            Thread({
                lowPriority()
                Runtime.getRuntime().gc()
                main.removeCallbacks(frameRun)
                main.postDelayed(frameRun, FRAME_MS)
            }, "twin-gc").start()
        } catch (_: Throwable) { }
    }
}
