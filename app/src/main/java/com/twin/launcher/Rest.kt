package com.twin.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.ApplicationExitInfo
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/**
 * Twin steps aside while a Windows game plays (Winlator, GameHub …): they need all the memory there is.
 *
 * Android never takes memory back from an app that's on a screen, and Twin's bottom screen always is one. So for these games
 * the bottom screen is covered by [RestActivity]: plain black, in a tiny process of its own, without the graphics chip. All
 * the rest of Twin is then an ordinary home screen in the background, like Android's own: its pictures and graphics memory
 * go, and if memory runs out Android stops Twin, not your game (Twin starts again when you leave the game).
 *
 * It's started right before the game, so the game has the controller. Tap it twice: your games, as always; leave them for a
 * while and it comes back.
 *
 * The game must also stay the app "in front". Of the two screens Android counts only the one used last as in front, and when
 * memory runs out (a save that loads …) it stops everything that isn't, the game on the other screen too. So while such a
 * game plays, a touch on Twin's bottom screen leaves that place (and the controller) with the game ([sync]), and when Twin
 * gets it anyway (Home pressed down there, a dialog …) it's given back right away ([front]).
 */
object Rest {
    /** Settings → Home & system → While you play. */
    enum class Mode { WINDOWS, ALL, OFF }

    var mode = Mode.WINDOWS; private set
    /** It covers the bottom screen now. */
    var on = false; private set
    /** The game or app on the top screen is one it covers the bottom screen for. */
    private var armed = false
    /** A Windows game (or one it covers the bottom screen for) is on the top screen: it stays the app in front. */
    var guarding = false; private set
    private var endedAt = 0L
    private var startedAt = 0L
    private const val REQUEST = 21
    private val main = Handler(Looper.getMainLooper())
    private val st = LauncherState
    private var prefs: SharedPreferences? = null

    fun init(p: SharedPreferences) {
        prefs = p
        mode = Mode.entries.firstOrNull { it.name == p.getString("rest", null) } ?: Mode.WINDOWS
    }

    fun setMode(m: Mode) {
        mode = m
        prefs?.edit()?.putString("rest", m.name)?.apply()
        // (Turned off while a game plays: it doesn't come back over your games. That game still stays the app in front)
        if (m == Mode.OFF && armed && !on) { armed = false; main.removeCallbacks(idle); st.saveScreens() }
        st.refreshUi()
    }

    /** Twin was stopped while a game played, and starts again: it's still there (see [LauncherState.init]). */
    fun restore(p: SharedPreferences) {
        on = p.getBoolean("scr.rest", false)
        armed = on || p.getBoolean("scr.armed", false)
        guarding = armed || p.getBoolean("scr.guard", false)
    }
    /** (Saved with the screens, see [LauncherState.saveScreens].) */
    fun save(e: SharedPreferences.Editor) { e.putBoolean("scr.rest", on).putBoolean("scr.armed", armed).putBoolean("scr.guard", guarding) }

    private fun windows(ctx: Context, item: Item): Boolean = when (item) {
        is AppItem -> PcApps.runs(ctx, item.app.pkg)
        is GameItem -> item.game.system == Game.PC || (item.game.isApp && PcApps.runs(ctx, item.game.appKey.substringBefore('/')))
        is FolderItem -> false
    }

    private fun wants(ctx: Context, item: Item): Boolean = when (item) {
        is GameItem -> mode == Mode.ALL || (mode == Mode.WINDOWS && windows(ctx, item))
        else -> mode != Mode.OFF && windows(ctx, item)
    }

    /**
     * [item] is about to start on the top screen. (Before it, not after: what's started last has the controller.)
     * An app that opens on the bottom screen, next to the game, changes nothing here.
     */
    fun before(ctx: Context, item: Item, smart: Boolean = true) {
        if (smart && item is AppItem && Launch.opensOnBottom(ctx, item.app)) { wasArmed = armed; wasGuarding = guarding; return }
        main.removeCallbacks(idle)
        main.removeCallbacks(ending)
        main.removeCallbacks(looking)
        startedAt = SystemClock.uptimeMillis()
        val was = armed; val guarded = guarding
        armed = wants(ctx, item)
        if (armed && !on) cover() else if (!armed && on) end()
        guarding = armed || windows(ctx, item)
        wasArmed = was; wasGuarding = guarded
        sync()
    }
    private var wasArmed = false
    private var wasGuarding = false

    /** It didn't start: the game that was up there (if there was one) still is. */
    fun failed() {
        if (!wasGuarding || !st.topBusy) { end(); return }
        armed = wasArmed
        guarding = true
        sync()
        if (inFront) front(true)
        if (armed && !on) { main.removeCallbacks(idle); main.postDelayed(idle, 1000L) }
    }

