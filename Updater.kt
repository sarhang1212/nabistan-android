package app.nabistan.bubble

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Updates the app from inside itself, on top of the installed copy, so nothing is lost
 * (keys, name, avatar, settings stay). Reads the version from the project's own build file,
 * downloads the latest built APK and hands it to Android's installer.
 */
object Updater {
    private const val SRC = "https://raw.githubusercontent.com/sarhang1212/nabistan-android/main/app/build.gradle.kts"
    private const val APK = "https://github.com/sarhang1212/nabistan-android/releases/latest/download/Nabistan.apk"
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false

    fun current(c: Context): Long = try {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) { 0L }

    /** quiet = on app start (at most every 6 hours, says nothing when up to date). */
    fun check(a: Activity, quiet: Boolean) {
        val sp = a.getSharedPreferences("nabistan_update", Context.MODE_PRIVATE)
        if (quiet && System.currentTimeMillis() - sp.getLong("last", 0) < 6 * 3600_000L) return
        if (busy) return
        sp.edit().putLong("last", System.currentTimeMillis()).apply()
        Thread {
            var code = 0L; var name = ""
            try {
                http.newCall(Request.Builder().url(SRC + "?t=" + System.currentTimeMillis()).build()).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    code = Regex("versionCode\\s*=\\s*(\\d+)").find(s)?.groupValues?.get(1)?.toLong() ?: 0
                    name = Regex("versionName\\s*=\\s*\"([^\"]+)\"").find(s)?.groupValues?.get(1) ?: ""
                }
            } catch (_: Exception) {}
            main.post {
                if (a.isFinishing) return@post
                if (code > current(a)) ask(a, name)
                else if (!quiet) toast(a, if (code == 0L) "نەتوانرا پشکنین بکرێت، ئینتەرنێت بپشکنە" else "ئەپەکەت نوێترین وەشانە")
            }
        }.start()
    }

    private fun toast(c: Context, s: String) = Toast.makeText(c, Tr.t(c, s), Toast.LENGTH_LONG).show()

    private fun ask(a: Activity, name: String) {
        AlertDialog.Builder(a)
            .setTitle(Tr.t(a, "وەشانی نوێ") + " " + name)
            .setMessage(Tr.t(a, "نوێکردنەوە لەسەر ئەپەکەی ئێستا دادەمەزرێت. کلیل و ڕێکخستنەکانت دەمێننەوە."))
            .setPositiveButton(Tr.t(a, "نوێکردنەوە")) { _, _ -> download(a) }
            .setNegativeButton(Tr.t(a, "دواتر"), null)
            .show()
    }

    private fun download(a: Activity) {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            toast(a, "تکایە ڕێگە بدە نابیستان ئەپ دابمەزرێنێت، پاشان بگەڕێوە")
            try { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) } catch (_: Exception) {}
            return
        }
        busy = true
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val txt = TextView(a).apply { text = Tr.t(a, "دابەزاندن…"); setPadding(0, 0, 0, 16) }
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(56, 32, 56, 8); addView(txt); addView(bar) }
        val dlg = AlertDialog.Builder(a).setTitle(Tr.t(a, "نوێکردنەوە")).setView(box).setCancelable(false).show()
        Thread {
            val f = File(a.cacheDir, "update.apk")
            var ok = false
            try {
                http.newCall(Request.Builder().url(APK + "?t=" + System.currentTimeMillis()).build()).execute().use { r ->
                    val body = r.body ?: throw Exception("empty")
                    val total = body.contentLength()
                    body.byteStream().use { inp -> f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var n: Int; var got = 0L; var lastP = -1
                        while (inp.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n); got += n
                            val p = if (total > 0) (got * 100 / total).toInt() else 0
                            if (p != lastP) { lastP = p; main.post { bar.progress = p } }
                        }
                    } }
                }
                // only a real, newer build of this app
                val info = a.packageManager.getPackageArchiveInfo(f.path, 0)
                val code = if (info == null) 0L else if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
                if (info == null || info.packageName != a.packageName) throw Exception("bad")
                if (code <= current(a)) { main.post { dlg.dismiss(); busy = false; toast(a, "وەشانە نوێیەکە هێشتا ئامادە نییە، چەند خولەکێکی تر هەوڵ بدەرەوە") }; return@Thread }
                install(a, f); ok = true
            } catch (_: Exception) {}
            main.post { dlg.dismiss(); busy = false; if (!ok) toast(a, "نوێکردنەوە سەرکەوتوو نەبوو، دواتر هەوڵ بدەرەوە") }
        }.start()
    }

    private fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("nabistan.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pend = PendingIntent.getBroadcast(c, id, Intent(c, InstallResult::class.java), flags)
            s.commit(pend.intentSender)
        }
    }

    class InstallResult : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { c.startActivity(confirm) } catch (_: Exception) {} }
                }
                PackageInstaller.STATUS_SUCCESS -> {}
                else -> Toast.makeText(c, Tr.t(c, "نوێکردنەوە سەرکەوتوو نەبوو، دواتر هەوڵ بدەرەوە"), Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Keeps the keys and settings in the phone's own backup, so a fresh install gets them back. */
class KeysBackup : android.app.backup.BackupAgentHelper() {
    override fun onCreate() { addHelper("prefs", android.app.backup.SharedPreferencesBackupHelper(this, "nabistan")) }
}
