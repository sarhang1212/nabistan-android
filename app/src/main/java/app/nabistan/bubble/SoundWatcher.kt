package app.nabistan.bubble

import android.content.Context
import android.media.AudioRecord
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier

/**
 * Listens to the sounds around the phone (through the microphone) and reports
 * important ones: animals, car horns, bangs, music and sirens.
 */
class SoundWatcher(private val ctx: Context, private val onSound: (String) -> Unit) {
    private class Kind(val id: String, val labels: Set<String>, val min: Float)

    private val kinds = listOf(
        Kind("ambulance", setOf("Ambulance (siren)"), 0.22f),
        Kind("police", setOf("Police car (siren)"), 0.22f),
        Kind("fire", setOf("Fire engine, fire truck (siren)"), 0.22f),
        Kind("siren", setOf("Siren", "Civil defense siren", "Emergency vehicle"), 0.25f),
        Kind("bang", setOf("Gunshot, gunfire", "Machine gun", "Explosion", "Fireworks", "Firecracker", "Artillery fire", "Cap gun", "Boom"), 0.25f),
        Kind("alarm", setOf("Smoke detector, smoke alarm", "Fire alarm", "Alarm", "Alarm clock", "Buzzer"), 0.3f),
        Kind("horn", setOf("Vehicle horn, car horn, honking", "Air horn, truck horn", "Car alarm", "Toot", "Bicycle bell"), 0.25f),
        Kind("baby", setOf("Baby cry, infant cry"), 0.3f),
        Kind("door", setOf("Doorbell", "Ding-dong", "Knock"), 0.3f),
        Kind("dog", setOf("Dog", "Bark", "Bow-wow", "Yip", "Howl", "Growling", "Whimper (dog)"), 0.3f),
        Kind("cat", setOf("Cat", "Meow", "Purr", "Caterwaul", "Hiss"), 0.3f),
        Kind("music", setOf("Music", "Singing", "Musical instrument", "Song"), 0.45f)
    )
    private val byLabel = HashMap<String, Kind>().also { m -> for (k in kinds) for (l in k.labels) m.putIfAbsent(l, k) }

    private var classifier: AudioClassifier? = null
    private var tensor: TensorAudio? = null
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val lock = Any()
    @Volatile private var running = false
    private val lastShown = HashMap<String, Long>()
    private val streak = HashMap<String, Int>()

    /** [ownMic]: open the microphone ourselves; otherwise samples arrive through [feed]. */
    fun start(ownMic: Boolean): Boolean {
        try {
            val opts = AudioClassifier.AudioClassifierOptions.builder().setMaxResults(10).setScoreThreshold(0.1f).build()
            val c = AudioClassifier.createFromFileAndOptions(ctx, "web/mp/yamnet.tflite", opts)
            classifier = c
            tensor = c.createInputTensorAudio()
            if (ownMic) {
                val r = c.createAudioRecord()
                r.startRecording()
                record = r
            }
        } catch (e: Throwable) {
            stop()
            return false
        }
        running = true
        thread = Thread({ loop() }, "nabistan-sounds").also { it.start() }
        return true
    }

    /** Microphone samples (16 kHz) when the speech listener already owns the microphone. */
    fun feed(samples: ShortArray, n: Int) {
        if (!running || record != null) return
        synchronized(lock) { try { tensor?.load(samples, 0, n) } catch (_: Throwable) {} }
    }

    private fun loop() {
        while (running) {
            try { Thread.sleep(500) } catch (_: InterruptedException) { return }
            val c = classifier ?: return
            val t = tensor ?: return
            val found = HashMap<String, Float>()
            try {
                synchronized(lock) {
                    record?.let { t.load(it) }
                    val res = c.classify(t)
                    if (res.isNotEmpty()) for (cat in res[0].categories) {
                        val k = byLabel[cat.label] ?: continue
                        if (cat.score >= k.min) found[k.id] = maxOf(found[k.id] ?: 0f, cat.score)
                    }
                }
            } catch (_: Throwable) { continue }
            // a specific siren wins over the general one
            if (found.containsKey("ambulance") || found.containsKey("police") || found.containsKey("fire")) found.remove("siren")
            val now = System.currentTimeMillis()
            for (k in kinds) {
                val s = found[k.id]
                if (s == null) { streak[k.id] = 0; continue }
                val n = (streak[k.id] ?: 0) + 1
                streak[k.id] = n
                // heard twice in a row (or very clearly once), and not shown in the last 8 seconds
                if ((n >= 2 || s > 0.6f) && now - (lastShown[k.id] ?: 0L) > 8000) {
                    lastShown[k.id] = now
                    onSound(k.id)
                    break
                }
            }
        }
    }

    fun stop() {
        running = false
        try { thread?.interrupt() } catch (_: Throwable) {}
        try { record?.stop() } catch (_: Throwable) {}
        try { record?.release() } catch (_: Throwable) {}
        record = null
        try { classifier?.close() } catch (_: Throwable) {}
        classifier = null
    }
}
