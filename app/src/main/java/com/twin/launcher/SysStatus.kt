package com.twin.launcher

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin

/**
 * Battery, Wi-Fi, Bluetooth and airplane mode, kept up to date by Android's own messages
 * (no polling). The top screen's status strip draws them with [StatusIcons].
 */
object SysStatus {
    var pct = 0; private set
    /** A charger is plugged in (the bolt shows). */
    var plugged = false; private set
    /** Filling up right now (the battery animates). */
    var charging = false; private set
    var wifiOn = false; private set
    var wifiConnected = false; private set
    /** 0 … 3 bars. */
    var wifiBars = 0; private set
    var btOn = false; private set
    /** Bluetooth headphones / speaker connected. */
    var btAudio = false; private set
    var airplane = false; private set

    // When each one last changed: its icon pops for a moment
    var batteryAt = 0L; private set
    var wifiAt = 0L; private set
    var btAt = 0L; private set
    var airplaneAt = 0L; private set

    const val POP_MS = 520L

    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val wifiNets = HashSet<Network>()
    private var started = false

    /** What it's told about by Android: while a game or app is up there, nothing that no screen of Twin's shows. */
    enum class Listen { NOTHING, BATTERY, ALL }
    private var listening = Listen.NOTHING

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.forEach { it() }
    private fun now() = SystemClock.uptimeMillis()

    /** True while something is moving (the charging light, a pop). */
    fun animating(t: Long = now()): Boolean =
        sweeping(t) || t - batteryAt < POP_MS || t - wifiAt < POP_MS || t - btAt < POP_MS || t - airplaneAt < POP_MS

    /**
     * The charging light runs for a few seconds after you plug in (and when the home screen shows again), then
     * the battery stays still: green with the bolt says it's charging (not drawn 30 times a second for hours).
     */
    private const val SWEEP_FOR_MS = 8_000L
    private var sweepFrom = 0L
    fun sweeping(t: Long = now()) = charging && t - sweepFrom < SWEEP_FOR_MS
    /** The status strip is on screen again: the light runs once more for a moment. */
    fun sweepAgain() { if (charging) sweepFrom = now() }

    /** 1 → 1.3 → 1 over a moment after [at]. */
    fun pop(at: Long, t: Long = now()): Float {
        val d = t - at
        if (d < 0 || d >= POP_MS) return 1f
        return 1f + 0.3f * sin(PI * d / POP_MS).toFloat()
    }

    fun start(c: Context) {
        if (started) return
        started = true
        ctx = c.applicationContext
        listen(Listen.ALL)
    }

