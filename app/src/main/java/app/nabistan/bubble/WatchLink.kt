package app.nabistan.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import org.json.JSONArray
import org.json.JSONObject

/**
 * The phone side of the watch link. The person types the 4-digit code the watch shows;
 * from then on every sound the watch hears comes here and is shown in the app and on the bubble.
 */
object WatchLink {
    private fun p(c: Context) = c.getSharedPreferences("watchlink", Context.MODE_PRIVATE)
    fun linked(c: Context) = p(c).getString("node", null) != null
    fun name(c: Context) = p(c).getString("name", "") ?: ""
    private val main = Handler(Looper.getMainLooper())
    /** (ok, message) after a pairing attempt */
    @Volatile var onPair: ((Boolean, String) -> Unit)? = null

    fun pair(c: Context, code: String) {
        try {
            Wearable.getNodeClient(c).connectedNodes.addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) { main.post { onPair?.invoke(false, "هیچ کاتژمێرێک بە مۆبایلەکەوە نەبەستراوە") }; return@addOnSuccessListener }
                for (n in nodes) Wearable.getMessageClient(c).sendMessage(n.id, "/nab/pair", (code + "|" + (Build.MODEL ?: "")).toByteArray())
                main.postDelayed({ if (!linked(c)) onPair?.invoke(false, "کۆدەکە هەڵەیە یان کاتی بەسەرچووە") }, 6000)
            }.addOnFailureListener { main.post { onPair?.invoke(false, "خزمەتگوزاری کاتژمێری Google لەسەر ئەم مۆبایلە نییە") } }
        } catch (_: Throwable) { onPair?.invoke(false, "خزمەتگوزاری کاتژمێری Google لەسەر ئەم مۆبایلە نییە") }
    }

    fun unlink(c: Context) {
        val node = p(c).getString("node", null)
        p(c).edit().remove("node").remove("name").apply()
        if (node != null) try { Wearable.getMessageClient(c).sendMessage(node, "/nab/unlink", null) } catch (_: Throwable) {}
    }

    /** the linked watch's microphone is on (it says so at least every minute) */
    fun watchListening(c: Context): Boolean =
        linked(c) && p(c).getBoolean("wListen", false) && System.currentTimeMillis() - p(c).getLong("wListenAt", 0) < 150_000

    /** the watch's settings as the watch last reported them (JSON), for the app's watch settings */
    fun cfg(c: Context): String = p(c).getString("cfg", "{}") ?: "{}"

    /** a change made in the phone app goes straight to the watch; the watch answers with its new settings */
    fun setCfg(c: Context, json: String) {
        p(c).edit().putString("cfg", json).apply()
        send(c, "/nab/setcfg", json.toByteArray())
    }
    /** start / stop the watch microphone from the phone */
    fun command(c: Context, what: String) = send(c, if (what == "start") "/nab/start" else "/nab/stop", null)
    /** the watch plays one vibration or tone so it can be felt before choosing */
    fun preview(c: Context, kind: String, value: String) = send(c, "/nab/preview", "$kind|$value".toByteArray())
    fun askLog(c: Context) = send(c, "/nab/getlog", null)
    fun live(c: Context, on: Boolean) = send(c, "/nab/live", (if (on) "1" else "0").toByteArray())
    fun askCfg(c: Context) = send(c, "/nab/getcfg", null)

    private fun send(c: Context, path: String, data: ByteArray?) {
        val node = p(c).getString("node", null) ?: return
        try { Wearable.getMessageClient(c).sendMessage(node, path, data) } catch (_: Throwable) {}
    }

    /** the last sounds the watch heard (newest first), for the app's list */
    fun history(c: Context): String = p(c).getString("hist", "[]") ?: "[]"

    fun handle(c: Context, e: MessageEvent) {
        when (e.path) {
            "/nab/paired" -> { p(c).edit().putString("node", e.sourceNodeId).putString("name", String(e.data)).apply(); main.post { onPair?.invoke(true, String(e.data)) } }
            "/nab/log" -> {
                if (e.sourceNodeId != p(c).getString("node", null)) return
                try { SoundLog.mergeWatch(c, JSONArray(String(e.data))) } catch (_: Exception) {}
                main.post { MainActivity.live?.watchEval("NabWatch.synced&&NabWatch.synced()") }
            }
            "/nab/lv" -> {
                if (e.sourceNodeId != p(c).getString("node", null)) return
                val s = String(e.data).filter { it.isDigit() || it == '.' || it == ',' }
                main.post { MainActivity.live?.watchEval("NabWatch.lv&&NabWatch.lv('$s')") }
            }
            "/nab/cfg" -> {
                if (e.sourceNodeId != p(c).getString("node", null)) return
                val j = String(e.data)
                p(c).edit().putString("cfg", j).apply()
                main.post { MainActivity.live?.watchCfg(j) }
            }
            "/nab/pairfail" -> main.post { onPair?.invoke(false, "کۆدەکە هەڵەیە یان کاتی بەسەرچووە") }
            "/nab/unlinked" -> { p(c).edit().remove("node").remove("name").putBoolean("wListen", false).apply(); main.post { listening(c, false) } }
            "/nab/listening" -> {
                if (e.sourceNodeId != p(c).getString("node", null)) return
                val on = String(e.data) == "1"
                val was = watchListening(c)
                p(c).edit().putBoolean("wListen", on).putLong("wListenAt", System.currentTimeMillis()).apply()
                if (on != was) main.post { listening(c, on) }
            }
            "/nab/sound" -> {
                if (e.sourceNodeId != p(c).getString("node", null)) return     // only the linked watch
                val f = String(e.data).split("|")
                if (f.size < 4) return
                val o = JSONObject().put("id", f[0]).put("em", f[1]).put("name", f[2]).put("urgent", f[3] == "1").put("t", f.getOrNull(4)?.toLongOrNull() ?: System.currentTimeMillis())
                    .put("lv", f.getOrNull(5)?.toDoubleOrNull() ?: -1.0)
                val arr = try { JSONArray(history(c)) } catch (_: Exception) { JSONArray() }
                val out = JSONArray().put(o); for (i in 0 until minOf(arr.length(), 29)) out.put(arr.get(i))
                p(c).edit().putString("hist", out.toString()).apply()
                SoundLog.add(c, f[0], "watch", f[3] == "1", o.getLong("t"), o.optDouble("lv", -1.0).toFloat())
                main.post { show(c, o) }
            }
        }
    }

    /** watch mic on → the phone rests its own sound listening and shows a watch mark; off → the phone listens again */
    private fun listening(c: Context, on: Boolean) {
        MainActivity.live?.watchListening(on)
        BubbleService.live?.watchListening(on)
        BrowserActivity.live?.watchListening(on)
        if (!on) return
        // if the watch goes quiet without saying so (battery, out of range), give the phone its ears back
        main.postDelayed({ if (!watchListening(c)) { MainActivity.live?.watchListening(false); BubbleService.live?.watchListening(false); BrowserActivity.live?.watchListening(false) } }, 160_000)
    }

    private fun show(c: Context, o: JSONObject) {
        var seen = false
        BrowserActivity.live?.let { if (BrowserActivity.shown) { it.watchSound(o.getString("em"), o.getString("name"), o.optBoolean("urgent")); seen = true } }
        MainActivity.live?.let { it.watchSound(o.toString()); seen = seen || it.isVisibleNow() }
        BubbleService.live?.let { it.watchSound(o.getString("id"), o.getString("em"), o.getString("name")); seen = true }
        if (seen) return
        // nothing of ours on screen: a quiet notification so it is not missed
        try {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel("watchheard") == null)
                nm.createNotificationChannel(NotificationChannel("watchheard", Tr.t(c, "ئەوەی کاتژمێرەکە بیستی"), NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
            val open = PendingIntent.getActivity(c, 5, Intent(c, MainActivity::class.java).putExtra("hash", "sound"), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(300, Notification.Builder(c, "watchheard").setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("⌚ " + o.getString("em") + " " + Tr.t(c, o.getString("name")))
                .setContentText(Tr.t(c, "کاتژمێرەکەت هەستی بەم دەنگە کرد"))
                .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(120_000).build())
        } catch (_: Exception) {}
    }
}

class PhoneWearListener : WearableListenerService() {
    override fun onMessageReceived(e: MessageEvent) = WatchLink.handle(this, e)
}
