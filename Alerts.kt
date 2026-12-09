package app.nabistan.bubble

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Which sounds you want to know about and how you are told: one setting shared by the app page and the bubble.
 * Stored as JSON: {"set":{"dog":false,...}, "style":{"vibU":"alarm","vibN":"double","toneU":"off",...}}
 */
object SoundPrefs {
    private fun p(c: Context) = c.getSharedPreferences("nabistan", Context.MODE_PRIVATE)
    @Volatile private var cache: JSONObject? = null

    fun json(c: Context): JSONObject = cache ?: try { JSONObject(p(c).getString("snd_cfg", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }.also { cache = it }
    fun save(c: Context, s: String) {
        val o = try { JSONObject(s) } catch (_: Exception) { return }
        cache = o
        p(c).edit().putString("snd_cfg", o.toString()).apply()
    }
    fun isOn(c: Context, id: String): Boolean {
        val set = json(c).optJSONObject("set")
        return if (set != null && set.has(id)) set.optBoolean(id) else SoundCat.byId[id]?.on ?: true
    }
    /** switches a whole group on or off (the bubble settings' group boxes) */
    fun setMany(c: Context, ids: List<String>, on: Boolean) {
        val o = JSONObject(json(c).toString())
        val set = o.optJSONObject("set") ?: JSONObject().also { o.put("set", it) }
        for (id in ids) set.put(id, on)
        save(c, o.toString())
    }
    fun style(c: Context, k: String, def: String): String = json(c).optJSONObject("style")?.optString(k, def)?.ifEmpty { def } ?: def
}

/** Vibration patterns, tones and the camera light used for a sound alert (also on the watch, with the same names). */
object Alerts {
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

    /** blinks the camera light: seen from across the room */
    fun torch(c: Context, urgent: Boolean) {
        try {
            val cm = c.getSystemService(CameraManager::class.java) ?: return
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
            val n = if (urgent) 6 else 3
            for (i in 0 until n * 2) main.postDelayed({ try { cm.setTorchMode(id, i % 2 == 0) } catch (_: Exception) {} }, i * 180L)
            main.postDelayed({ try { cm.setTorchMode(id, false) } catch (_: Exception) {} }, n * 2 * 180L + 50)
        } catch (_: Exception) {}
    }

    /** everything the person chose for one sound (vibration, tone, light) */
    fun fire(c: Context, urgent: Boolean) {
        val s = SoundPrefs
        vibrate(c, s.style(c, if (urgent) "vibU" else "vibN", if (urgent) "alarm" else "double"), s.style(c, "str", "strong"))
        tone(c, s.style(c, if (urgent) "toneU" else "toneN", "off"), (s.style(c, "vol", "70").toFloatOrNull() ?: 70f) / 100f, urgent)
        val t = s.style(c, "torch", "off")
        if (t == "all" || (t == "urgent" && urgent)) torch(c, urgent)
    }
}

/** Every sound alert with its time and where it was heard (phone or watch): the dashboard reads this. Keeps 30 days, at most 3000. */
object SoundLog {
    private fun p(c: Context) = c.getSharedPreferences("soundlog", Context.MODE_PRIVATE)
    @Synchronized fun add(c: Context, id: String, src: String, urgent: Boolean, t: Long = System.currentTimeMillis(), lv: Float = -1f) {
        val a = try { org.json.JSONArray(p(c).getString("log", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        a.put(JSONObject().put("t", t).put("id", id).put("src", src).put("u", urgent).apply { if (lv >= 0f) put("lv", lv.toDouble()) })
        save(c, a)
    }
    /** the watch's own log, added without doubles (same sound at the same moment = one entry) */
    @Synchronized fun mergeWatch(c: Context, w: org.json.JSONArray) {
        val a = try { org.json.JSONArray(p(c).getString("log", "[]")) } catch (_: Exception) { org.json.JSONArray() }
        val have = HashSet<String>()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("src") == "watch") have.add(o.optString("id") + "|" + o.optLong("t") / 2000) }
        val list = ArrayList<JSONObject>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { list.add(it) }
        for (i in 0 until w.length()) {
            val o = w.optJSONObject(i) ?: continue
            val id = o.optString("id"); val t = o.optLong("t")
            if (!have.add(id + "|" + t / 2000)) continue
            list.add(JSONObject().put("t", t).put("id", id).put("src", "watch").put("u", SoundCat.byId[id]?.urgent == true).put("lv", o.optDouble("lv", -1.0)))
        }
        list.sortBy { it.optLong("t") }
        save(c, org.json.JSONArray().also { out -> list.forEach { out.put(it) } })
    }
    private fun save(c: Context, a: org.json.JSONArray) {
        val cut = System.currentTimeMillis() - 30L * 86_400_000
        val out = org.json.JSONArray()
        for (i in maxOf(0, a.length() - 3000) until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optLong("t") >= cut) out.put(o) }
        p(c).edit().putString("log", out.toString()).apply()
    }
    fun json(c: Context): String = p(c).getString("log", "[]") ?: "[]"
    fun clear(c: Context) = p(c).edit().remove("log").apply()
}
