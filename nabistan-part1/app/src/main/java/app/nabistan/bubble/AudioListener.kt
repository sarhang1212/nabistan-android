package app.nabistan.bubble

import android.media.AudioRecord
import java.io.ByteArrayOutputStream

/**
 * Reads 16 kHz mono audio, finds the parts where something is said
 * (simple loudness detection) and hands each part over as raw PCM bytes.
 */
class AudioListener(
    private val record: AudioRecord,
    private val onFrame: ((ShortArray, Int) -> Unit)? = null,
    /** Focus on the nearest person: only voices clearly louder than the chatter around count. */
    private val focus: Boolean = false,
    private val onSegment: (ByteArray) -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread({ loop() }, "nabistan-audio").also { it.start() }
    }

    fun stop() {
        running = false
        try { record.stop() } catch (_: Exception) {}
        try { thread?.join(800) } catch (_: Exception) {}
        try { record.release() } catch (_: Exception) {}
    }

    private fun loop() {
        val frame = ShortArray(320) // 20 ms
        try { record.startRecording() } catch (_: Exception) { return }
        var noise = 150.0
        val seg = ByteArrayOutputStream()
        val pre = ArrayDeque<ByteArray>()
        var inSpeech = false
        var silentMs = 0
        var speechMs = 0
        // level of the background (e.g. a crowd talking): a low percentile of the last ~3 s
        val hist = DoubleArray(150)
        var hn = 0
        while (running) {
            val n = record.read(frame, 0, frame.size)
            if (n <= 0) { if (n < 0) Thread.sleep(20); continue }
            onFrame?.invoke(frame, n)
            var sum = 0.0
            for (i in 0 until n) { val v = frame[i].toDouble(); sum += v * v }
            val rms = Math.sqrt(sum / n)
            val bytes = ByteArray(n * 2)
            for (i in 0 until n) {
                val v = frame[i].toInt()
                bytes[2 * i] = (v and 0xff).toByte()
                bytes[2 * i + 1] = ((v shr 8) and 0xff).toByte()
            }
            hist[hn % hist.size] = rms; hn++
            val loud = if (focus) {
                val m = minOf(hn, hist.size)
                val floor = if (m < 25) 400.0 else hist.copyOf(m).also { it.sort() }[(m * 0.3).toInt()]
                rms > maxOf(floor * 2.0, 380.0)
            } else rms > maxOf(noise * 2.5, 300.0)
            if (!inSpeech && !loud) noise = noise * 0.97 + rms * 0.03
            if (!inSpeech) {
                pre.addLast(bytes)
                if (pre.size > 12) pre.removeFirst()
                if (loud) {
                    inSpeech = true
                    seg.reset()
                    for (b in pre) seg.write(b)
                    pre.clear()
                    silentMs = 0; speechMs = 0
                }
            } else {
                seg.write(bytes)
                speechMs += 20
                if (loud) silentMs = 0 else silentMs += 20
                // a short pause ends a piece quickly; the AI joins the pieces back into sentences
                if (silentMs >= 650 || speechMs >= 6000) {
                    inSpeech = false
                    if (speechMs - silentMs >= 300) onSegment(seg.toByteArray())
                    seg.reset()
                }
            }
        }
        // stopped in the middle of speaking: still send what was said
        if (inSpeech && speechMs >= 300) onSegment(seg.toByteArray())
    }
}