    /** Listen to [what] from now on (see [GameMode]); what it wasn't told about is read again, without its icon popping. Main thread. */
    fun listen(what: Listen) {
        if (!started || what == listening) return
        val was = listening
        listening = what
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val am = ctx.getSystemService(AudioManager::class.java)
        if (was != Listen.NOTHING) try { ctx.unregisterReceiver(rx) } catch (_: Exception) { }
        if (was == Listen.ALL) {
            try { cm?.unregisterNetworkCallback(wifiCb) } catch (_: Exception) { }
            try { am?.unregisterAudioDeviceCallback(audioCb) } catch (_: Exception) { }
            wifiNets.clear()
        }
        if (what == Listen.NOTHING) return
        if (what == Listen.ALL) readAll()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            if (what == Listen.ALL) {
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            }
        }
        try {
            val sticky = if (android.os.Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
                         else ctx.registerReceiver(rx, f)
            sticky?.let { battery(it, first = true) }
        } catch (_: Exception) { }
        if (what == Listen.ALL) {
            try {
                cm?.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiCb, main)
            } catch (_: Exception) { }
            try { am?.registerAudioDeviceCallback(audioCb, main) } catch (_: Exception) { }
            // (Wi-Fi that's still there is told at once; gone meanwhile: nothing is)
            main.postDelayed({
                if (listening == Listen.ALL && wifiNets.isEmpty() && wifiConnected) { wifiConnected = false; changed() }
            }, 1000)
        }
        changed()
    }

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> battery(i)
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                    // The battery message follows; this makes the plug-in show at once
                    val p = i.action == Intent.ACTION_POWER_CONNECTED
                    if (p != plugged) { plugged = p; charging = p && pct < 100; batteryAt = now(); sweepFrom = batteryAt; changed() }
                }
                WifiManager.WIFI_STATE_CHANGED_ACTION -> readWifi()
                BluetoothAdapter.ACTION_STATE_CHANGED -> readBt()
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> readAirplane()
            }
        }
    }

    private fun battery(i: Intent, first: Boolean = false) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val p = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else pct
        val pl = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val ch = pl && status == BatteryManager.BATTERY_STATUS_CHARGING && p < 100
        if (!first && pl != plugged) { batteryAt = now(); sweepFrom = batteryAt }
        val any = p != pct || pl != plugged || ch != charging
        pct = p; plugged = pl; charging = ch
        if (any && !first) changed()
    }

    private fun readAll() {
        try {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 0
            plugged = bm?.isCharging == true
            charging = plugged && pct < 100
        } catch (_: Exception) { }
        readWifi(quiet = true)
        readBt(quiet = true)
        readAudio(quiet = true)
        readAirplane(quiet = true)
    }

    private fun readWifi(quiet: Boolean = false) {
        val on = try { ctx.getSystemService(WifiManager::class.java)?.isWifiEnabled == true } catch (_: Exception) { false }
        if (on != wifiOn) { wifiOn = on; if (!quiet) changed() }       // no pop: it pops when it connects
        if (!on && wifiConnected) { wifiConnected = false; wifiNets.clear(); if (!quiet) changed() }
    }

    private val wifiCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            wifiNets += n
            if (!wifiConnected) { wifiConnected = true; wifiAt = now(); if (wifiBars == 0) wifiBars = 2; changed() }
        }
        override fun onLost(n: Network) {
            wifiNets -= n
            if (wifiNets.isEmpty() && wifiConnected) { wifiConnected = false; changed() }
        }
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
            val rssi = caps.signalStrength
            if (rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) return
            val bars = when {
                rssi >= -60 -> 3
                rssi >= -70 -> 2
                rssi >= -80 -> 1
                else -> 0
            }
            if (bars != wifiBars) { wifiBars = bars; changed() }
        }
    }

    private fun readBt(quiet: Boolean = false) {
        val on = try { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true } catch (_: Exception) { false }
        if (on != btOn) { btOn = on; if (!quiet) { btAt = now(); changed() } }
        if (!on) readAudio(quiet)
    }

    private val btTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    )

    private fun readAudio(quiet: Boolean = false) {
        val a = try {
            ctx.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in btTypes } == true
        } catch (_: Exception) { false }
        if (a != btAudio) { btAudio = a; if (!quiet) { btAt = now(); changed() } }
    }

    private val audioCb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = readAudio()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = readAudio()
    }

    private fun readAirplane(quiet: Boolean = false) {
        val on = try { Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 } catch (_: Exception) { false }
        if (on != airplane) { airplane = on; if (!quiet) { airplaneAt = now(); changed() } }
    }
}

/**
 * The little status pictures: ✈ airplane, Wi-Fi bars, Bluetooth, and the battery with a bolt while
 * a charger is in (a light sweeps through it while it fills up). Drawn right to left.
 */
object StatusIcons {
    private val path = Path()
    private val r = RectF()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val GREEN = 0xFF34C759.toInt()
    private const val RED = 0xFFE5484D.toInt()
    private const val SWEEP_MS = 1600L

    /** Soft shadow under the icons (the strip over a picture), or none. */
    fun shadow(radius: Float, dy: Float, color: Int) {
        line.setShadowLayer(radius, 0f, dy, color); fill.setShadowLayer(radius, 0f, dy, color)
    }
    fun noShadow() { line.clearShadowLayer(); fill.clearShadowLayer() }

