package app.nabistan.wear

import android.content.Context
import android.os.Build
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/**
 * Two ways to use the watch:
 *  - guest: on its own, nothing leaves the watch;
 *  - linked: tied to the Nabistan phone app with a 4-digit code; every sound the watch hears
 *    also appears in the phone app ("your watch heard…").
 * The link goes over Google's watch connection (Bluetooth or Wi-Fi through the paired phone).
 */
object Link {
    private fun p(c: Context) = c.getSharedPreferences("link", Context.MODE_PRIVATE)
    fun linked(c: Context) = p(c).getString("phone", null) != null
    fun phoneName(c: Context) = p(c).getString("phoneName", "") ?: ""
    @Volatile var onChange: (() -> Unit)? = null

    /** a fresh code, valid for 5 minutes, shown big on the watch; the person types it in the phone app */
    fun newCode(c: Context): String {
        val code = (1000..9999).random().toString()
        p(c).edit().putString("code", code).putLong("codeUntil", System.currentTimeMillis() + 5 * 60_000).apply()
        return code
    }
    fun code(c: Context): String? = p(c).getString("code", null)?.takeIf { System.currentTimeMillis() < p(c).getLong("codeUntil", 0) }

    fun unlink(c: Context) {
        val node = p(c).getString("phone", null)
        p(c).edit().remove("phone").remove("phoneName").apply()
        if (node != null) try { Wearable.getMessageClient(c).sendMessage(node, "/nab/unlinked", null) } catch (_: Exception) {}
        onChange?.invoke()
    }

    /** tells the phone the watch microphone is on/off, so the phone can rest its own */
    fun sendState(c: Context, on: Boolean) {
        val node = p(c).getString("phone", null) ?: return
        try { Wearable.getMessageClient(c).sendMessage(node, "/nab/listening", (if (on) "1" else "0").toByteArray()) } catch (_: Exception) {}
    }

    /** the watch settings, so the phone app shows (and can change) the same */
    fun sendCfg(c: Context) {
        val node = p(c).getString("phone", null) ?: return
        try { Wearable.getMessageClient(c).sendMessage(node, "/nab/cfg", Cfg.json(c).toByteArray()) } catch (_: Exception) {}
    }

    fun send(c: Context, k: Kind) {
        if (!Cfg.toPhone(c)) return
        val node = p(c).getString("phone", null) ?: return
        val msg = listOf(k.id, k.emoji, k.ku, if (k.urgent) "1" else "0", System.currentTimeMillis().toString()).joinToString("|")
        try { Wearable.getMessageClient(c).sendMessage(node, "/nab/sound", msg.toByteArray()) } catch (_: Exception) {}
    }

    private fun fromPhone(c: Context, e: MessageEvent) = e.sourceNodeId == p(c).getString("phone", null)

    fun handle(c: Context, e: MessageEvent) {
        when (e.path) {
            "/nab/pair" -> {
                val parts = String(e.data).split("|")
                val want = code(c) ?: return
                if (parts.getOrNull(0) != want) {
                    Wearable.getMessageClient(c).sendMessage(e.sourceNodeId, "/nab/pairfail", null); return
                }
                p(c).edit().putString("phone", e.sourceNodeId).putString("phoneName", parts.getOrElse(1) { "" }).remove("code").apply()
                Wearable.getMessageClient(c).sendMessage(e.sourceNodeId, "/nab/paired", (Build.MODEL ?: "Watch").toByteArray())
                if (ListenService.running) sendState(c, true)
                sendCfg(c)
                onChange?.invoke()
            }
            "/nab/unlink" -> { p(c).edit().remove("phone").remove("phoneName").apply(); onChange?.invoke() }
            "/nab/start" -> if (fromPhone(c, e)) ListenService.start(c)
            "/nab/stop" -> if (fromPhone(c, e)) ListenService.stop(c)
            "/nab/setcfg" -> if (fromPhone(c, e)) { Cfg.apply(c, String(e.data)); sendCfg(c); onChange?.invoke() }
            "/nab/getcfg" -> if (fromPhone(c, e)) sendCfg(c)
            "/nab/preview" -> if (fromPhone(c, e)) String(e.data).split("|").let { if (it.size == 2) WAlerts.preview(c, it[0], it[1]) }
        }
    }
}

class WatchListener : WearableListenerService() {
    override fun onMessageReceived(e: MessageEvent) = Link.handle(this, e)
}
