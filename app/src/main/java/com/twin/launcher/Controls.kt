package com.twin.launcher

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Buttons. Android sends the controller to whichever screen you touched last,
 * so both screens use this same handler.
 */
object Controls {

    /** Moving a picture: D-pad moves, L / R zoom, X whole ↔ fill, SELECT resets, A / Y / START save, B cancels. */
    private fun framingKey(keyCode: Int, first: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { Framing.nudge(-1, 0); Sounds.move() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { Framing.nudge(1, 0); Sounds.move() }
            KeyEvent.KEYCODE_DPAD_UP -> { Framing.nudge(0, -1); Sounds.move() }
            KeyEvent.KEYCODE_DPAD_DOWN -> { Framing.nudge(0, 1); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2 -> { Framing.zoomBy(1f / 1.12f); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2 -> { Framing.zoomBy(1.12f); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { Framing.toggleWhole(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_SELECT -> if (first) { Framing.resetLive(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> if (first) { Framing.save(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) { Framing.cancel(); Sounds.move() }
        }
        return true
    }

    /** Returns true if the key was used. */
    fun onKeyDown(ctx: Context, keyCode: Int, event: KeyEvent): Boolean {
        // The volume (and other buttons that aren't the controller's) stays Android's, whatever is open
        if (event.isSystem && keyCode != KeyEvent.KEYCODE_BACK) return false
        val st = LauncherState
        val first = event.repeatCount == 0
        GameMode.used()
        if (NowPlaying.pill) NowPlaying.activity()      // (your games stay while you use what's open over them)

        // One of Twin's small windows shows (a text box, a slider …), on either screen: it gets every button
        if (Dialogs.key(keyCode, event)) return true
        // Pop-up menu / art picker open: they get every button.
        if (Menus.isOpen) return Menus.handleKey(keyCode, first)
        // Changing the Now playing screen: every button belongs to that
        if (NowPlaying.editing && !st.bottomBusy) NowPlayingEditView.current?.let { return it.key(keyCode, first) }
        // Now playing on the bottom screen: any button shows your games (and does nothing else) – unless your achievements
        // are open over it (its Achievements widget, tapped): they get the buttons (B / Y close them)
        if (NowPlaying.showing) {
            NowPlayingView.current?.achList?.takeIf { it.isOpen }?.let { NowPlaying.activity(); return it.key(keyCode, first) }
            if (first) {
                if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) lastTrigger[0] = SystemClock.uptimeMillis()     // (the same press can also come as a trigger)
                if (keyCode == KeyEvent.KEYCODE_BUTTON_R2) lastTrigger[1] = SystemClock.uptimeMillis()
                NowPlaying.wake()
            }
            return true
        }
        NowPlaying.activity()
        if (Picker.isOpen) return Picker.handleKey(keyCode, first)
        // Moving a game's picture on the top screen (or a wallpaper): every button belongs to that
        if (Framing.active) return framingKey(keyCode, first)
        // Free style, editing the layout: every button belongs to that (A pick up / drop, X size, Y done …)
        if ((FreeGrid.editing || FreeGrid.fedit != null) && !st.optionsOpen) {
            if (FreeGrid.handleKey(ctx, keyCode, first)) return true
        }
        // Scroll / Pages: moving or resizing a widget (or a game among widgets): every button belongs to that
        if (FreeGrid.fcarry != null && !st.optionsOpen) {
            if (FreeGrid.flowButton(keyCode, first)) return true
        }

        // L2 / R2: up to the dock, then app by app (L2 left, R2 right). ▼ goes back to the games.
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L2 || keyCode == KeyEvent.KEYCODE_BUTTON_R2) {
            if (first) triggerPressed(if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) -1 else 1)
            return true
        }

        // "Move grid to bottom" button (top screen, while another app is on the bottom screen)
        if (st.zone == LauncherState.Zone.SCREEN && !st.optionsOpen) {
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                    Sounds.ok()
                    (ctx as? android.app.Activity)?.let { st.reclaimBottom(it) } ?: st.setZone(LauncherState.Zone.GRID)
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    st.setZone(LauncherState.Zone.GRID); Sounds.move()
                }
                KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_X,
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> {
                    st.setZone(LauncherState.Zone.GRID); return onKeyDown(ctx, keyCode, event)
                }
            }
            return true
        }

        // Dock (bottom screen, above the grid)
        if (st.zone != LauncherState.Zone.GRID && !st.optionsOpen) {
            if (dockKey(ctx, keyCode, event, first)) return true
        }

        // Move mode: the D-pad carries the selected tile; A / B / SELECT drop it.
        if (st.moving) {
            val moved = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> st.moveSelectedBy(-1, 0)
                KeyEvent.KEYCODE_DPAD_RIGHT -> st.moveSelectedBy(1, 0)
                KeyEvent.KEYCODE_DPAD_UP -> st.moveSelectedBy(0, -1)
                KeyEvent.KEYCODE_DPAD_DOWN -> st.moveSelectedBy(0, 1)
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_SELECT -> {
                    if (first) { st.stopMoving(); Sounds.ok() }
                    false
                }
                else -> false
            }
            if (moved) Sounds.move()
            return true
        }

        // While Settings is open: D-pad + A use it, B / Back go back a page (and close it from the main page),
        // Y (Done) goes back a page, START closes it.
        if (st.optionsOpen) {
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_Y -> {
                    // Done: back one page (folder question → group → Settings). Never closes Settings.
                    if (first && OptionsView.host?.back() == true) Sounds.ok()
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (first && OptionsView.host?.back() != true) st.setOptions(false)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_START -> {
                    if (first) st.setOptions(false)
                    return true
                }
            }
            if (OptionsView.host?.handleKey(keyCode, first) == true) return true
            return true
        }

        val moved = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> st.moveBy(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> st.moveBy(1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> st.moveBy(0, -1)   // stays in the games (dock = L2 / R2, filters = L1 / R1)
            KeyEvent.KEYCODE_DPAD_DOWN -> st.moveBy(0, 1)
            KeyEvent.KEYCODE_BUTTON_L1 -> first && st.switchTab(-1)
            KeyEvent.KEYCODE_BUTTON_R1 -> first && st.switchTab(1)

            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (first) {
                    if (FreeGrid.widgetSelected()) FreeGrid.openWidget(ctx)        // Free style widget: its game
                    else st.selectedItem()?.let { st.play(ctx, it) }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                // Game / app options (like Cocoon): Play, Favorite, Move, Box art, Emulator, Hide …
                if (first) {
                    if (FreeGrid.widgetSelected()) { Sounds.ok(); FreeGrid.widgetMenu(ctx) }
                    else st.selectedItem()?.let { Sounds.ok(); Menus.forItem(ctx, it) }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                if (first) {
                    if (st.tab?.isApps == true) st.closeApps() else st.openApps()
                    Sounds.ok()
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (first) {
                    if (!st.hasFileAccess) Launch.requestFileAccess(ctx) else st.setOptions(true)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                // Quick favorite (not for widgets and folders)
                if (first && !FreeGrid.widgetSelected()) st.selectedItem()?.let { if (it !is FolderItem) { st.toggleFavorite(it); Sounds.fav() } }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                // We are the home screen: Back never closes us. It leaves ••• Apps or a system folder.
                if (first) {
                    if (st.openFolder != null) { st.closeFolder(); Sounds.move() }
                    else if (st.tab?.isApps == true) st.closeApps()
                }
                return true
            }
            else -> return false
        }
        if (moved) Sounds.move()
        return true
    }

    // ---------------------------------------------------------------- L2 / R2 → dock

    /** Where the ring was in the dock last time, so L2 / R2 brings you back to the same icon. */
    private var lastDockIndex = 0
    private val lastTrigger = longArrayOf(0L, 0L)     // L2, R2
    private var lHeld = false
    private var rHeld = false

    /**
     * L2 or R2 pressed (as a button, or as an analog trigger): go into the dock, or back out to the games.
     * While another app is on the bottom screen, it goes to "Move grid to bottom" on the top screen instead.
     */
    /**
     * L2 / R2 ([dir] −1 / +1): the first press goes up to the dock (on the app you were on last);
     * in the dock, L2 goes to the app on the left and R2 to the one on the right (round the ends).
     * ▼ (or B) goes back down to the games.
     */
    private fun triggerPressed(dir: Int) {
        val st = LauncherState
        val now = SystemClock.uptimeMillis()
        val k = if (dir < 0) 0 else 1
        if (now - lastTrigger[k] < 250) return       // some pads send both a button and a trigger
        lastTrigger[k] = now
        if (st.optionsOpen || st.moving || FreeGrid.editing || FreeGrid.fedit != null || FreeGrid.fcarry != null) return
        // (Something is open over the dock: the ring doesn't go there behind it)
        if (Dialogs.isOpen || Menus.isOpen || Picker.isOpen || Framing.active || NowPlaying.showing || (NowPlaying.editing && !st.bottomBusy)) return
        val dock = DockView.current
        when (st.zone) {
            LauncherState.Zone.DOCK -> {
                val count = dock?.focusCount ?: 0
                if (dock == null || count == 0) { leaveDock(); return }
                if (dock.keyMoving) { if (dock.keyMoveBy(dir)) Sounds.move(); return }     // carrying a pinned app
                val i = st.zoneIndex.coerceIn(0, count - 1)
                st.setZoneIndex(((i + dir) % count + count) % count)
                Sounds.move()
            }
            LauncherState.Zone.BAR, LauncherState.Zone.SCREEN, LauncherState.Zone.GRID -> {
                if (dock == null || st.bottomBusy || dock.focusCount == 0) {
                    // No dock down there right now (another app has the bottom screen): the screen button
                    if (st.zone == LauncherState.Zone.GRID && st.screenButtonShown) { st.setZone(LauncherState.Zone.SCREEN); Sounds.move() }
                    else if (st.zone != LauncherState.Zone.GRID) { st.setZone(LauncherState.Zone.GRID); Sounds.move() }
                    return
                }
                st.setZone(LauncherState.Zone.DOCK, lastDockIndex.coerceIn(0, dock.focusCount - 1))
                Sounds.move()
            }
        }
    }

    private fun leaveDock() {
        val st = LauncherState
        DockView.current?.let { if (it.keyMoving) it.keyDrop() }
        if (st.zone == LauncherState.Zone.DOCK) lastDockIndex = st.zoneIndex
        st.setZone(LauncherState.Zone.GRID)
        Sounds.move()
    }

    /**
     * The controller's sticks and analog L2 / R2. Twin moves with the sticks itself (instead of Android's own
     * stick-to-D-pad, which has one speed and ignores the right stick):
     *  - left stick: one step when you push it, then it repeats; push it further to go faster;
     *  - right stick: the same, fast (to fly through long lists and the grid);
     *  - the D-pad, on pads that send it as a stick ("hat"): like the D-pad buttons.
     */
    fun onMotion(ctx: Context, e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_MOVE) return false
        if (e.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        val l = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE))
        val r = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
        if (!lHeld && l > 0.6f) { lHeld = true; triggerPressed(-1) } else if (lHeld && l < 0.3f) lHeld = false
        if (!rHeld && r > 0.6f) { rHeld = true; triggerPressed(1) } else if (rHeld && r < 0.3f) rHeld = false
        stickCtx = ctx
        val now = SystemClock.uptimeMillis()
        for (s in sticks) {
            // Only real sticks (from -1 to 1): an L2 / R2 some pads send on the same axes (0 to 1) is never a stick
            val x = if (centered(e, s.axisX)) e.getAxisValue(s.axisX) else 0f
            val y = if (centered(e, s.axisY)) e.getAxisValue(s.axisY) else 0f
            s.mag = maxOf(abs(x), abs(y))
            val key = s.direction(x, y)
            if (key != s.key) {
                s.key = key
                s.count = 0
                if (key != 0) { step(ctx, s.key, 0); s.nextAt = now + s.firstDelay() }
            }
        }
        scheduleSticks()
        return true      // Android doesn't make D-pad presses of the sticks as well
    }

    /** Per controller (its device id): Z / RZ are its right stick (once that's known, see [centered]). */
    private val zIsStick = HashMap<Int, Boolean>()
    /** Per controller: since when Z / RZ have been resting in the middle (pads whose L2 / R2 are only buttons). */
    private val zMidSince = HashMap<Int, Long>()

    private fun centered(e: MotionEvent, axis: Int): Boolean {
        val dev = e.device ?: return false
        if ((dev.getMotionRange(axis, e.source)?.min ?: 0f) >= -0.5f) return false
        // The right stick (Z / RZ). Some pads send L2 / R2 on Z / RZ instead (resting at one end): they'd look like
        // a stick held all the time. So Z / RZ are the right stick on pads whose L2 / R2 have their own axes, never on
        // pads with RX / RY (that's their right stick, and Z / RZ their triggers). On pads whose L2 / R2 are only
        // buttons: once Z / RZ have been seen resting in the middle for a moment (two looks 0.3 s apart, nothing
        // in between) – L2 / R2 sent on them rest at one end and only pass the middle. Looked at again until then.
        if (axis == MotionEvent.AXIS_Z || axis == MotionEvent.AXIS_RZ) {
            val id = e.deviceId
            zIsStick[id]?.let { return it }
            fun has(a: Int) = dev.getMotionRange(a, e.source) != null
            if (has(MotionEvent.AXIS_LTRIGGER) || has(MotionEvent.AXIS_RTRIGGER) || has(MotionEvent.AXIS_BRAKE) || has(MotionEvent.AXIS_GAS)) {
                zIsStick[id] = true; return true
            }
            if (has(MotionEvent.AXIS_RX) || has(MotionEvent.AXIS_RY)) { zIsStick[id] = false; return false }
            val mid = abs(e.getAxisValue(MotionEvent.AXIS_Z)) < 0.2f && abs(e.getAxisValue(MotionEvent.AXIS_RZ)) < 0.2f
            if (!mid) { zMidSince.remove(id); return false }
            val since = zMidSince[id] ?: run { zMidSince[id] = e.eventTime; return false }
            if (e.eventTime - since < 300L) return false
            zIsStick[id] = true; zMidSince.remove(id)
            return true
        }
        return true
    }

    /** One stick: which way it's pushed (a D-pad key, 0 = not), how far, and when it repeats. */
    private class Stick(val axisX: Int, val axisY: Int, val kind: Int) {
        var key = 0
        var mag = 0f
        var count = 0
        var nextAt = 0L

        /** A D-pad direction, with some give: it doesn't flicker at the edge, or between two ways when pushed at a slant. */
        fun direction(x: Float, y: Float): Int {
            val ax = abs(x); val ay = abs(y)
            if (maxOf(ax, ay) < if (key != 0) 0.35f else 0.5f) return 0
            val horizontal = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
            val vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
            val useX = when { horizontal -> ax >= ay - 0.2f; vertical -> ax > ay + 0.2f; else -> ax > ay }
            return if (useX) { if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT }
                   else { if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN }
        }

        /** Before it starts repeating (ms). */
        fun firstDelay(): Long = when (kind) { RIGHT -> 160L; HAT -> 400L; else -> 300L }

        /** Between repeats (ms): the left stick goes faster the further it's pushed. */
        fun interval(): Long = when (kind) {
            RIGHT -> 35L
            HAT -> 50L
            else -> (170f - (mag.coerceIn(0.5f, 1f) - 0.5f) / 0.5f * 125f).toLong()      // 170 ms … 45 ms
        }

        companion object { const val LEFT = 0; const val HAT = 1; const val RIGHT = 2 }
    }

    private val sticks = listOf(
        Stick(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, Stick.LEFT),
        Stick(MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y, Stick.HAT),
        Stick(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, Stick.RIGHT),
    )
    private var stickCtx: Context? = null
    private val stickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val stickRun = Runnable { stickTick() }

    /** A D-pad press from a stick, through the same handling as the buttons. */
    private fun step(ctx: Context, key: Int, repeat: Int) {
        val t = SystemClock.uptimeMillis()
        onKeyDown(ctx, key, KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, repeat))
    }

    private fun scheduleSticks() {
        stickHandler.removeCallbacks(stickRun)
        val next = sticks.filter { it.key != 0 }.minOfOrNull { it.nextAt } ?: return
        stickHandler.postAtTime(stickRun, maxOf(next, SystemClock.uptimeMillis() + 1))
    }

    private fun stickTick() {
        val ctx = stickCtx
        // The screen lost the controller (a game opened, a dialog …): stop, never press on by itself
        if (ctx == null || (ctx as? android.app.Activity)?.let { it.isFinishing || !it.hasWindowFocus() } == true) { releaseSticks(); return }
        val now = SystemClock.uptimeMillis()
        for (s in sticks) {
            if (s.key == 0 || now < s.nextAt) continue
            s.count++
            step(ctx, s.key, s.count)
            s.nextAt = now + s.interval()
        }
        scheduleSticks()
    }

    /** Let go of the sticks (the screen lost the controller). */
    fun releaseSticks() {
        stickHandler.removeCallbacks(stickRun)
        for (s in sticks) { s.key = 0; s.count = 0 }
        stickCtx = null
    }

    /** Buttons while the controller is in the dock. */
    private fun dockKey(ctx: Context, keyCode: Int, event: KeyEvent, first: Boolean): Boolean {
        val st = LauncherState
        val dock = DockView.current
        val count = dock?.focusCount ?: 0
        if (st.zone != LauncherState.Zone.DOCK || dock == null || count == 0) {
            st.setZone(LauncherState.Zone.GRID); return false
        }
        val i = st.zoneIndex.coerceIn(0, count - 1)

        // "Move" chosen for a pinned app: ◀ ▶ carry it, A / B / Y / ▼ drop it.
        if (dock.keyMoving) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (dock.keyMoveBy(-1)) Sounds.move()
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (dock.keyMoveBy(1)) Sounds.move()
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_DPAD_DOWN -> if (first) { dock.keyDrop(); Sounds.ok() }
            }
            return true
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (i > 0) { st.setZoneIndex(i - 1); Sounds.move() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (i < count - 1) { st.setZoneIndex(i + 1); Sounds.move() }
            KeyEvent.KEYCODE_DPAD_UP -> {}                                  // nothing above the dock
            KeyEvent.KEYCODE_DPAD_DOWN -> leaveDock()                        // ▼ back to the games
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                st.setZoneIndex(i)
                dock.pressFocused()
            }
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) { st.setZoneIndex(i); dock.optionsFocused() }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) leaveDock()
            KeyEvent.KEYCODE_BUTTON_SELECT -> {}                             // favorites are for games
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_START -> {
                // Leave the dock, then do the usual thing (filters, ••• Apps, Settings)
                lastDockIndex = i
                st.setZone(LauncherState.Zone.GRID)
                return onKeyDown(ctx, keyCode, event)
            }
            else -> return false
        }
        return true
    }

    fun onKeyUp(keyCode: Int): Boolean =
        KeyboardPanel.padKeyUp(keyCode) || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B
}
