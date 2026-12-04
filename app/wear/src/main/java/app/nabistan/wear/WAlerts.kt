package app.nabistan.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Vibration patterns, tones and the camera light used for a sound alert (also on the watch, with the same names). */
object WAlerts {
    private val main = Handler(Looper.getMainLooper())

    /** (milliseconds, strength 0..1); strength 0 = pause */
    val patterns: Map<String, List<Pair<Long, Float>>> = mapOf(
        "tap" to listOf(70L to 1f),
        "double" to listOf(90L to 1f, 120L to 0f, 90L to 1f),
        "heart" to listOf(110L to 1f, 90L to 0f, 170L to 0.8f, 520L to 0f, 110L to 1f, 90L to 0f, 170L to 0.8f),
        "wave" to listOf(160L to 0.25f, 160L to 0.5f, 160L to 0.8f, 220L to 1f, 160L to 0.8f, 160L to 0.5f, 160L to 0.25f),
        "long" to listOf(1000L to 1f),
        "sos" to listOf(120L to 1f, 120L to 0f, 120L to 1f, 120L to 0f, 120L to 1f, 260L to 0f, 380L to 1f, 140L to 0f, 380L to 1f, 140L to 0f, 380L to 1f, 260L to 0f, 120L to 1f, 120L to 0f, 120L to 1f, 120L to 0f, 120L to 1f),
        "alarm" to listOf(450L to 1f, 150L to 0f, 450L to 1f, 150L to 0f, 800L to 1f),
    )

    fun vibrate(c: Context, name: String, strength: String) {
        val pat = patterns[name] ?: return
        val k = when (strength) { "soft" -> 0.35f; "mid" -> 0.68f; else -> 1f }
        val times = LongArray(pat.size + 1); val amps = IntArray(pat.size + 1)
        pat.forEachIndexed { i, (ms, a) -> times[i + 1] = ms; amps[i + 1] = if (a <= 0f) 0 else (a * k * 255).toInt().coerceIn(1, 255) }
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
                    else @Suppress("DEPRECATION") c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (v.hasAmplitudeControl()) v.vibrate(VibrationEffect.createWaveform(times, amps, -1))
            else v.vibrate(VibrationEffect.createWaveform(times, -1))
        } catch (_: Exception) {}
    }

    /** a short synthesized sound: no files, the same on every phone */
    fun tone(c: Context, name: String, volume: Float, urgent: Boolean) {
        if (name == "off" || volume <= 0f) return
        Thread {
            try {
                val sr = 22050
                val pcm = synth(name, sr) ?: return@Thread
                val buf = ShortArray(pcm.size) { (pcm[it].coerceIn(-1f, 1f) * 32767 * min(1f, volume)).toInt().toShort() }
                val attrs = AudioAttributes.Builder().setUsage(if (urgent) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                val t = AudioTrack.Builder().setAudioAttributes(attrs)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(buf.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                t.write(buf, 0, buf.size); t.play()
                Thread.sleep(buf.size * 1000L / sr + 150); t.release()
            } catch (_: Throwable) {}
        }.start()
    }

    fun synth(name: String, sr: Int): FloatArray? {
        val out = ArrayList<Float>()
        fun note(f0: Float, f1: Float, sec: Float, decay: Float, harm: Boolean = false, gap: Float = 0f) {
            val n = (sec * sr).toInt(); var ph = 0.0
            for (i in 0 until n) {
                val x = i.toFloat() / n; val f = f0 + (f1 - f0) * x
                ph += 2 * PI * f / sr
                val env = min(1f, i / (0.006f * sr)) * exp(-decay * x)
                var v = sin(ph).toFloat()
                if (harm) v = 0.6f * v + 0.25f * sin(2.76 * ph).toFloat() + 0.15f * sin(5.4 * ph).toFloat()
                out += v * env * 0.85f
            }
            repeat((gap * sr).toInt()) { out += 0f }
        }
        when (name) {
            "chime" -> { note(880f, 880f, 0.32f, 4f, gap = 0.02f); note(660f, 660f, 0.5f, 4f) }
            "bell" -> note(1318f, 1318f, 1.1f, 5f, harm = true)
            "beep" -> repeat(3) { note(1000f, 1000f, 0.1f, 0.5f, gap = 0.08f) }
            "soft" -> note(520f, 560f, 0.28f, 3f)
            "alarm" -> repeat(2) { note(620f, 1240f, 0.55f, 0.2f, gap = 0.05f) }
            "bird" -> repeat(3) { note(2200f, 3600f, 0.09f, 1f, gap = 0.06f) }
            else -> return null
        }
        return out.toFloatArray()
    }

    /** everything chosen for one sound on the watch */
    fun fire(c: Context, urgent: Boolean) {
        vibrate(c, Cfg.get(c, if (urgent) "vibU" else "vibN", if (urgent) "alarm" else "double"), Cfg.get(c, "str", "strong"))
        tone(c, Cfg.get(c, if (urgent) "toneU" else "toneN", "off"), (Cfg.get(c, "vol", "70").toFloatOrNull() ?: 70f) / 100f, urgent)
    }
    fun preview(c: Context, kind: String, value: String) {
        if (kind == "vib") vibrate(c, value, Cfg.get(c, "str", "strong"))
        else if (kind == "tone") tone(c, value, (Cfg.get(c, "vol", "70").toFloatOrNull() ?: 70f) / 100f, false)
    }
}