    private fun cover(): Boolean {
        val b = BottomActivity.current() ?: return false
        val d = BottomActivity.shownOnDisplay
        if (d == -1 || d == Display.DEFAULT_DISPLAY || b.isFinishing || b.isDestroyed) return false
        return try {
            // (from the bottom screen, in its own task: it stays down there and goes with it)
            @Suppress("DEPRECATION")
            b.startActivityForResult(Intent(b, RestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION), REQUEST)
            on = true
            st.saveScreens()
            true
        } catch (_: Exception) { false }
    }

    private val ending = Runnable { end() }

    /**
     * Twin's top screen is back: this ends, in a moment. (Not at once: some emulators open in steps, and Twin can show
     * for an instant in between.)
     */
    fun topShown() {
        main.removeCallbacks(ending)
        main.removeCallbacks(looking)
        sync()
        if (on || guarding) main.postDelayed(ending, 300L)
    }
    fun topHidden() {
        main.removeCallbacks(ending)
        sync()
        if (guarding) {
            if (inFront) front(true)
            if (st.bottomBusy) FrontWatch.start(st.appContext)      // (an app was down there already, before the game)
        } else if (SystemClock.uptimeMillis() - startedAt > 5000L) { looks = 0; main.postDelayed(looking, LOOK_MS) }
    }

    // ---------------------------------------------------------------- the game stays in front

    private const val GIVE_MS = 400L
    private const val LOOK_MS = 1500L
    /** Twin's bottom screen has the place in front now. */
    private var inFront = false
    private var gaveAt = 0L
    private var gave = 0

    /** While such a game is up there, a touch on Twin's bottom screen takes nothing from it (touching still works). */
    fun sync() {
        val b = BottomActivity.current() ?: return
        val w = b.window ?: return
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val want = guarding && st.topBusy
        if (want) b.keyDot.show() else b.keyDot.hide()
        if (want == ((w.attributes.flags and f) != 0)) return
        if (want) w.addFlags(f) else w.clearFlags(f)
    }

