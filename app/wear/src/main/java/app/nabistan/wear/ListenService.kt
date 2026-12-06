package app.nabistan.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier

/**
 * Listens through the watch's own microphone (no phone needed), recognises sounds with the
 * same on-device model as the phone app, and taps your wrist: long buzzes for danger, short for home.
 */
class ListenService : Service() {
    companion object {
        @Volatile var running = false
        /** the watch screen listens to this to show the newest sound */
        @Volatile var onHeard: ((Kind) -> Unit)? = null
        @Volatile var last: Kind? = null
        @Volatile var lastAt = 0L
        /** loudness of the last 48 tenths of a second (0..1), for the moving sound wave on the watch face */
        val levels = FloatArray(48)
        @Volatile var levelPos = 0
        /** a sound on the radar: what, when, how loud it was (0..1 — loud = probably near) */
        class Blip(val id: String, val t: Long, val lv: Float)
        val blips = ArrayList<Blip>()
        /** loudness at this moment: the loudest of the last half second */
        fun loudNow(): Float { var m = 0f; for (i in 1..5) m = maxOf(m, levels[((levelPos - i) % levels.size + levels.size) % levels.size]); return m }
        fun start(c: Context) = c.startForegroundService(Intent(c, ListenService::class.java))
        fun stop(c: Context) = c.stopService(Intent(c, ListenService::class.java))
        fun prefs(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
        /** "all" = danger + home sounds, "urgent" = danger only */
        fun mode(c: Context) = prefs(c).getString("mode", "all") ?: "all"
    }

    private var record: AudioRecord? = null
    private var classifier: AudioClassifier? = null
    private var tensor: TensorAudio? = null
    private var thread: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var alive = false
    private val lastShown = HashMap<String, Long>()
    private val streak = HashMap<String, Int>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (alive) return START_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("listen", Sounds.t("گوێگرتن", "Listening", "الاستماع"), NotificationManager.IMPORTANCE_LOW))
        val alerts = NotificationChannel("sounds", Sounds.t("دەنگە گرنگەکان", "Important sounds", "الأصوات المهمة"), NotificationManager.IMPORTANCE_HIGH)
        alerts.setSound(null, null); alerts.enableVibration(false)   // we vibrate ourselves, with our own patterns
        nm.createNotificationChannel(alerts)
        val open = PendingIntent.getActivity(this, 0, Intent(this, WatchActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "listen").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Nabistan").setContentText(Sounds.t("گوێ لە دەوروبەر دەگرێت", "Listening around you", "يستمع لما حولك"))
            .setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        if (!begin()) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    private fun begin(): Boolean {
        try {
            val opts = AudioClassifier.AudioClassifierOptions.builder().setMaxResults(30).setScoreThreshold(0.05f).build()
            val c = AudioClassifier.createFromFileAndOptions(this, "yamnet.tflite", opts)
            classifier = c; tensor = c.createInputTensorAudio()
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, 32000))
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
            r.startRecording(); record = r
        } catch (e: Throwable) { return false }
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nabistan:listen").also { it.acquire() }
        alive = true; running = true
        thread = Thread({ loop() }, "listen").also { it.start() }
        Link.sendState(this, true); Link.sendCfg(this)
        return true
    }

    private fun loop() {
        val buf = ShortArray(8000)          // half a second for the sound model
        val chunk = 1600                    // read a tenth of a second at a time, so the wave on screen moves smoothly
        var pos = 0
        val r = record ?: return; val c = classifier ?: return; val t = tensor ?: return
        var beat = System.currentTimeMillis()
        while (alive) {
            if (System.currentTimeMillis() - beat > 60_000) { beat = System.currentTimeMillis(); Link.sendState(this, true) }   // "still listening"
            val n = try { r.read(buf, pos, minOf(chunk, buf.size - pos)) } catch (_: Exception) { -1 }
            if (n <= 0) { try { Thread.sleep(100) } catch (_: InterruptedException) { return }; continue }
            var sum = 0.0
            for (i in pos until pos + n) { val v = buf[i] / 32768.0; sum += v * v }
            val rms = Math.sqrt(sum / n).toFloat()
            levels[levelPos % levels.size] = (Math.log10(1.0 + rms * 60.0) / Math.log10(61.0)).toFloat().coerceIn(0f, 1f)
            levelPos++
            if (levelPos % 5 == 0 && Link.liveWanted()) Link.sendLevels(this, FloatArray(5) { levels[((levelPos - 5 + it) % levels.size + levels.size) % levels.size] })
            pos += n
            if (pos < buf.size) continue
            pos = 0
            val found = HashMap<String, Float>()
            try {
                t.load(buf, 0, buf.size)
                val res = c.classify(t)
                if (res.isNotEmpty()) for (cat in res[0].categories) {
                    val k = Sounds.byLabel[cat.label] ?: continue
                    if (cat.score >= k.min * Cfg.factor(this)) found[k.id] = maxOf(found[k.id] ?: 0f, cat.score)
                }
            } catch (_: Throwable) { continue }
            val urgentOnly = mode(this) == "urgent"
            val off = Cfg.off(this); val f = Cfg.factor(this)
            val now = System.currentTimeMillis()
            for (k in Sounds.kinds) {
                val s = found[k.id]
                if (s == null || (urgentOnly && !k.urgent) || k.id in off) { streak[k.id] = 0; continue }
                val cnt = (streak[k.id] ?: 0) + 1
                streak[k.id] = cnt
                val gap = if (k.id == "speech") 60_000 else 15_000
                if ((cnt >= 2 || s > maxOf(0.45f, k.min * 1.7f * f)) && now - (lastShown[k.id] ?: 0L) > gap) {
                    lastShown[k.id] = now
                    heard(k)
                    break
                }
            }
        }
    }

    private fun heard(k: Kind) {
        last = k; lastAt = System.currentTimeMillis()
        val lv = loudNow()
        synchronized(blips) { blips.add(Blip(k.id, lastAt, lv)); while (blips.size > 30) blips.removeAt(0) }
        WLog.add(this, k.id, lastAt, lv)     // for the watch dashboard
        WAlerts.fire(this, k.urgent)     // vibration pattern, strength and tone as chosen in settings
        // a full-screen card with the sound, and a notification that stays in the list
        val show = Intent(this, AlertActivity::class.java).putExtra("id", k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, k.id.hashCode(), show, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            val n = Notification.Builder(this, "sounds").setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(k.emoji + " " + k.name()).setContentText(Sounds.t("دەنگێک لە دەوروبەرت", "A sound near you", "صوت بالقرب منك"))
                .setCategory(if (k.urgent) Notification.CATEGORY_ALARM else Notification.CATEGORY_EVENT)
                .setColor(k.color).setContentIntent(pi)
                .apply { val sc = Cfg.screen(this@ListenService); if (sc == "all" || (sc == "urgent" && k.urgent)) setFullScreenIntent(pi, true) }
                .setAutoCancel(true).setTimeoutAfter(120_000).build()
            getSystemService(NotificationManager::class.java).notify(10 + (k.id.hashCode() and 0xff), n)
        } catch (_: Exception) {}
        Link.send(this, k, lv)
        onHeard?.invoke(k)
    }

    override fun onDestroy() {
        alive = false; running = false
        Link.sendState(this, false); Link.sendCfg(this)
        try { thread?.interrupt() } catch (_: Exception) {}
        try { record?.stop(); record?.release() } catch (_: Exception) {}
        try { classifier?.close() } catch (_: Exception) {}
        try { wake?.release() } catch (_: Exception) {}
        record = null; classifier = null
        super.onDestroy()
    }
}
