package app.nabistan.bubble

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uses Claude to clean up what speech recognition heard: misheard or broken Kurdish words are
 * turned into the sentence the speaker most likely said, using the lines before it as context.
 */
class AiFixer(private val apiKey: String, private val language: String, private val translate: Boolean = false) {
    class AiException(val code: Int) : Exception("HTTP $code")

    private val system = """
        You correct speech-recognition output for a deaf person, who will see it as sign language.
        The speech is usually Central Kurdish (Sorani). The transcript may contain misheard words, words cut in half,
        Arabic/Persian/English words mistaken for Kurdish, wrong spelling or Latin letters.
        Using the earlier lines as context, write the sentence the speaker most likely said.
        Rules:
        - Keep the speaker's meaning. Never add information, never answer or comment.
        - Keep it short, clear and natural.
        - ${when {
            translate -> "Whatever language was spoken (English, Arabic, Persian, Turkish or any other), give the meaning as natural Central Kurdish (Sorani, Arabic script). Keep names as they are."
            language == "auto" -> "Keep the speaker's language; write Kurdish in Sorani Arabic script."
            else -> "Write it in Sorani Kurdish, Arabic script."
        }}
        - If the transcript is only noise or makes no sense at all, reply with nothing.
        - Reply with the corrected sentence only.
    """.trimIndent()

    /** Any request that must be answered with JSON (translation, sign glosses). Returns the reply text. */
    fun ask(prompt: String): String = call("Reply with JSON only, no other text.", prompt, 900)

    /** Returns the corrected sentence ("" when it was only noise). */
    fun fix(text: String, before: List<String>): String {
        val prompt = buildString {
            if (before.isNotEmpty()) {
                append("Earlier lines:\n")
                for (l in before) append("- ").append(l).append('\n')
                append('\n')
            }
            append("New transcript:\n").append(text)
        }
        return call(system, prompt, 300).trim().trim('"', '«', '»')
    }

    private fun call(sys: String, prompt: String, maxTokens: Int): String {
        val body = JSONObject()
            .put("model", "claude-haiku-5-5")
            .put("max_tokens", maxTokens)
            .put("system", sys)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .toString().toByteArray(Charsets.UTF_8)
        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.setRequestProperty("x-api-key", apiKey)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            if (code !in 200..299) throw AiException(code)
            val res = JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).readText())
            val parts = res.optJSONArray("content") ?: return ""
            val out = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.optString("type") == "text") out.append(p.optString("text"))
            }
            return out.toString()
        } finally {
            c.disconnect()
        }
    }
}
