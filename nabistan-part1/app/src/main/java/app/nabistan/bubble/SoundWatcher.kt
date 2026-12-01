package app.nabistan.bubble

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.task.audio.classifier.AudioClassifier

/**
 * Listens to the sounds around the phone (through the microphone) and reports
 * important ones: gunfire and bangs, sirens and alarms, animals, nature, vehicles and music.
 */
class SoundWatcher(
    private val ctx: Context,
    private val onSound: (String) -> Unit,
    /** about how many different people are talking right now (0 = nobody, up to 4) */
    private val onVoices: ((Int) -> Unit)? = null,
) {
    private class Kind(val id: String, val labels: Set<String>, val min: Float)

    // order = priority: the first kind heard in a check is the one shown
    private val kinds = listOf(
        // weapons and bangs
        Kind("machinegun", setOf("Machine gun"), 0.19f),
        Kind("gun", setOf("Gunshot, gunfire", "Cap gun"), 0.19f),
        Kind("explosion", setOf("Explosion", "Artillery fire", "Boom"), 0.19f),
        Kind("fireworks", setOf("Fireworks", "Firecracker"), 0.21f),
        // emergencies
        Kind("ambulance", setOf("Ambulance (siren)"), 0.17f),
        Kind("police", setOf("Police car (siren)"), 0.17f),
        Kind("fire", setOf("Fire engine, fire truck (siren)"), 0.17f),
        Kind("siren", setOf("Siren", "Civil defense siren", "Emergency vehicle"), 0.19f),
        Kind("alarm", setOf("Smoke detector, smoke alarm", "Fire alarm", "Alarm", "Alarm clock", "Buzzer"), 0.22f),
        Kind("shatter", setOf("Shatter", "Glass", "Smash, crash", "Breaking"), 0.22f),
        Kind("scream", setOf("Screaming", "Yell", "Children shouting", "Shout"), 0.26f),
        Kind("baby", setOf("Baby cry, infant cry"), 0.22f),
        // home and street
        Kind("door", setOf("Doorbell", "Ding-dong"), 0.22f),
        // household: doors, keys, kitchen and machines
        Kind("knock", setOf("Knock", "Tap"), 0.22f),
        Kind("doorclose", setOf("Door", "Slam", "Sliding door", "Creak", "Squeak"), 0.22f),
        Kind("cupboard", setOf("Cupboard open or close", "Drawer open or close"), 0.22f),
        Kind("keys", setOf("Keys jangling"), 0.22f),
        Kind("microwave", setOf("Microwave oven"), 0.26f),
        Kind("kettle", setOf("Boiling", "Steam whistle", "Whistle", "Steam"), 0.26f),
        Kind("blender", setOf("Blender"), 0.26f),
        Kind("vacuum", setOf("Vacuum cleaner"), 0.26f),
        Kind("hairdryer", setOf("Hair dryer"), 0.26f),
        Kind("tap", setOf("Water tap, faucet", "Sink (filling or washing)", "Bathtub (filling or washing)", "Pour"), 0.26f),
        Kind("toilet", setOf("Toilet flush"), 0.26f),
        Kind("kitchen", setOf("Dishes, pots, and pans", "Cutlery, silverware", "Chopping (food)", "Frying (food)", "Chop"), 0.26f),
        Kind("sewing", setOf("Sewing machine"), 0.26f),
        Kind("shaver", setOf("Electric shaver, electric razor", "Electric toothbrush"), 0.26f),
        Kind("fan", setOf("Mechanical fan", "Air conditioning"), 0.30f),
        Kind("steps", setOf("Walk, footsteps"), 0.30f),
        Kind("clock", setOf("Clock", "Tick", "Tick-tock"), 0.34f),
        Kind("phone", setOf("Telephone bell ringing", "Ringtone", "Telephone"), 0.22f),
        Kind("horn", setOf("Vehicle horn, car horn, honking", "Air horn, truck horn", "Car alarm", "Toot", "Bicycle bell", "Honk"), 0.19f),
        Kind("motorcycle", setOf("Motorcycle"), 0.26f),
        Kind("plane", setOf("Aircraft", "Helicopter", "Jet engine", "Fixed-wing aircraft, airplane", "Aircraft engine"), 0.26f),
        Kind("train", setOf("Train", "Train horn", "Train whistle", "Rail transport", "Railroad car, train wagon"), 0.26f),
        // animals
        Kind("dog", setOf("Dog", "Bark", "Bow-wow", "Yip", "Howl", "Growling", "Whimper (dog)"), 0.22f),
        Kind("cat", setOf("Cat", "Meow", "Purr", "Caterwaul"), 0.22f),
        Kind("rooster", setOf("Chicken, rooster", "Crowing, cock-a-doodle-doo", "Cluck", "Fowl", "Duck", "Quack", "Goose"), 0.22f),
        Kind("farm", setOf("Livestock, farm animals, working animals", "Cattle, bovinae", "Moo", "Sheep", "Goat", "Bleat", "Horse", "Neigh, whinny"), 0.22f),
        Kind("bird", setOf("Bird", "Bird vocalization, bird call, bird song", "Chirp, tweet", "Pigeon, dove", "Coo", "Crow", "Caw", "Owl", "Hoot", "Squawk"), 0.22f),
        Kind("insect", setOf("Insect", "Cricket", "Mosquito", "Bee, wasp, etc.", "Buzz", "Fly, housefly"), 0.26f),
        Kind("frog", setOf("Frog", "Croak"), 0.26f),
        // nature
        Kind("thunder", setOf("Thunder", "Thunderstorm"), 0.22f),
        Kind("rain", setOf("Rain", "Raindrop", "Rain on surface"), 0.26f),
        Kind("wind", setOf("Wind", "Rustling leaves"), 0.30f),
        Kind("sea", setOf("Ocean", "Waves, surf"), 0.26f),
        Kind("water", setOf("Stream", "Waterfall", "Water"), 0.30f),
        Kind("flame", setOf("Fire", "Crackle"), 0.30f),
        Kind("typing", setOf("Typing", "Computer keyboard", "Typewriter"), 0.22f),
        Kind("crowd", setOf("Crowd", "Chatter", "Hubbub, speech noise, speech babble", "Children playing", "Cheering"), 0.22f),
        Kind("speech", setOf("Speech", "Conversation", "Narration, monologue", "Male speech, man speaking", "Female speech, woman speaking", "Child speech, kid speaking"), 0.38f),
        Kind("music", setOf("Music", "Singing", "Musical instrument", "Song"), 0.34f)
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
    private val talkLabels = setOf("Speech", "Conversation", "Narration, monologue", "Male speech, man speaking",
        "Female speech, woman speaking", "Child speech, kid speaking")
    private val crowdLabels = setOf("Crowd", "Chatter", "Hubbub, speech noise, speech babble")
    /** recent voice pitches (time, octave) from the last few seconds */
    private val pitches = ArrayDeque<Pair<Long, Double>>()
    private var quiet = 0

    /* The phone's own sound (a video playing on the speaker) also reaches the microphone.
       When the bubble listens to the apps, the same YAMNet model also checks that app sound:
       whatever is heard there at the same moment is the phone, not the world outside. */
    private var ref: TensorAudio? = null
    @Volatile private var refFed = 0L
    /** last time the captured app sound was actually audible */
    @Volatile private var refLoudAt = 0L
    private val refSeen = HashMap<String, Long>()
    private var refTalkAt = 0L
    private val am = ctx.getSystemService(AudioManager::class.java)
    /** true while the phone's speaker is muted (or headphones are on): then the mic can't hear the phone, so nothing is filtered */
    @Volatile var phoneSilent = false
    /** true when the microphone is clearly louder than the phone's own sound can explain: someone outside is making it */
    @Volatile var outsideNow = false
    /** how much of the phone's sound normally reaches the mic (learned: a low percentile of mic/app loudness) */
    private val leakRatios = ArrayDeque<Double>()

    /** Sound of the videos/apps (16 kHz), used to tell the phone's own sounds apart from outside ones. */
    fun feedRef(samples: ShortArray, n: Int) {
        if (!running) return
        synchronized(lock) {
            try {
                if (ref == null) ref = classifier?.createInputTensorAudio()
                ref?.load(samples, 0, n)
                refFed = System.currentTimeMillis()
                var sum = 0.0
                for (i in 0 until n) { val v = samples[i].toDouble(); sum += v * v }
                if (n > 0 && Math.sqrt(sum / n) > 200) refLoudAt = refFed
            } catch (_: Throwable) {}
        }
    }

    /** Headphones or a Bluetooth speaker/headset: the phone's sound does not come out of its own speaker. */
    private fun headphones(): Boolean = try {
        val types = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* BLE headset */)
        am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in types } == true
    } catch (_: Throwable) { false }

    /** [ownMic]: open the microphone ourselves; otherwise samples arrive through [feed]. */
    fun start(ownMic: Boolean): Boolean {
        try {
            // many results: with speech or music playing, the important sound is often not in the top ten
            val opts = AudioClassifier.AudioClassifierOptions.builder().setMaxResults(40).setScoreThreshold(0.04f).build()
            val c = AudioClassifier.createFromFileAndOptions(ctx, "web/mp/yamnet.tflite", opts)
            classifier = c
            tensor = c.createInputTensorAudio()
            if (ownMic) {
                // the raw microphone: no voice filters, which would remove exactly the sounds we look for
                record = openMic() ?: throw IllegalStateException("mic")
                record!!.startRecording()
                micThread = Thread({ micLoop() }, "nabistan-sounds-mic").also { it.start() }
            }
        } catch (e: Throwable) {
            stop()
            return false
        }
        running = true
        thread = Thread({ loop() }, "nabistan-sounds").also { it.start() }
        return true
    }

    private var micThread: Thread? = null

    @android.annotation.SuppressLint("MissingPermission")
    private fun openMic(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val am2 = ctx.getSystemService(AudioManager::class.java)
        val raw = am2?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        for (src in listOfNotNull(if (raw) android.media.MediaRecorder.AudioSource.UNPROCESSED else null, android.media.MediaRecorder.AudioSource.MIC)) {
            try {
                val r = AudioRecord(src, 16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, 32000))
                if (r.state == AudioRecord.STATE_INITIALIZED) return r
                r.release()
            } catch (_: Throwable) {}
        }
        return null
    }

    private fun micLoop() {
        val buf = ShortArray(1600)
        while (running) {
            val r = record ?: return
            val n = try { r.read(buf, 0, buf.size) } catch (_: Throwable) { -1 }
            if (n < 0) return
            if (n > 0) load(buf, n)
        }
    }

    /** Microphone samples (16 kHz) when the speech listener already owns the microphone. */
    fun feed(samples: ShortArray, n: Int) {
        if (!running || record != null) return
        load(samples, n)
    }

    /* far-away sounds are quiet on a phone mic: bring the level up (at most 6×) so the model can hear them */
    private var gain = 1.0
    private val boosted = ShortArray(4096)
    private fun load(samples: ShortArray, n0: Int) {
        val n = minOf(n0, boosted.size)
        var sum = 0.0
        for (i in 0 until n) { val v = samples[i].toDouble(); sum += v * v }
        val rms = if (n > 0) Math.sqrt(sum / n) else 0.0
        val want = if (rms < 30) 1.0 else (1800.0 / rms).coerceIn(1.0, 6.0)
        gain += (want - gain) * 0.25
        for (i in 0 until n) boosted[i] = (samples[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
        synchronized(lock) { try { tensor?.load(boosted, 0, n) } catch (_: Throwable) {} }
    }

    private fun loop() {
        while (running) {
            try { Thread.sleep(500) } catch (_: InterruptedException) { return }
            val c = classifier ?: return
            val t = tensor ?: return
            val found = HashMap<String, Float>()
            var talk = 0f
            var crowd = 0f
            val now0 = System.currentTimeMillis()
            try {
                synchronized(lock) {
                    val res = c.classify(t)
                    if (res.isNotEmpty()) for (cat in res[0].categories) {
                        if (cat.label in talkLabels) talk = maxOf(talk, cat.score)
                        if (cat.label in crowdLabels) crowd = maxOf(crowd, cat.score)
                    }
                    // what the videos/apps are playing right now
                    val rt = ref
                    if (rt != null && now0 - refFed < 1000) {
                        val rr = c.classify(rt)
                        if (rr.isNotEmpty()) for (cat in rr[0].categories) {
                            val k = byLabel[cat.label]
                            if (k != null && cat.score >= k.min * 0.6f) refSeen[k.id] = now0
                            if ((cat.label in talkLabels || cat.label in crowdLabels) && cat.score >= 0.2f) refTalkAt = now0
                        }
                    }
                    // compare loudness: the phone's own sound reaches the mic at a steady share; more than that is from outside
                    outsideNow = false
                    if (rt != null && now0 - refFed < 1000) {
                        val micR = rmsTail(t.tensorBuffer.floatArray)
                        val refR = rmsTail(rt.tensorBuffer.floatArray)
                        if (refR > 0.01) {
                            leakRatios.addLast(micR / refR)
                            while (leakRatios.size > 40) leakRatios.removeFirst()
                        }
                        val leak = if (leakRatios.size >= 6) leakRatios.sorted()[leakRatios.size / 4] else 0.6
                        outsideNow = micR > 0.012 && micR > 2.2 * leak * refR + 0.006
                    }
                    if (!phoneSilent && !outsideNow && now0 - refTalkAt < 2500) { talk = 0f; crowd = 0f }
                    if (onVoices != null && (talk >= 0.3f || crowd >= 0.3f)) addPitches(t.tensorBuffer.floatArray, now0)
                    if (res.isNotEmpty()) for (cat in res[0].categories) {
                        val k = byLabel[cat.label] ?: continue
                        if (cat.score >= k.min) found[k.id] = maxOf(found[k.id] ?: 0f, cat.score)
                    }
                }
            } catch (_: Throwable) { continue }
            // drop what the phone itself is playing
            if (!phoneSilent && !outsideNow) found.keys.removeAll { now0 - (refSeen[it] ?: 0L) < 2500 }
            // no copy of the phone's sound to compare with, but something plays on its speaker: don't trust the mic
            // (also when an app refuses to share its sound, so its copy stays silent while the speaker plays)
            val leak = !phoneSilent && now0 - refLoudAt > 2000 && am?.isMusicActive == true && !headphones()
            if (leak) { found.clear(); talk = 0f; crowd = 0f }
            if (onVoices != null) {
                val people = when {
                    crowd >= 0.3f -> 4
                    talk >= 0.3f -> countVoices()
                    else -> 0
                }
                // keep the sign for a moment through short pauses
                if (people == 0) { quiet++; if (quiet >= 3) { pitches.clear(); onVoices.invoke(0) } }
                else { quiet = 0; onVoices.invoke(people) }
            }
            // a specific siren wins over the general one
            if (found.containsKey("ambulance") || found.containsKey("police") || found.containsKey("fire")) found.remove("siren")
            if (found.containsKey("machinegun")) found.remove("gun")
            if (found.containsKey("thunder")) found.remove("rain")
            if (found.containsKey("crowd")) found.remove("speech")
            val now = System.currentTimeMillis()
            for (k in kinds) {
                val s = found[k.id]
                if (s == null) { streak[k.id] = 0; continue }
                val n = (streak[k.id] ?: 0) + 1
                streak[k.id] = n
                // heard twice in a row (or clearly once), and not shown in the last 8 seconds
                if ((n >= 2 || s > maxOf(0.4f, k.min * 1.6f)) && now - (lastShown[k.id] ?: 0L) > 8000) {
                    lastShown[k.id] = now
                    onSound(k.id)
                    break
                }
            }
        }
    }

    /** Loudness of the newest half second. */
    private fun rmsTail(buf: FloatArray): Double {
        val a = maxOf(0, buf.size - 8000)
        var e = 0.0
        for (i in a until buf.size) e += buf[i] * buf[i]
        return Math.sqrt(e / maxOf(1, buf.size - a))
    }

    /** Finds the voice pitch in short pieces of the newest half second. */
    private fun addPitches(buf: FloatArray, now: Long) {
        val n = 640 // 40 ms
        var i = maxOf(0, buf.size - 8000)
        while (i + n <= buf.size) {
            var e = 0.0
            for (k in i until i + n) e += buf[k] * buf[k]
            if (Math.sqrt(e / n) > 0.012) {
                var best = 0.0
                var lag = 0
                for (l in 40..213) { // 75–400 Hz
                    var sum = 0.0
                    for (k in i until i + n - l) sum += buf[k] * buf[k + l]
                    val r = sum / e
                    if (r > best) { best = r; lag = l }
                }
                if (best > 0.45 && lag > 0) pitches.addLast(now to Math.log(16000.0 / lag) / Math.log(2.0))
            }
            i += n
        }
        while (pitches.isNotEmpty() && now - pitches.first().first > 6000) pitches.removeFirst()
    }

    /** Groups the recent pitches: clearly separate groups are probably different people (1..4). */
    private fun countVoices(): Int {
        if (pitches.size < 8) return 1
        val v = pitches.map { it.second }.sorted()
        var groups = 0
        var size = 1
        for (k in 1 until v.size) {
            if (v[k] - v[k - 1] > 0.22) { if (size >= 5) groups++; size = 1 } else size++
        }
        if (size >= 5) groups++
        return groups.coerceIn(1, 4)
    }

    fun stop() {
        running = false
        try { thread?.interrupt() } catch (_: Throwable) {}
        try { micThread?.interrupt() } catch (_: Throwable) {}
        try { record?.stop() } catch (_: Throwable) {}
        try { record?.release() } catch (_: Throwable) {}
        record = null
        try { classifier?.close() } catch (_: Throwable) {}
        classifier = null
    }
}
