package app.nabistan.wear

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** One big round button: listen / stop. Under it, the newest sound and a small switch for danger-only. */
class WatchActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var btn: TextView
    private lateinit var state: TextView
    private lateinit var lastV: TextView
    private lateinit var modeV: TextView
    private lateinit var linkV: TextView
    private var confirmUnlink = 0L
    private val violet = 0xFF4B3BD6.toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(0xFF0B0820.toInt()); setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt()) }
        state = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER; setTextColor(0xFFBFB8FF.toInt()) }
        btn = TextView(this).apply {
            textSize = 15f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams((96 * d).toInt(), (96 * d).toInt()).apply { topMargin = (6 * d).toInt(); bottomMargin = (6 * d).toInt() }
            setOnClickListener { toggle() }
        }
        lastV = TextView(this).apply { textSize = 13f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()) }
        modeV = TextView(this).apply { textSize = 11f; gravity = Gravity.CENTER; setTextColor(0xFF9C95D9.toInt()); setPadding(0, (6 * d).toInt(), 0, 0); setOnClickListener { flipMode() } }
        linkV = TextView(this).apply { textSize = 11f; gravity = Gravity.CENTER; setPadding(0, (4 * d).toInt(), 0, 0); setOnClickListener { linkTap() } }
        root.addView(state); root.addView(btn); root.addView(lastV); root.addView(modeV); root.addView(linkV)
        root.addView(TextView(this).apply {      // the version, so you can see which one is on the watch
            textSize = 11f; gravity = Gravity.CENTER; setTextColor(0xAAFFFFFF.toInt()); setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
            setOnClickListener { startActivity(android.content.Intent(this@WatchActivity, SettingsActivity::class.java)) }
            text = "⚙️ " + Sounds.t("ڕێکخستن", "Settings", "الإعدادات") + "   ·   v" + try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
        })
        setContentView(root)
        ListenService.onHeard = { h.post { paint() } }
        Link.onChange = { h.post { paint() } }
        val want = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        val miss = want.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isNotEmpty()) requestPermissions(miss.toTypedArray(), 1)
        paint()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED && !ListenService.running) toggle()
    }

    private fun toggle() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        if (ListenService.running) ListenService.stop(this) else ListenService.start(this)
        h.postDelayed({ paint() }, 400)
    }

    /** guest → show a code to type in the phone app; linked → tap twice to unlink */
    private fun linkTap() {
        if (Link.linked(this)) {
            val now = System.currentTimeMillis()
            if (now - confirmUnlink < 3000) { Link.unlink(this); confirmUnlink = 0 } else confirmUnlink = now
        } else if (Link.code(this) == null) Link.newCode(this)
        paint()
    }

    private fun flipMode() {
        val next = if (ListenService.mode(this) == "all") "urgent" else "all"
        ListenService.prefs(this).edit().putString("mode", next).apply(); Link.sendCfg(this); paint()
    }

    private fun paint() {
        val on = ListenService.running
        btn.text = if (on) "■\n" + Sounds.t("ڕاگرتن", "Stop", "إيقاف") else "👂\n" + Sounds.t("گوێبگرە", "Listen", "استمع")
        btn.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) 0xFF2A2350.toInt() else violet); setStroke(4, if (on) violet else 0x00000000) }
        state.text = if (on) "● " + Sounds.t("گوێ دەگرێت", "Listening", "يستمع") else "Nabistan"
        val k = ListenService.last
        lastV.text = if (k != null) {
            val m = ((System.currentTimeMillis() - ListenService.lastAt) / 60000).toInt()
            k.emoji + " " + k.name() + "  ·  " + (if (m < 1) Sounds.t("ئێستا", "now", "الآن") else "$m′")
        } else Sounds.t("هێشتا هیچ دەنگێک نییە", "No sounds yet", "لا أصوات بعد")
        modeV.text = if (ListenService.mode(this) == "all") Sounds.t("مەترسی + ماڵ ⇄", "Danger + home ⇄", "خطر + منزل ⇄")
                     else Sounds.t("تەنها مەترسی ⇄", "Danger only ⇄", "الخطر فقط ⇄")
        val code = Link.code(this)
        when {
            Link.linked(this) -> { linkV.setTextColor(0xFF7CE0B5.toInt())
                linkV.text = if (System.currentTimeMillis() - confirmUnlink < 3000) Sounds.t("دووبارە دابگرە بۆ پچڕاندن", "Tap again to unlink", "اضغط مجدداً لفك الربط")
                             else "📱 " + Sounds.t("بەستراوە بە مۆبایل", "Linked to phone", "مرتبطة بالهاتف") }
            code != null -> { linkV.setTextColor(0xFFFFFFFF.toInt()); linkV.textSize = 13f
                linkV.text = Sounds.t("لە ئەپی مۆبایل بینووسە:", "Type in the phone app:", "اكتبه في تطبيق الهاتف:") + "\n" + code.toCharArray().joinToString(" ") }
            else -> { linkV.setTextColor(0xFF9C95D9.toInt()); linkV.textSize = 11f
                linkV.text = "👤 " + Sounds.t("میوان · بەستنەوە بە مۆبایل", "Guest · link to phone", "ضيف · اربط بالهاتف") }
        }
    }

    override fun onResume() { super.onResume(); paint() }
    override fun onDestroy() { ListenService.onHeard = null; Link.onChange = null; super.onDestroy() }
}
