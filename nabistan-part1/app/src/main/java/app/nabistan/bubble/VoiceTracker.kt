package app.nabistan.bubble

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Keeps track of who is speaking, by the sound of each voice rather than by loudness.
 *
 * For every new piece of speech, a short sample of each voice heard before is sent together
 * with it. ElevenLabs then compares all the voices in one go (it hears the voice itself, not only
 * how high it is), so we can tell whether the new words come from someone we already know or
 * from a new person. Each person keeps their own avatar.
 */
class VoiceTracker {
    companion object {
        const val MAX_PEOPLE = 8    // different people remembered at once
        const val MAX_SAMPLES = 6   // voice samples sent with each piece of speech
    }

    class Speaker(val avatar: String, var ref: ByteArray, var lastUsed: Long)
    class Plan(val audio: ByteArray, val refs: List<Pair<Int, DoubleArray>>, val chunkStart: Double)
    data class Line(val text: String, val avatar: String)

    private val speakers = ArrayList<Speaker>()
    private val men = listOf("m", "karwan", "sherko", "zana", "azad", "behroz", "serdar")
    private val women = listOf("f", "hevi", "rozhan", "befrin", "shilan", "vian", "peyman")
    private val kids = listOf("nazdar", "dana", "shno", "ari")
    private val elders = listOf("bapir", "nana", "hazhar")
    private val gap = ByteArray(16000) // half a second of silence (16-bit samples)
    private var clock = 0L

    /** Builds the audio to send: samples of up to three known voices, then the new speech. */
    fun plan(chunk: ByteArray): Plan {
        val out = java.io.ByteArrayOutputStream()
        val refs = ArrayList<Pair<Int, DoubleArray>>()
        // the voices heard most recently; with many people each sample is kept shorter to keep the cost down
        val known = speakers.indices.sortedByDescending { speakers[it].lastUsed }.take(MAX_SAMPLES)
        val len = if (known.size > 3) 48000 else 80000   // 1.5 s or 2.5 s
        for (i in known) {
            val st = out.size() / 32000.0
            val r = speakers[i].ref
            out.write(if (r.size > len) r.copyOfRange((r.size - len) / 2 / 2 * 2, (r.size - len) / 2 / 2 * 2 + len) else r)
            refs.add(Pair(i, doubleArrayOf(st, out.size() / 32000.0)))
            out.write(gap)
        }
        val chunkStart = out.size() / 32000.0
        out.write(chunk)
        return Plan(out.toByteArray(), refs, chunkStart)
    }

    /** Turns the recognised words into lines, each with the avatar of the person who said it. */
    fun resolve(plan: Plan, words: List<Word>, chunk: ByteArray): List<Line> {
        // 1. which recognised voice matches which known person (by the samples we sent)
        val votes = HashMap<String, HashMap<Int, Double>>()
        for (w in words) {
            if (!w.isWord) continue
            for ((idx, r) in plan.refs) {
                val ov = min(w.end, r[1]) - max(w.start, r[0])
                if (ov > 0) votes.getOrPut(w.speaker) { HashMap() }.merge(idx, ov) { a, b -> a + b }
            }
        }
        val map = HashMap<String, Int>()
        for ((sp, v) in votes) v.maxByOrNull { it.value }?.let { map[sp] = it.key }

        // 2. group the words of the new speech into turns by voice
        class Turn(val sp: String, val sb: StringBuilder, var st: Double, var en: Double)
        val turns = ArrayList<Turn>()
        for (w in words) {
            if (w.end <= plan.chunkStart + 0.05) continue
            val cur = turns.lastOrNull()
            if (w.isWord && (cur == null || cur.sp != w.speaker)) turns.add(Turn(w.speaker, StringBuilder(w.text), w.start, w.end))
            else if (cur != null) { cur.sb.append(w.text); if (w.isWord) cur.en = w.end }
        }

        // 3. give each turn a person; new voices get a new person and avatar
        val lines = ArrayList<Line>()
        for (t in turns) {
            val text = t.sb.toString().trim()
            if (text.isEmpty()) continue
            val a = ((t.st - plan.chunkStart) * 16000).toInt().coerceAtLeast(0) * 2
            val b = ((t.en - plan.chunkStart) * 16000).toInt().coerceAtMost(chunk.size / 2) * 2
            val piece = if (b > a) chunk.copyOfRange(a, b) else ByteArray(0)
            val idx = map[t.sp] ?: newSpeaker(piece).also { map[t.sp] = it }
            val s = speakers[idx]
            s.lastUsed = ++clock
            if (piece.size > s.ref.size && s.ref.size < 64000) s.ref = clip(piece)
            lines.add(Line(text, s.avatar))
        }
        return lines
    }

    private fun clip(p: ByteArray): ByteArray = if (p.size <= 80000) p else p.copyOfRange(p.size / 2 - 40000, p.size / 2 + 40000)

    private fun newSpeaker(piece: ByteArray): Int {
        if (speakers.size >= MAX_PEOPLE) {   // too many: reuse the one not heard for the longest time
            val i = speakers.indices.minByOrNull { speakers[it].lastUsed } ?: 0
            speakers[i].ref = clip(piece)
            return i
        }
        val f0 = pitch(piece)
        val used = speakers.map { it.avatar }.toSet()
        val pool = when { f0 <= 0 -> women; f0 < 160 -> men; f0 < 255 -> women; else -> kids }
        val av = pool.firstOrNull { it !in used } ?: elders.firstOrNull { it !in used } ?: pool[speakers.size % pool.size]
        speakers.add(Speaker(av, clip(piece), ++clock))
        return speakers.size - 1
    }

    /** Middle pitch (Hz) of the voiced parts, used only to pick a man, woman or child avatar for a new voice. */
    fun pitch(pcm: ByteArray): Double {
        val n = pcm.size / 2
        if (n < 1600) return 0.0
        val x = DoubleArray(n)
        for (i in 0 until n) x[i] = ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort().toDouble()
        val frame = 640
        val found = ArrayList<Double>()
        var p = 0
        while (p + frame + 200 < n) {
            var e = 0.0
            for (i in p until p + frame) e += x[i] * x[i]
            if (sqrt(e / frame) > 400) {
                var bestLag = 0
                var best = 0.5
                for (lag in 40..200) {
                    var s = 0.0
                    var e2 = 0.0
                    for (i in p until p + frame) { val y = x[i + lag]; s += x[i] * y; e2 += y * y }
                    val r = s / sqrt(e * e2 + 1e-9)
                    if (r > best) { best = r; bestLag = lag }
                }
                if (bestLag > 0) found.add(16000.0 / bestLag)
            }
            p += 320
        }
        if (found.size < 3) return 0.0
        found.sort()
        return found[found.size / 2]
    }
}
