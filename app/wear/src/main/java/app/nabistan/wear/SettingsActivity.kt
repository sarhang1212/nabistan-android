package app.nabistan.wear

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The watch's own settings, made for a small round screen: big rows, one tap each, scroll with
 * the crown or a finger. Vibration and tone rows play what they changed to, so you feel it at once.
 */
class SettingsActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var sv: ScrollView
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * d).toInt()
    private val open = HashSet<String>()

    private val pats = listOf("off", "tap", "double", "heart", "wave", "long", "sos", "alarm")
    private val tones = listOf("off", "chime", "bell", "beep", "soft", "alarm", "bird")
    private fun patName(v: String) = when (v) {
        "off" -> Sounds.t("کوژاوە", "Off", "إيقاف"); "tap" -> Sounds.t("ترپەیەک", "One tap", "نقرة"); "double" -> Sounds.t("دوو ترپە", "Double", "نقرتان")
        "heart" -> Sounds.t("لێدانی دڵ", "Heartbeat", "نبض"); "wave" -> Sounds.t("شەپۆل", "Wave", "موجة"); "long" -> Sounds.t("درێژ", "Long", "طويل")
        "sos" -> "SOS"; else -> Sounds.t("ئاگادارکەرەوە", "Alarm", "إنذار") }
    private fun toneName(v: String) = when (v) {
        "off" -> Sounds.t("بێدەنگ", "Silent", "صامت"); "chime" -> Sounds.t("زەنگ", "Chime", "رنين"); "bell" -> Sounds.t("زەنگۆڵە", "Bell", "جرس")
        "beep" -> Sounds.t("بیپ", "Beep", "صفير"); "soft" -> Sounds.t("نەرم", "Soft", "خفيف"); "alarm" -> Sounds.t("سایرێن", "Siren", "صفارة")
        else -> Sounds.t("باڵندە", "Bird", "طائر") }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(34f), px(20f), px(60f)) }
        sv = ScrollView(this).apply { setBackgroundColor(0xFF0B0820.toInt()); isVerticalScrollBarEnabled = true; addView(list) }
        setContentView(sv)
        sv.requestFocus()      // the crown scrolls
        paint()
    }

    private fun head(t: String) = list.addView(TextView(this).apply {
        text = t; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(0xFFB5ADFF.toInt()); gravity = Gravity.CENTER
        setPadding(0, px(16f), 0, px(6f))
    })

    /** one big row: title on top, the current choice under it in green */
    private fun row(title: String, value: String, on: Boolean = true, color: Int = 0xFF2A2350.toInt(), indent: Boolean = false, tap: () -> Unit): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            minimumHeight = px(58f)
            setPadding(px(14f), px(10f), px(14f), px(10f))
            background = GradientDrawable().apply { cornerRadius = 26 * d; setColor(if (on) color else 0xFF17132E.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(7f); if (indent) { marginStart = px(8f); marginEnd = px(8f) } }
            addView(TextView(context).apply { text = title; textSize = 15.5f; gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (on) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt()) })
            if (value.isNotEmpty()) addView(TextView(context).apply { text = value; textSize = 13.5f; gravity = Gravity.CENTER
                setTextColor(if (on) 0xFF7CE0B5.toInt() else 0x77FFFFFF) })
            setOnClickListener { tap(); Link.sendCfg(this@SettingsActivity); val y = sv.scrollY; paint(); sv.post { sv.scrollTo(0, y) } }
        }
        list.addView(r); return r
    }

    private fun <T> next(cur: T, all: List<T>) = all[(all.indexOf(cur) + 1) % all.size]

    private fun paint() {
        list.removeAllViews()
        list.addView(TextView(this).apply { text = "⚙️ " + Sounds.t("ڕێکخستن", "Settings", "الإعدادات"); textSize = 18f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, 0, 0, px(4f)) })

        for ((lvl, title) in listOf("U" to "🚨 " + Sounds.t("دەنگی مەترسیدار", "Danger sounds", "أصوات الخطر"), "N" to "🔔 " + Sounds.t("دەنگی ئاسایی", "Everyday sounds", "الأصوات العادية"))) {
            head(title)
            val vk = "vib$lvl"; val v = Cfg.get(this, vk, if (lvl == "U") "alarm" else "double")
            row("📳 " + Sounds.t("لەرینەوە", "Vibration", "الاهتزاز"), patName(v), v != "off") { val n = next(v, pats); Cfg.set(this, vk, n); WAlerts.preview(this, "vib", n) }
            val tk = "tone$lvl"; val t = Cfg.get(this, tk, "off")
            row("🎵 " + Sounds.t("ئاواز", "Tone", "النغمة"), toneName(t), t != "off") { val n = next(t, tones); Cfg.set(this, tk, n); WAlerts.preview(this, "tone", n) }
        }
        head("⚙️ " + Sounds.t("گشتی", "General", "عام"))
        val st = Cfg.get(this, "str", "strong")
        row("💪 " + Sounds.t("هێزی لەرینەوە", "Strength", "القوة"), when (st) { "soft" -> Sounds.t("نەرم", "Soft", "خفيف"); "mid" -> Sounds.t("ناوەند", "Medium", "متوسط"); else -> Sounds.t("بەهێز", "Strong", "قوي") }) {
            val n = next(st, listOf("soft", "mid", "strong")); Cfg.set(this, "str", n); WAlerts.preview(this, "vib", Cfg.get(this, "vibU", "alarm")) }
        val vol = Cfg.get(this, "vol", "70")
        row("🔊 " + Sounds.t("بەرزیی ئاواز", "Tone volume", "مستوى الصوت"), "$vol%") {
            val n = next(vol, listOf("25", "50", "70", "100")); Cfg.set(this, "vol", n); WAlerts.preview(this, "tone", Cfg.get(this, "toneU", "off").let { if (it == "off") "chime" else it }) }
        val sc = Cfg.screen(this)
        row("🖥️ " + Sounds.t("شاشەی تەواو", "Full screen", "ملء الشاشة"),
            when (sc) { "urgent" -> Sounds.t("تەنها مەترسی", "Danger only", "الخطر فقط"); "off" -> Sounds.t("کوژاوە", "Off", "إيقاف"); else -> Sounds.t("هەموو", "All", "الكل") }, sc != "off") {
            Cfg.set(this, "screen", next(sc, listOf("all", "urgent", "off"))) }
        val se = Cfg.sens(this)
        row("🎚️ " + Sounds.t("هەستیاری", "Sensitivity", "الحساسية"),
            when (se) { "low" -> Sounds.t("کەم", "Low", "منخفضة"); "high" -> Sounds.t("زۆر", "High", "عالية"); else -> Sounds.t("ناوەند", "Medium", "متوسطة") }) {
            Cfg.set(this, "sens", next(se, listOf("low", "mid", "high"))) }
        if (Link.linked(this)) row("📱 " + Sounds.t("ناردن بۆ مۆبایل", "Send to phone", "إرسال للهاتف"),
            if (Cfg.toPhone(this)) Sounds.t("بەڵێ", "Yes", "نعم") else Sounds.t("نەخێر", "No", "لا"), Cfg.toPhone(this)) { Cfg.setPhone(this, !Cfg.toPhone(this)) }

        head("🎧 " + Sounds.t("کام دەنگانە؟", "Which sounds?", "أي الأصوات؟"))
        for (g in Sounds.groups) {
            val ks = Sounds.kinds.filter { it.cat == g.id }
            val n = ks.count { Cfg.isOn(this, it.id) }
            val isOpen = g.id in open
            row(g.emoji + " " + g.name() + (if (isOpen) "  ⌃" else "  ⌄"), "$n / ${ks.size}", n > 0, color = (g.color and 0x00FFFFFF) or 0x66000000) {
                if (isOpen) open.remove(g.id) else open.add(g.id) }
            if (isOpen) {
                val all = n == ks.size
                row(if (all) Sounds.t("هەمووی بکوژێنەوە", "Turn all off", "إيقاف الكل") else Sounds.t("هەمووی هەڵبکە", "Turn all on", "تشغيل الكل"), "", true, 0xFF3A3170.toInt(), true) {
                    Cfg.setMany(this, ks.map { it.id }, !all) }
                for (k in ks) {
                    val on = Cfg.isOn(this, k.id)
                    row(k.emoji + " " + k.name() + (if (k.urgent) " ❗" else ""), if (on) "✓" else "✕", on, indent = true) { Cfg.setOn(this, k.id, !on) }
                }
            }
        }
    }
}