    /** The game keeps the focus: a touch on [a] doesn't take it (see [sync]). */
    fun keepsFocus(a: Activity): Boolean = ((a.window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0

    /** Twin was stopped (low memory) behind the game with its games on show, and is back: black again, soon. */
    fun restarted() {
        if (!armed || on || !st.topBusy || st.bottomBusy) return
        NowPlaying.activity()
        main.removeCallbacks(idle)
        main.postDelayed(idle, 1000L)
    }

    /** The bottom screen got ([has]) or lost the place in front (Android tells it). */
    fun front(has: Boolean) {
        inFront = has
        main.removeCallbacks(giving)
        if (has && guarding) main.postDelayed(giving, GIVE_MS)
    }

    /**
     * Another app opened on the bottom screen: it's in front then. Once it's up, that goes back to the game (the app stays
     * where it is). Touching the app takes it again: [FrontWatch] looks after that, if it's allowed to.
     */
    fun bottomTaken() {
        main.removeCallbacks(idle)
        if (!guarding || !st.topBusy) return
        main.removeCallbacks(givingApp)
        if (FrontWatch.start(st.appContext)) return
        main.postDelayed(givingApp, 1500L)
    }
    private val givingApp = Runnable {
        if (guarding && st.topBusy && st.bottomBusy) FrontActivity.start(MainActivity.current ?: BottomActivity.current() ?: return@Runnable, FrontActivity::class.java)
    }

    /** That app was left: your games show, and it's black again after a while. */
    fun bottomFree() {
        main.removeCallbacks(givingApp)
        FrontWatch.stop(st.appContext)
        if (!armed || on || !st.topBusy) return
        NowPlaying.wake()
        main.removeCallbacks(idle)
        main.postDelayed(idle, 1000L)
    }

    private val giving = object : Runnable {
        override fun run() {
            if (!inFront || !guarding || !st.topBusy || st.bottomBusy) return
            val b = BottomActivity.current() ?: return
            if (dialogOpen()) { main.postDelayed(this, 1000L); return }       // (you're typing in it: after that)
            val now = SystemClock.uptimeMillis()
            if (now - gaveAt > 20_000L) gave = 0
            gaveAt = now
            // Android didn't let it go three times in a row: not again and again. Then the bottom screen takes the buttons.
            if (++gave > 3) { b.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE); return }
            FrontActivity.start(b, FrontActivity::class.java)
            main.postDelayed(this, 3000L)
        }
    }

    /** A dialog of Twin's is open (a name to type …). */
    private fun dialogOpen(): Boolean = try {
        android.view.inspector.WindowInspector.getGlobalWindowViews().any {
            it.isShown && (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION
        }
    } catch (_: Throwable) { false }

    private var looks = 0
    /**
     * Something came up there that wasn't started from Twin (from Recents …). With Usage access Android tells what: a
     * Windows game gets the same.
     */
    private val looking = object : Runnable {
        override fun run() {
            if (guarding || !st.topBusy || !PlayTime.usageAllowed) return
            val pkg = UsageTime.lastUp(st.appContext, 30_000L)
            if (pkg != null && PcApps.runs(st.appContext, pkg)) {
                armed = mode != Mode.OFF
                guarding = true
                st.saveScreens()
                sync()
                if (inFront) front(true)
                if (st.bottomBusy) FrontWatch.start(st.appContext)
                if (armed) { main.removeCallbacks(idle); main.postDelayed(idle, 1000L) }
            } else if (++looks < 3) main.postDelayed(this, 3000L)
        }
    }

    /**
     * Twin starts again for the bottom screen, a moment after Android stopped it to get memory for the game on the top
     * screen. That can happen many times in a row while a game loads, and all of Twin each time would only take from the
     * game: then it's a plain black screen that loads nothing (see [BottomActivity.light]). Read before anything of Twin's is.
     */
    fun startLight(ctx: Context): Boolean = try {
        val p = ctx.getSharedPreferences("twin", Context.MODE_PRIVATE)
        val boot = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        // (It was black already: this starts because you tapped it twice, for your games)
        !p.getBoolean("scr.rest", false) && p.getBoolean("scr.guard", false) && p.getBoolean("scr.topBusy", false) && boot >= 0 && p.getInt("scr.boot", -1) == boot &&
            ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 4)
                .firstOrNull { it.processName == ctx.packageName }?.let {
                    System.currentTimeMillis() - it.timestamp < LIGHT_MS &&
                        (it.reason == ApplicationExitInfo.REASON_LOW_MEMORY || it.reason == ApplicationExitInfo.REASON_SIGNALED)
                } == true
    } catch (_: Exception) { false }
    private const val LIGHT_MS = 15_000L

    /** The game was left (or didn't open): the bottom screen is Twin's again. */
    fun end() {
        BottomActivity.current()?.loadAll()
        val had = on || guarding
        armed = false
        guarding = false
        main.removeCallbacks(idle)
        main.removeCallbacks(ending)
        main.removeCallbacks(giving)
        main.removeCallbacks(givingApp)
        main.removeCallbacks(looking)
        sync()
        val was = on
        on = false
        if (had) { st.saveScreens(); FrontWatch.stop(st.appContext) }
        if (!was) return
        endedAt = SystemClock.uptimeMillis()
        try { BottomActivity.current()?.finishActivity(REQUEST) } catch (_: Exception) { }
        // (Twin was stopped meanwhile: it has no bottom screen yet that could close it)
        try {
            st.appContext.sendBroadcast(Intent(RestActivity.END).setPackage(st.appContext.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
        } catch (_: Exception) { }
    }

    /** It just closed (or is about to): the bottom screen comes back by itself. True: that's looked after here. */
    fun comingBack(a: Activity): Boolean {
        if (!on && SystemClock.uptimeMillis() - endedAt > 1500) return false
        main.postDelayed({
            if (a.isFinishing || a.isDestroyed || st.topBusy) return@postDelayed
            if (on) {
                // The game closed again before it ever covered Twin: nothing else would end this
                if (Notes.isFront(a) && SystemClock.uptimeMillis() - startedAt > 1000L) end()
                return@postDelayed
            }
            if (BottomActivity.shownOnDisplay == -1) Launch.showBottom(a)      // something else was over it (a game's second screen)
            st.checkBottomSoon(a)
        }, 1000)
        return true
    }

    /** The bottom screen shows Twin again (it was tapped twice, or Home was pressed down there): your games. */
    fun woke() {
        if (!on) {
            // (It was off when the game started: it goes black now, once you leave it alone)
            if (armed && st.topBusy && !st.bottomBusy) { main.removeCallbacks(idle); main.postDelayed(idle, 1000L) }
            return
        }
        on = false
        st.saveScreens()
        if (!armed || !st.topBusy) return
        NowPlaying.wake()
        main.removeCallbacks(idle)
        main.postDelayed(idle, 1000L)
    }

    /** Your games show while the game plays. Not touched for a while: it covers them again. */
    private val idle = object : Runnable {
        override fun run() {
            if (!armed || on || !st.topBusy || st.bottomBusy) return
            val left = NowPlaying.idleAt - SystemClock.uptimeMillis()
            main.postDelayed(this, if (left > 0) left + 100L else if (again()) return else 10_000L)
        }
    }

    /** Covers your games again. Starting a screen puts it in front, so that goes back to the game at once. */
    fun again(): Boolean {
        if (!armed || on || !st.topBusy || st.bottomBusy || NowPlaying.editing) return false
        if (st.optionsOpen && !NowPlaying.showing) return false     // (Settings left open under Now playing: nobody sees it)
        if (Menus.isOpen || dialogOpen()) return false
        val b = BottomActivity.current() ?: return false
        if (!cover()) return false
        FrontActivity.start(b, FrontActivity::class.java)
        return true
    }
}

/**
 * One dot that can't be seen or touched, for [a]'s screen while a touch on it may not take the place in front (see
 * [Rest.sync]). Android still sends some buttons to that screen itself (Back, swiped from its edge). With nothing there to
 * take them it waits, and says Twin doesn't respond. The dot takes them, and hands them on to the screen.
 */
class KeyDot(private val a: Activity) {
    private var dot: View? = null

    fun show() {
        if (dot != null) return
        val decor = a.window?.decorView ?: return
        val token = decor.windowToken
        if (token == null) {                 // (not on the screen yet)
            decor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    v.post { if (wanted) show() }
                }
                override fun onViewDetachedFromWindow(v: View) {}
            })
            wanted = true
            return
        }
        wanted = true
        val v = object : View(a) {
            override fun dispatchKeyEvent(e: KeyEvent) = a.dispatchKeyEvent(e)
            override fun dispatchGenericMotionEvent(e: MotionEvent) = a.dispatchGenericMotionEvent(e)
        }
        val lp = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSPARENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.token = token
        try { a.windowManager.addView(v, lp); dot = v } catch (_: Exception) { }
    }

