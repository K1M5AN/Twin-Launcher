package com.twin.launcher

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Tiny UI sounds, generated in code (no audio files in the APK).
 * Each sound is a short list of (frequency Hz, seconds) notes.
 */
object Sounds {
    private const val RATE = 44100
    @Volatile private var move: AudioTrack? = null
    @Volatile private var ok: AudioTrack? = null
    @Volatile private var fav: AudioTrack? = null
    private var ready = false

    fun init() {
        if (ready) return
        ready = true
        // Made on a thread of their own: the screens don't wait for them at start (silent until they're ready)
        Thread({
            move = make(listOf(1760.0 to 0.022), 0.18f)
            ok = make(listOf(988.0 to 0.045, 1480.0 to 0.07), 0.22f)
            fav = make(listOf(1319.0 to 0.04, 1760.0 to 0.04, 2093.0 to 0.06), 0.18f)
        }, "twin-sounds").start()
    }

    fun move() = play(move)
    fun ok() = play(ok)
    fun fav() = play(fav)

    /** Sounds play on a thread of their own: each is a few calls to Android's audio service, never on the screen's thread. */
    private val player: android.os.Handler by lazy {
        android.os.HandlerThread("twin-sound-play").apply { start() }.let { android.os.Handler(it.looper) }
    }

    private fun play(t: AudioTrack?) {
        if (t == null || !LauncherState.soundOn) return
        player.post {
            try {
                t.stop()
                t.reloadStaticData()
                t.play()
            } catch (_: Throwable) { }
        }
    }

    private fun make(notes: List<Pair<Double, Double>>, volume: Float): AudioTrack? = try {
        val total = notes.sumOf { (it.second * RATE).toInt() }
        val pcm = ShortArray(total)
        var pos = 0
        for ((freq, secs) in notes) {
            val n = (secs * RATE).toInt()
            val fade = min(n / 4, (0.006 * RATE).toInt()).coerceAtLeast(1)
            for (i in 0 until n) {
                // Soft envelope so there is no click at start/end.
                val env = when {
                    i < fade -> i / fade.toDouble()
                    i > n - fade -> (n - i) / fade.toDouble()
                    else -> 1.0
                }
                val v = sin(2 * PI * freq * i / RATE) * env * volume
                pcm[pos++] = (v * Short.MAX_VALUE).toInt().toShort()
            }
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(total * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, total)
        track
    } catch (_: Throwable) {
        null
    }
}
