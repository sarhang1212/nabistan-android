package app.nabistan.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

// Hand in Hand (Silvo Bonds): a quiet ongoing notification while two people hold hands and Silvo is in the background,
// with the live time; it ends by itself after 12 hours. Also short, soft haptics for the gentle moments (never long).
object Bond {
    private const val CH = "bond"
    private const val ID = 7301
    private const val MAX = 12L * 3600_000L

    fun on(c: Context, title: String, start: Long) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CH) == null)
                nm.createNotificationChannel(NotificationChannel(CH, Tr.t(c, "دەستگرتن (Hand in Hand)"), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
            val open = PendingIntent.getActivity(c, ID, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val left = MAX - (System.currentTimeMillis() - start)
            if (left <= 0) { off(c); return }
            val n = Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title.take(80))
                .setContentText(Tr.t(c, "پێکەوەن · بۆ کردنەوە دایبگرە"))
                .setWhen(start).setShowWhen(true).setUsesChronometer(true)
                .setOngoing(true).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .setTimeoutAfter(left)
                .setContentIntent(open)
                .build()
            nm.notify(ID, n)
        } catch (_: Throwable) {}
    }

    fun off(c: Context) {
        try { c.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (_: Throwable) {}
    }

    // a short soft pattern like [0,40,60,40]: pauses and touches in ms, at a low strength, at most about half a second
    fun vibe(c: Context, json: String) {
        try {
            val parts = json.trim().removePrefix("[").removeSuffix("]").split(",").mapNotNull { it.trim().toLongOrNull() }.map { it.coerceIn(0, 300) }.take(8)
            if (parts.isEmpty() || parts.sum() > 700) return
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) (c.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return)
                else (@Suppress("DEPRECATION") (c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator) ?: return)
            if (!v.hasVibrator()) return
            val t = if (parts.size == 1) longArrayOf(0, parts[0]) else parts.toLongArray()
            val amp = IntArray(t.size) { i -> if (i % 2 == 0) 0 else 90 }
            if (v.hasAmplitudeControl()) v.vibrate(VibrationEffect.createWaveform(t, amp, -1)) else v.vibrate(VibrationEffect.createWaveform(t, -1))
        } catch (_: Throwable) {}
    }
}
