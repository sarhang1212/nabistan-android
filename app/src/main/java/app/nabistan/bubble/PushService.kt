package app.nabistan.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Phone notifications from Silvo: Pulse hearts, comments and messages, security alerts, the sign of the day.
 *  They are sent by the Silvo script through Firebase Cloud Messaging, as data, and drawn here. */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { Push.saveToken(this, token) }

    override fun onMessageReceived(m: RemoteMessage) {
        val d = m.data
        val title = d["title"] ?: m.notification?.title ?: return
        Push.show(this, title, d["body"] ?: m.notification?.body ?: "", d["ch"] ?: "silvo", d["pv"] ?: "", d["pa"] ?: "")
    }
}

object Push {
    private fun p(c: Context) = c.getSharedPreferences("nabistan_push", Context.MODE_PRIVATE)
    /** Called when a new token arrives, so the open app can save it under the account. */
    @Volatile var onToken: (() -> Unit)? = null

    fun token(c: Context): String = p(c).getString("tk", "") ?: ""

    fun saveToken(c: Context, t: String) {
        p(c).edit().putString("tk", t).apply()
        try { onToken?.invoke() } catch (_: Throwable) {}
    }

    /** Asks Firebase for this phone's address. Works only in a build made with google-services.json; otherwise nothing happens. */
    fun start(c: Context) {
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { t -> if (!t.isNullOrEmpty() && t != token(c)) saveToken(c, t) }
        } catch (_: Throwable) {}
    }

    fun topic(name: String, on: Boolean) {
        try {
            val f = FirebaseMessaging.getInstance()
            if (on) f.subscribeToTopic(name) else f.unsubscribeFromTopic(name)
        } catch (_: Throwable) {}
    }

    private fun chName(id: String) = when (id) {
        "pulse" -> "Silvo Pulse"
        "msg" -> "نامەکان"
        "security" -> "ئاسایشی ئەکاونت"
        else -> "ئاگادارییەکانی Silvo"
    }

    fun show(c: Context, title: String, body: String, ch: String, pv: String, pa: String) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val id = if (ch == "pulse" || ch == "msg" || ch == "security") ch else "silvo"
        val chan = "push_$id"
        if (nm.getNotificationChannel(chan) == null) {
            val imp = if (id == "security" || id == "msg") NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
            nm.createNotificationChannel(NotificationChannel(chan, Tr.t(c, chName(id)), imp))
        }
        val open = Intent(c, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("hash", if (pv.isEmpty()) "home" else "pulse")
            putExtra("pv", pv)
            putExtra("pa", pa)
        }
        val n = (System.currentTimeMillis() % 1000000).toInt()
        val pi = PendingIntent.getActivity(c, n, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(c, chan)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
        if (body.isNotEmpty()) b.setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
        // messages from one person stack into one notification; everything else gets its own
        val nid = if (id == "msg" && pa.isNotEmpty()) pa.hashCode() else n
        try { nm.notify(nid, b.build()) } catch (_: SecurityException) {}
    }
}
