package app.nabistan.bubble

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class SttException(val code: Int, body: String) : Exception("HTTP $code: $body")

/** Sends a short piece of speech (16 kHz, 16-bit, mono PCM) to ElevenLabs Scribe and returns the text. */
class SttClient(private val apiKey: String, private val language: String) {
    fun transcribe(pcm: ByteArray): String {
        val boundary = "----nabistan" + System.nanoTime()
        val body = ByteArrayOutputStream()
        fun field(name: String, value: String) {
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray(Charsets.UTF_8))
        }
        field("model_id", "scribe_v2")
        if (language != "auto") field("language_code", language)
        field("file_format", "pcm_s16le_16")
        field("tag_audio_events", "false")
        field("timestamps_granularity", "none")
        body.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.pcm\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.UTF_8))
        body.write(pcm)
        body.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        val bytes = body.toByteArray()

        val c = URL("https://api.elevenlabs.io/v1/speech-to-text").openConnection() as HttpURLConnection
        try {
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
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw SttException(code, text.take(300))
            return JSONObject(text).optString("text", "").trim()
        } finally {
            c.disconnect()
        }
    }
}
