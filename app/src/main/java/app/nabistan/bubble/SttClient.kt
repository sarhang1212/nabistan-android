package app.nabistan.bubble

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class SttException(val code: Int, body: String) : Exception("HTTP $code: $body")

/** One recognised word (or the space after it); times in seconds from the start of the audio sent. */
data class Word(val text: String, val start: Double, val end: Double, val speaker: String, val isWord: Boolean)

/** Sends speech (16 kHz, 16-bit, mono PCM) to ElevenLabs Scribe. */
class SttClient(private val apiKey: String, private val language: String) {
    /** Returns the full text and, when [diarize] is on, every word with the voice that said it. */
    fun transcribe(pcm: ByteArray, diarize: Boolean): Pair<String, List<Word>> {
        val boundary = "----nabistan" + System.nanoTime()
        val body = ByteArrayOutputStream()
        fun field(name: String, value: String) {
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray(Charsets.UTF_8))
        }
        field("model_id", "scribe_v2")
        if (language != "auto") field("language_code", language)
        field("file_format", "pcm_s16le_16")
        field("tag_audio_events", "false")
        if (diarize) {
            field("diarize", "true")
            field("timestamps_granularity", "word")
        } else {
            field("timestamps_granularity", "none")
        }
        body.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.pcm\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.UTF_8))
        body.write(pcm)
        body.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        val bytes = body.toByteArray()

        val c = URL("https://api.elevenlabs.io/v1/speech-to-text").openConnection() as HttpURLConnection
        val text: String = try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 15000
            c.readTimeout = 45000
            c.setRequestProperty("xi-api-key", apiKey)
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val t = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw SttException(code, t.take(300))
            t
        } finally {
            c.disconnect()
        }
        val obj = JSONObject(text)
        val words = ArrayList<Word>()
        val arr = obj.optJSONArray("words")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val w = arr.getJSONObject(i)
                val type = w.optString("type", "word")
                if (type == "audio_event") continue
                val st = w.optDouble("start", 0.0)
                words.add(Word(w.optString("text", ""), st, w.optDouble("end", st), w.optString("speaker_id", "s0"), type == "word"))
            }
        }
        return Pair(obj.optString("text", "").trim(), words)
    }
}
