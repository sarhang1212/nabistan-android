package app.nabistan.bubble

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Lets the web pages ask Claude (with the user's own key) for translations and sign glosses. */
object AskBridge {
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    /** Returns false when no Claude key is set; otherwise answers later through [done] on the main thread. */
    fun ask(ctx: Context, prompt: String, done: (String?) -> Unit): Boolean {
        val key = Prefs.aiKey(ctx)
        if (key.isBlank() || prompt.length > 20000) return false
        pool.execute {
            val r = try { AiFixer(key, "auto").ask(prompt) } catch (e: Exception) { null }
            main.post { done(r) }
        }
        return true
    }
}