    fun hide() {
        wanted = false
        val v = dot ?: return
        dot = null
        try { a.windowManager.removeViewImmediate(v) } catch (_: Exception) { }
    }
    private var wanted = false
}

/**
 * Nothing to see: it starts on the top screen and is gone at once. What's up there (the game) is then the app in front again,
 * with the controller. (Android has no other way to give that back: an app can only take it.)
 */
open class FrontActivity : Activity() {
    companion object {
        /** [display]: the screen that gets the place in front. */
        fun start(from: Context, cls: Class<out FrontActivity>, display: Int = Display.DEFAULT_DISPLAY) {
            // (NO_USER_ACTION: to the game it isn't you leaving, so it doesn't shrink to a small window or save and quit)
            val i = Intent(from, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            try { from.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle()) } catch (_: Exception) { }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
/** The same, in the black screen's own process (Twin may have been stopped). */
class RestFrontActivity : FrontActivity()

/**
 * Another app is on the bottom screen while a Windows game plays (a guide in the browser …). Each touch on it makes it the app
 * in front, and the controller never gives that back to the game. So this sees when that app is touched (only that it is, not
 * where or what), and once it's left alone for a moment the game is in front again. Right after the app opens it doesn't wait
 * for that: an app that opens needs memory itself, and that's just when Android looks for something to stop.
 *
 * It needs "Display over other apps" (one dot that can't be seen): without it that's given back once, when the app has
 * opened. It's in the black screen's small process, and Android starts it again if it stops it.
 */
class FrontWatch : Service() {
    companion object {
        private const val AFTER_MS = 2000L
        /** After it opened: at once, and again when it has had time to open its next screen (that takes the front place too). */
        private val OPENED_MS = longArrayOf(600L, 2500L)
        fun allowed(ctx: Context) = TwinKeyboard.overlayAllowed(ctx)
        fun start(ctx: Context): Boolean = try {
            allowed(ctx) && ctx.startService(Intent(ctx, FrontWatch::class.java)) != null
        } catch (_: Exception) { false }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, FrontWatch::class.java)) } catch (_: Exception) { } }
    }

    private val main = Handler(Looper.getMainLooper())
    private var dot: View? = null
    private var wm: WindowManager? = null
    private var typing = false

    private val give = object : Runnable {
        override fun run() {
            // (a keyboard is open down there: after that. Its own touches aren't seen here)
            if (typing) { main.postDelayed(this, AFTER_MS); return }
            if (getSystemService(PowerManager::class.java)?.isInteractive == false) return
            FrontActivity.start(this@FrontWatch, RestFrontActivity::class.java)
        }
    }
    /** (Its own, so a touch in between doesn't put it off.) */
    private val opened = Runnable { give.run() }
    private fun touched() { main.removeCallbacks(give); main.postDelayed(give, AFTER_MS) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (dot == null && !watch()) { stopSelf(); return START_NOT_STICKY }
        main.removeCallbacks(opened)
        for (t in OPENED_MS) main.postDelayed(opened, t)      // (it just opened, or this was started again)
        return START_STICKY
    }

    private fun watch(): Boolean {
        val d = Launch.secondaryDisplay(this) ?: return false
        return try {
            val c = createDisplayContext(d).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val v = object : View(c) {
                override fun onTouchEvent(e: MotionEvent): Boolean {
                    if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) touched()
                    return false
                }
            }
            v.setOnApplyWindowInsetsListener { _, i ->
                val now = i.isVisible(WindowInsets.Type.ime())
                if (typing && !now) touched()
                typing = now
                i
            }
            val lp = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSPARENT)
            lp.gravity = Gravity.TOP or Gravity.START
            val m = c.getSystemService(WindowManager::class.java)
            m.addView(v, lp)
            wm = m; dot = v
            true
        } catch (_: Exception) { false }
    }

    override fun onDestroy() {
        main.removeCallbacks(give)
        main.removeCallbacks(opened)
        try { dot?.let { wm?.removeViewImmediate(it) } } catch (_: Exception) { }
        dot = null
        super.onDestroy()
    }
}