    /**
     * Draws [airplane] [Wi-Fi] [Bluetooth] ending at [right] (the battery is drawn separately by
     * [battery]). [s] is the icon height. Returns the left edge of what was drawn (= [right] if nothing).
     */
    fun icons(c: Canvas, right: Float, cy: Float, s: Float, color: Int): Float {
        val st = SysStatus
        val t = SystemClock.uptimeMillis()
        val gap = s * 0.55f
        var x = right
        if (st.btOn) {
            val w = s * 0.62f + if (st.btAudio) s * 0.5f else 0f
            x -= w
            scaled(c, x + w / 2, cy, st.pop(st.btAt, t)) { bluetooth(c, x + w / 2, cy, s, color, st.btAudio) }
            x -= gap
        }
        if (st.wifiOn) {
            val w = s * 1.25f
            x -= w
            scaled(c, x + w / 2, cy, st.pop(st.wifiAt, t)) { wifi(c, x + w / 2, cy, s, color) }
            x -= gap
        }
        if (st.airplane) {
            val w = s * 1.05f
            x -= w
            scaled(c, x + w / 2, cy, st.pop(st.airplaneAt, t)) { plane(c, x + w / 2, cy, s * 1.05f, color) }
            x -= gap
        }
        return if (x == right) right else x + gap
    }

    /**
     * RetroAchievements' trophy (the clock strip), [s] tall, centered on ([cx], [cy]); filled when [full] (every
     * achievement of the game unlocked). Same shape as [Icons]' "trophy", with this strip's shadow.
     */
    fun trophy(c: Canvas, cx: Float, cy: Float, s: Float, color: Int, full: Boolean) {
        val k = s / 24f
        fun x(v: Float) = cx + (v - 12f) * k
        fun y(v: Float) = cy + (v - 12f) * k
        line.color = color
        fill.color = color
        line.strokeWidth = 2.2f * k
        path.reset()
        path.moveTo(x(6.5f), y(4f))
        path.lineTo(x(17.5f), y(4f))
        path.lineTo(x(17.2f), y(8.5f))
        path.lineTo(x(15.8f), y(11.8f))
        path.lineTo(x(12f), y(14.5f))
        path.lineTo(x(8.2f), y(11.8f))
        path.lineTo(x(6.8f), y(8.5f))
        path.close()
        if (full) c.drawPath(path, fill)
        c.drawPath(path, line)
        r.set(x(3.5f), y(4.5f), x(9.5f), y(10.5f))
        c.drawArc(r, 90f, 180f, false, line)
        r.set(x(14.5f), y(4.5f), x(20.5f), y(10.5f))
        c.drawArc(r, -90f, 180f, false, line)
        c.drawLine(x(12f), y(14.5f), x(12f), y(18f), line)
        r.set(x(8f), y(18f), x(16f), y(20.5f))
        c.drawRoundRect(r, k, k, fill)
    }

    private inline fun scaled(c: Canvas, px: Float, py: Float, k: Float, draw: () -> Unit) {
        if (k == 1f) { draw(); return }
        c.save(); c.scale(k, k, px, py); draw(); c.restore()
    }

    /** Fan of 3 arcs over a dot, lit by signal. On without a network: faded, with a "!" (it doesn't move). */
    private fun wifi(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val st = SysStatus
        val base = cy + s * 0.42f
        val dim = (color and 0x00FFFFFF) or (0x55 shl 24)
        val lit = if (st.wifiConnected) st.wifiBars else -1
        line.strokeWidth = s * 0.13f
        for (i in 1..3) {
            val rad = s * (0.08f + 0.28f * i)
            line.color = if (i <= lit) color else dim
            r.set(cx - rad, base - rad, cx + rad, base + rad)
            c.drawArc(r, -135f, 90f, false, line)
        }
        fill.color = if (st.wifiConnected) color else dim
        c.drawCircle(cx, base - s * 0.04f, s * 0.1f, fill)
        if (!st.wifiConnected) {
            // On, but no network: a small "!" beside the fan
            fill.color = color
            c.drawRect(cx + s * 0.5f, base - s * 0.62f, cx + s * 0.6f, base - s * 0.26f, fill)
            c.drawCircle(cx + s * 0.55f, base - s * 0.1f, s * 0.06f, fill)
        }
    }

    /** The Bluetooth rune. Headphones connected: a dot on each side. */
    private fun bluetooth(c: Canvas, cx: Float, cy: Float, s: Float, color: Int, audio: Boolean) {
        val h = s * 0.96f
        val top = cy - h / 2
        val bot = cy + h / 2
        val a = s * 0.24f
        line.color = color
        line.strokeWidth = s * 0.11f
        path.reset()
        path.moveTo(cx - a, top + h * 0.27f)
        path.lineTo(cx + a, top + h * 0.73f)
        path.lineTo(cx, bot)
        path.lineTo(cx, top)
        path.lineTo(cx + a, top + h * 0.27f)
        path.lineTo(cx - a, top + h * 0.73f)
        c.drawPath(path, line)
        if (audio) {
            fill.color = color
            c.drawCircle(cx - a - s * 0.3f, cy, s * 0.08f, fill)
            c.drawCircle(cx + a + s * 0.3f, cy, s * 0.08f, fill)
        }
    }

