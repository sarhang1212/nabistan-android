package app.nabistan.wear

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The watch's own settings: which sounds to warn about and how. Scroll with the crown or a finger. */
class SettingsActivity : Activity() {
    private lateinit var list: LinearLayout
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * d).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(22f), px(30f), px(22f), px(46f)) }
        val sv = ScrollView(this).apply { setBackgroundColor(0xFF0B0820.toInt()); isVerticalScrollBarEnabled = false; addView(list) }
        setContentView(sv)
        sv.requestFocus()
        paint()
    }

    private fun head(t: String) = list.addView(TextView(this).apply {
        text = t; textSize = 11f; setTextColor(0xFF9C95D9.toInt()); gravity = Gravity.CENTER; setPadding(0, px(10f), 0, px(4f))
    })

    private fun row(title: String, value: String, on: Boolean, tap: () -> Unit) = list.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12f), px(9f), px(12f), px(9f))
        background = GradientDrawable().apply { cornerRadius = 18 * d; setColor(if (on) 0xFF2A2350.toInt() else 0xFF17132E.toInt()) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(5f) }
        addView(TextView(context).apply { text = title; textSize = 12.5f; setTextColor(if (on) 0xFFFFFFFF.toInt() else 0x88FFFFFF.toInt()) },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { text = value; textSize = 12f; setTypeface(typeface, Typeface.BOLD); setTextColor(if (on) 0xFF7CE0B5.toInt() else 0x66FFFFFF) })
        setOnClickListener { tap(); changed() }
    })

    private fun changed() { Link.sendCfg(this); paint() }

    private fun cycle(cur: String, all: List<String>) = all[(all.indexOf(cur) + 1) % all.size]

    private fun paint() {
        list.removeAllViews()
        list.addView(TextView(this).apply { text = "⚙️ " + Sounds.t("ڕێکخستن", "Settings", "الإعدادات"); textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER })
        head(Sounds.t("ئاگادارکردنەوە", "Alerts", "التنبيهات"))
        val vib = Cfg.vib(this)
        row("📳 " + Sounds.t("لەرینەوە", "Vibration", "الاهتزاز"),
            when (vib) { "soft" -> Sounds.t("نەرم", "Soft", "خفيف"); "off" -> Sounds.t("کوژاوە", "Off", "إيقاف"); else -> Sounds.t("بەهێز", "Strong", "قوي") }, vib != "off") {
            Cfg.set(this, "vib", cycle(vib, listOf("strong", "soft", "off"))) }
        val sc = Cfg.screen(this)
        row("🖥️ " + Sounds.t("شاشەی تەواو", "Full screen", "ملء الشاشة"),
            when (sc) { "urgent" -> Sounds.t("مەترسی", "Danger", "الخطر"); "off" -> Sounds.t("کوژاوە", "Off", "إيقاف"); else -> Sounds.t("هەموو", "All", "الكل") }, sc != "off") {
            Cfg.set(this, "screen", cycle(sc, listOf("all", "urgent", "off"))) }
        val se = Cfg.sens(this)
        row("🎚️ " + Sounds.t("هەستیاری", "Sensitivity", "الحساسية"),
            when (se) { "low" -> Sounds.t("کەم", "Low", "منخفضة"); "high" -> Sounds.t("زۆر", "High", "عالية"); else -> Sounds.t("ناوەند", "Medium", "متوسطة") }, true) {
            Cfg.set(this, "sens", cycle(se, listOf("low", "mid", "high"))) }
        if (Link.linked(this)) row("📱 " + Sounds.t("ناردن بۆ مۆبایل", "Send to phone", "إرسال للهاتف"),
            if (Cfg.toPhone(this)) "✓" else "✕", Cfg.toPhone(this)) { Cfg.setPhone(this, !Cfg.toPhone(this)) }
        head("🚨 " + Sounds.t("دەنگە مەترسیدارەکان", "Danger sounds", "أصوات الخطر"))
        for (k in Sounds.kinds.filter { it.urgent }) soundRow(k)
        head("🏠 " + Sounds.t("ماڵ و خەڵک", "Home & people", "المنزل والناس"))
        for (k in Sounds.kinds.filter { !it.urgent }) soundRow(k)
    }

    private fun soundRow(k: Kind) {
        val on = Cfg.isOn(this, k.id)
        row(k.emoji + " " + k.name(), if (on) "✓" else "✕", on) { Cfg.setOn(this, k.id, !on) }
    }
}
