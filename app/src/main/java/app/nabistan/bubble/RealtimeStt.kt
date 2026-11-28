package app.nabistan.bubble

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Fast mode: the sound is streamed to ElevenLabs Scribe v2 Realtime while it is being spoken,
 * and each finished sentence comes back within a fraction of a second.
 */
class RealtimeStt(
    private val apiKey: String,
    private val language: String,          // "ckb", or "auto" to recognise any language
    private val onText: (String) -> Unit,   // a finished sentence
    private val onPartial: (String) -> Unit, // words heard so far (may still change)
    private val onError: (String) -> Unit,
) {
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var open = false
    @Volatile private var closed = false
    private val buf = ByteArrayOutputStream()

    fun start() = connect()

    private fun connect() {
        if (closed) return
        val url = StringBuilder("wss://api.elevenlabs.io/v1/speech-to-text/realtime?model_id=scribe_v2_realtime&audio_format=pcm_16000&commit_strategy=vad&vad_silence_threshold_secs=0.6")
        if (language != "auto") url.append("&language_code=").append(language)
        val req = Request.Builder().url(url.toString()).header("xi-api-key", apiKey).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { open = true }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val j = try { JSONObject(text) } catch (e: Exception) { return }
                when (val type = j.optString("message_type")) {
                    "partial_transcript" -> onPartial(j.optString("text"))
                    "committed_transcript" -> j.optString("text").trim().let { if (it.isNotEmpty()) onText(it) }
                    "session_started", "warning", "committed_transcript_with_timestamps" -> {}
                    else -> if (j.has("error")) {
                        if (type == "auth_error" || type == "quota_exceeded" || type == "unaccepted_terms") closed = true
                        if (type != "insufficient_audio_activity" && type != "commit_throttled") onError(type)
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                open = false
                if (response?.code == 401 || response?.code == 403) { closed = true; onError("auth_error"); return }
                retry()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { open = false; retry() }
        })
    }

    // a dropped connection (or the session time limit) just reconnects
    private fun retry() {
        if (closed) return
        Thread({ try { Thread.sleep(1500) } catch (_: Exception) {}; connect() }, "nabistan-rt").start()
    }

    /** 16 kHz mono samples; sent in pieces of 0.1 s. */
    fun feed(samples: ShortArray, n: Int) {
        if (!open || closed) return
        synchronized(buf) {
            for (i in 0 until n) { val v = samples[i].toInt(); buf.write(v and 0xff); buf.write((v shr 8) and 0xff) }
            if (buf.size() < 3200) return
            val b64 = Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP)
            buf.reset()
            ws?.send(JSONObject().put("message_type", "input_audio_chunk").put("audio_base_64", b64).put("commit", false).put("sample_rate", 16000).toString())
        }
    }

    fun stop() {
        closed = true
        try {
            synchronized(buf) {
                // whatever is still in the buffer is sent and committed, so the last words are not lost
                val b64 = Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP); buf.reset()
                ws?.send(JSONObject().put("message_type", "input_audio_chunk").put("audio_base_64", b64).put("commit", true).put("sample_rate", 16000).toString())
            }
        } catch (_: Exception) {}
        val w = ws
        Thread({ try { Thread.sleep(1500) } catch (_: Exception) {}; try { w?.close(1000, null) } catch (_: Exception) {}; client.dispatcher.executorService.shutdown() }, "nabistan-rt-close").start()
    }

    companion object {
        fun errorText(type: String) = when (type) {
            "auth_error" -> "کلیلی ElevenLabs هەڵەیە"
            "quota_exceeded", "rate_limited" -> "سنووری ElevenLabs تەواو بوو"
            else -> "هەڵە لە ناسینەوەی خێرا"
        }
    }
}