/** The black screen itself (see [Rest]). It runs in its own process: nothing of Twin's is loaded here, on purpose. */
class RestActivity : Activity() {

    companion object {
        const val END = "com.twin.launcher.REST_END"
        private const val HINT_MS = 5000L
        private const val AGAIN_MS = 3000L
        private const val FRONT_MS = 2000L
    }

    private lateinit var view: Black
    private val keyDot = KeyDot(this)
    private var tappedAt = 0L

    /** Twin says it's over, or Home was pressed. */
    private val over = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == END || i.getStringExtra("reason") == "homekey") close()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (onTopDisplay()) { close(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)      // (a touch takes nothing from the game)
        view = Black(this)
        setContentView(view)
        keyDot.show()
        val f = IntentFilter(END).apply { addAction("android.intent.action.CLOSE_SYSTEM_DIALOGS") }
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(over, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(over, f)
        } catch (_: Exception) { }
        view.say("Black, so your game gets the memory  ·  tap twice for your games", HINT_MS)
    }

    private val main = Handler(Looper.getMainLooper())
    private var given = 0
    private val give = object : Runnable {
        override fun run() {
            if (isFinishing || ++given > 5) return
            FrontActivity.start(this@RestActivity, RestFrontActivity::class.java)
            main.postDelayed(this, 5000L)
        }
    }

    /** It never keeps the place in front: that's the game's. (Not at once: the game starts right after this.) */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        main.removeCallbacks(give)
        if (isTopResumedActivity) main.postDelayed(give, FRONT_MS) else given = 0
    }

    /** Back, swiped from this screen's edge (the controller is with the game). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) close()
        return true
    }

    override fun onDestroy() {
        keyDot.hide()
        main.removeCallbacks(give)
        try { unregisterReceiver(over) } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Another app took this screen: nothing to cover any more. (Not when the screen was just turned off.) */
    override fun onStop() {
        super.onStop()
        if (isFinishing) return
        val on = try { display?.state == Display.STATE_ON } catch (_: Exception) { false }
        if (on && getSystemService(PowerManager::class.java)?.isInteractive != false) close()
    }

    /** The bottom screen went away and Android moved this to the top one: never over the game. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (onTopDisplay()) close()
    }
    private fun onTopDisplay() = try { display?.displayId == Display.DEFAULT_DISPLAY } catch (_: Exception) { false }

    /** Two taps (one could be your hand touching the screen while you play). */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val now = SystemClock.uptimeMillis()
            if (now - tappedAt < AGAIN_MS) close() else { tappedAt = now; view.say("Tap again for your games", AGAIN_MS) }
        }
        return true
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/** Black, with a line of text now and then: drawn when that changes, and never in between. */
internal class Black(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6A6F78.toInt(); textAlign = Paint.Align.CENTER }
    private var text = ""
    private val clear = Runnable { text = ""; invalidate() }

    fun say(s: String, ms: Long) {
        text = s
        invalidate()
        removeCallbacks(clear)
        postDelayed(clear, ms)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF000000.toInt())
        if (text.isEmpty()) return
        p.textSize = width * 0.026f
        c.drawText(text, width / 2f, height * 0.5f, p)
    }
}