    /** A plane seen from above, nose up. */
    private fun plane(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        fun p(x: Float, y: Float) = floatArrayOf(cx + x * s, cy + y * s)
        val pts = listOf(
            p(0f, -0.5f), p(0.07f, -0.42f), p(0.07f, -0.12f), p(0.5f, 0.1f), p(0.5f, 0.2f), p(0.07f, 0.07f),
            p(0.07f, 0.3f), p(0.2f, 0.4f), p(0.2f, 0.48f), p(0f, 0.42f),
        )
        path.reset()
        path.moveTo(pts[0][0], pts[0][1])
        for (q in pts.drop(1)) path.lineTo(q[0], q[1])
        for (q in pts.drop(1).reversed().drop(1)) path.lineTo(2 * cx - q[0], q[1])   // the other half
        path.close()
        fill.color = color
        c.drawPath(path, fill)
    }

    /**
     * Battery outline + fill. [h] is the body height. A charger in: green fill with a bolt, and a
     * light sweeping through while it fills up; it pops when you plug in or out. Low: red.
     * Returns the width it took (body + tip).
     */
    fun battery(c: Canvas, x: Float, cy: Float, h: Float, color: Int, p: Paint): Float {
        val st = SysStatus
        val t = SystemClock.uptimeMillis()
        val w = h * 2f
        val k = st.pop(st.batteryAt, t)
        if (k != 1f) { c.save(); c.scale(k, k, x + w / 2, cy) }
        val rad = h * 0.25f
        p.style = Paint.Style.STROKE
        p.strokeWidth = h * 0.12f
        p.color = color
        r.set(x, cy - h / 2, x + w, cy + h / 2)
        c.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.FILL
        r.set(x + w + h * 0.06f, cy - h * 0.2f, x + w + h * 0.2f, cy + h * 0.2f)
        c.drawRoundRect(r, h * 0.05f, h * 0.05f, p)
        val inset = h * 0.2f
        val inner = w - inset * 2
        val fillW = inner * (st.pct / 100f)
        p.color = when {
            st.plugged -> GREEN
            st.pct <= 15 -> RED
            else -> color
        }
        r.set(x + inset, cy - h / 2 + inset, x + inset + fillW, cy + h / 2 - inset)
        c.drawRoundRect(r, rad * 0.5f, rad * 0.5f, p)
        if (st.sweeping(t) && fillW > 0f) {
            // A light runs from the empty end to the top of the charge, again and again
            val ph = (t % SWEEP_MS) / SWEEP_MS.toFloat()
            val band = inner * 0.22f
            val bx = x + inset - band + (fillW + band) * ph
            c.save()
            c.clipRect(r)
            p.color = 0x8CFFFFFF.toInt()
            c.drawRect(bx, r.top, bx + band, r.bottom, p)
            c.restore()
        }
        if (st.plugged) {
            // Bolt in the middle, with a thin dark edge so it reads on the green and on empty
            val bh = h * 0.96f
            val bw = bh * 0.78f
            val bcx = x + w / 2
            path.reset()
            path.moveTo(bcx + bw * 0.16f, cy - bh / 2)
            path.lineTo(bcx - bw * 0.46f, cy + bh * 0.09f)
            path.lineTo(bcx - bw * 0.03f, cy + bh * 0.09f)
            path.lineTo(bcx - bw * 0.16f, cy + bh / 2)
            path.lineTo(bcx + bw * 0.46f, cy - bh * 0.11f)
            path.lineTo(bcx + bw * 0.03f, cy - bh * 0.11f)
            path.close()
            line.color = 0x99000000.toInt()
            line.strokeWidth = h * 0.08f
            c.drawPath(path, line)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawPath(path, fill)
        }
        if (k != 1f) c.restore()
        return w + h * 0.2f
    }
}
