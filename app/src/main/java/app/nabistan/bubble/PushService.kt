package app.nabistan.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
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
        // 11.20: while the app is open on screen, a message needs no phone alert: the app itself shows a soft banner
        // for other chats, and nothing at all for the chat that is open
        val ch = d["ch"] ?: ""; val k = d["k"] ?: ""
        if ((ch == "msg" || k == "msg" || k == "grp") && MainActivity.live?.isVisibleNow() == true) return
        Push.show(this, title, d["body"] ?: m.notification?.body ?: "", d["ch"] ?: "silvo", d["pv"] ?: "", d["pa"] ?: "", d["snd"] ?: "", d["k"] ?: "", d["av"] ?: "")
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
        "call" -> "پەیوەندییەکان"
        "live" -> "لایڤ و ژووری دەنگی"
        else -> "ئاگادارییەکانی Silvo"
    }
    // the sound each kind of alert plays when the person hasn't chosen one (the same as in the app)
    private fun defSound(k: String, id: String) = when (k.ifEmpty { id }) {
        "msg" -> "pop"; "grp" -> "bubble"; "call" -> "ring"; "live" -> "spark"; "room" -> "harp"
        "heart", "wave" -> "pulse"; "cmt", "men" -> "chime"; "fol", "security" -> "ding"; "post" -> "soft"
        else -> ""
    }

    /** The sender's face for the alert: their profile photo in a circle, or their first letter on Silvo's lavender. */
    private fun face(c: Context, url: String, name: String): android.graphics.Bitmap? {
        val size = (64 * c.resources.displayMetrics.density).toInt().coerceIn(48, 256)
        var src: android.graphics.Bitmap? = null
        if (url.startsWith("https://")) try {
            val con = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            con.connectTimeout = 4000; con.readTimeout = 5000; con.instanceFollowRedirects = true
            con.inputStream.use { src = android.graphics.BitmapFactory.decodeStream(it) }
            con.disconnect()
        } catch (_: Throwable) { src = null }
        val first = name.trim().take(1).uppercase()
        if (src == null && first.isEmpty()) return null
        return try {
            val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(out); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val s0 = src
            if (s0 != null) {
                val m = minOf(s0.width, s0.height)
                val sq = android.graphics.Bitmap.createBitmap(s0, (s0.width - m) / 2, (s0.height - m) / 2, m, m)
                p.shader = android.graphics.BitmapShader(android.graphics.Bitmap.createScaledBitmap(sq, size, size, true), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                cv.drawCircle(size / 2f, size / 2f, size / 2f, p)
            } else {
                p.color = 0xFF9674D4.toInt(); cv.drawCircle(size / 2f, size / 2f, size / 2f, p)
                p.color = android.graphics.Color.WHITE; p.textSize = size * 0.46f; p.textAlign = android.graphics.Paint.Align.CENTER
                p.typeface = android.graphics.Typeface.DEFAULT_BOLD
                cv.drawText(first, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2f, p)
            }
            out
        } catch (_: Throwable) { null }
    }

    fun show(c: Context, title: String, body: String, ch: String, pv: String, pa: String, snd0: String = "", k: String = "", av: String = "") {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val id = if (ch == "pulse" || ch == "msg" || ch == "security" || ch == "call" || ch == "live") ch else "silvo"
        // a channel for each kind and sound: Android fixes a channel's sound when it is made, so a new sound means a new channel
        val snd = Regex("[a-z0-9]{2,12}").matchEntire(snd0.ifEmpty { defSound(k, id) })?.value ?: ""
        val raw = if (snd.isEmpty() || snd == "none") 0 else c.resources.getIdentifier(snd, "raw", c.packageName)
        val chan = "s2_" + id + "_" + (if (snd == "none") "none" else if (raw != 0) snd else "def")
        if (nm.getNotificationChannel(chan) == null) {
            val imp = if (id == "security" || id == "msg" || id == "call") NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
            val nc = NotificationChannel(chan, Tr.t(c, chName(id)) + (if (raw != 0) " · " + snd else ""), imp)
            if (snd == "none") nc.setSound(null, null)
            else if (raw != 0) nc.setSound(Uri.parse("android.resource://" + c.packageName + "/" + raw), AudioAttributes.Builder()
                .setUsage(if (id == "call") AudioAttributes.USAGE_NOTIFICATION_RINGTONE else AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            if (id == "call") { nc.enableVibration(true); nc.vibrationPattern = longArrayOf(0, 800, 600, 800, 600, 800) }
            nm.createNotificationChannel(nc)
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
        // the person it is from: their photo (or first letter) beside the alert; a message looks like a message from them
        if (id != "security" && ch != "silvo") {
            val who = if (id == "msg" || id == "call") title else title.substringBefore(" ")
            val fc = face(c, av, who)
            if (fc != null) {
                b.setLargeIcon(fc)
                if (id == "msg" && body.isNotEmpty()) try {
                    val from = android.app.Person.Builder().setName(title).setIcon(android.graphics.drawable.Icon.createWithBitmap(fc)).build()
                    val me = android.app.Person.Builder().setName(Tr.t(c, "تۆ")).build()
                    b.setStyle(Notification.MessagingStyle(me).addMessage(body, System.currentTimeMillis(), from))
                } catch (_: Throwable) {}
            }
        }
        // a call: rings until answered (at most 45 s), shows over the lock screen
        if (id == "call") {
            b.setCategory(Notification.CATEGORY_CALL).setTimeoutAfter(45000).setOngoing(true)
            try { b.setFullScreenIntent(pi, true) } catch (_: Throwable) {}
        }
        // messages from one person (or one group) stack into one notification; everything else gets its own
        val nid = if ((id == "msg" || id == "call") && pa.isNotEmpty()) pa.hashCode() else n
        val note = b.build(); if (id == "call") note.flags = note.flags or Notification.FLAG_INSISTENT
        try { nm.notify(nid, note) } catch (_: SecurityException) {}
    }
}
