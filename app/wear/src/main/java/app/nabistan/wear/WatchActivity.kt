package app.nabistan.wear

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A big round listen / stop button; under it (scroll) the newest sound, settings, danger-only and the phone link — all big enough for a finger. */
class WatchActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var btn: FrameLayout
    private lateinit var btnTxt: TextView
    private lateinit var wave: WaveView
    private lateinit var stopTxt: TextView
    private lateinit var state: TextView
    private lateinit var lastV: TextView
    private lateinit var modeV: TextView
    private lateinit var linkV: TextView
    private var confirmUnlink = 0L
    private val violet = 0xFF4B3BD6.toInt()
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * d).toInt()

    private fun pill(color: Int, tap: () -> Unit) = TextView(this).apply {
        textSize = 15f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
        minHeight = px(56f); setPadding(px(14f), px(10f), px(14f), px(10f))
        background = GradientDrawable().apply { cornerRadius = 28 * d; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) }
        setOnClickListener { tap() }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(22f), px(26f), px(22f), px(56f)) }
        state = TextView(this).apply { textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFFBFB8FF.toInt()) }
        // the big button: an ear when resting; a live sound wave while listening
        btnTxt = TextView(this).apply { textSize = 19f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD) }
        wave = WaveView(this)
        stopTxt = TextView(this).apply { textSize = 11.5f; gravity = Gravity.CENTER; setTextColor(0xCCFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD) }
        btn = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(132f), px(132f)).apply { topMargin = px(8f); bottomMargin = px(8f) }
            addView(btnTxt, FrameLayout.LayoutParams(-1, -1))
            addView(wave, FrameLayout.LayoutParams(px(84f), px(62f), Gravity.CENTER).apply { bottomMargin = px(8f) })
            addView(stopTxt, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = px(17f) })
            setOnClickListener { toggle() }
        }
        lastV = TextView(this).apply { textSize = 15.5f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); setPadding(0, 0, 0, px(4f)) }
        val setV = pill(0xFF2A2350.toInt()) { startActivity(Intent(this, SettingsActivity::class.java)) }.apply { text = "⚙️  " + Sounds.t("ڕێکخستن", "Settings", "الإعدادات") }
        val dashV = pill(0xFF2A2350.toInt()) { startActivity(Intent(this, DashActivity::class.java)) }.apply { text = "📊  " + Sounds.t("داشبۆرد", "Dashboard", "لوحة المعلومات") }
        modeV = pill(0xFF2A2350.toInt()) { flipMode() }
        linkV = pill(0xFF1D3A33.toInt()) { linkTap() }
        col.addView(state); col.addView(btn); col.addView(lastV); col.addView(dashV); col.addView(setV); col.addView(modeV); col.addView(linkV)
        col.addView(TextView(this).apply {
            textSize = 11f; gravity = Gravity.CENTER; setTextColor(0x88FFFFFF.toInt()); setPadding(0, px(12f), 0, 0)
            text = "Nabistan v" + try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
        })
        val sv = ScrollView(this).apply { setBackgroundColor(0xFF0B0820.toInt()); isVerticalScrollBarEnabled = true; addView(col) }
        setContentView(sv)
        sv.requestFocus()      // the crown scrolls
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
        btnTxt.text = if (on) "" else "👂\n" + Sounds.t("گوێبگرە", "Listen", "استمع")
        wave.visibility = if (on) android.view.View.VISIBLE else android.view.View.GONE; wave.running = on
        stopTxt.visibility = wave.visibility; stopTxt.text = "■ " + Sounds.t("ڕاگرتن", "Stop", "إيقاف")
        btn.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) 0xFF2A2350.toInt() else violet); setStroke(px(3f), if (on) violet else 0x00000000) }
        state.text = if (on) "● " + Sounds.t("گوێ دەگرێت", "Listening", "يستمع") else "Nabistan"
        val k = ListenService.last
        lastV.text = if (k != null) {
            val m = ((System.currentTimeMillis() - ListenService.lastAt) / 60000).toInt()
            k.emoji + " " + k.name() + "  ·  " + (if (m < 1) Sounds.t("ئێستا", "now", "الآن") else "$m′")
        } else Sounds.t("هێشتا هیچ دەنگێک نییە", "No sounds yet", "لا أصوات بعد")
        modeV.text = if (ListenService.mode(this) == "all") "🎧  " + Sounds.t("هەموو هەڵبژێردراوەکان", "All chosen sounds", "كل الأصوات المختارة")
                     else "🚨  " + Sounds.t("تەنها مەترسی", "Danger only", "الخطر فقط")
        val code = Link.code(this)
        when {
            Link.linked(this) -> linkV.text = if (System.currentTimeMillis() - confirmUnlink < 3000) Sounds.t("دووبارە دابگرە بۆ پچڕاندن", "Tap again to unlink", "اضغط مجدداً لفك الربط")
                                              else "📱  " + Sounds.t("بەستراوە بە مۆبایل", "Linked to phone", "مرتبطة بالهاتف")
            code != null -> linkV.text = Sounds.t("لە ئەپی مۆبایل بینووسە:", "Type in the phone app:", "اكتبه في تطبيق الهاتف:") + "\n" + code.toCharArray().joinToString("  ")
            else -> linkV.text = "👤  " + Sounds.t("میوان · بەستنەوە بە مۆبایل", "Guest · link to phone", "ضيف · اربط بالهاتف")
        }
        linkV.textSize = if (code != null && !Link.linked(this)) 18f else 15f
    }

    override fun onResume() { super.onResume(); paint() }
    override fun onPause() { super.onPause(); wave.running = false }
    override fun onDestroy() { ListenService.onHeard = null; Link.onChange = null; super.onDestroy() }
}
