package app.nabistan.wear

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** The watch dashboard: how many sounds today, at which hours, which kinds, and each one with its time. */
class DashActivity : Activity() {
    private lateinit var list: LinearLayout
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * d).toInt()
    private var confirmClear = 0L
    private var range = 0     // 0 = today, 1 = 7 days

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(20f), px(30f), px(20f), px(60f)) }
        val sv = ScrollView(this).apply { setBackgroundColor(0xFF0B0820.toInt()); addView(list) }
        setContentView(sv); sv.requestFocus()
        paint()
    }

    private fun tv(t: String, size: Float, color: Int = 0xFFFFFFFF.toInt(), bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER; if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    private fun card(color: Int = 0xFF1B1640.toInt()) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(12f), px(10f), px(12f), px(10f))
        background = GradientDrawable().apply { cornerRadius = 22 * d; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(7f) }
    }
    private fun hm(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { "%02d:%02d".format(it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE)) }
    private fun dayStart(back: Int) = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.DAY_OF_YEAR, -back) }.timeInMillis

    private fun paint() {
        list.removeAllViews()
        list.addView(tv("📊 " + Sounds.t("داشبۆرد", "Dashboard", "لوحة المعلومات"), 18f, bold = true))
        // today / 7 days
        list.addView(TextView(this).apply {
            text = if (range == 0) Sounds.t("ئەمڕۆ ⇄", "Today ⇄", "اليوم ⇄") else Sounds.t("٧ ڕۆژی ڕابردوو ⇄", "Last 7 days ⇄", "آخر ٧ أيام ⇄")
            textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFFB5ADFF.toInt()); setTypeface(typeface, Typeface.BOLD)
            minHeight = px(46f); setPadding(0, px(6f), 0, px(6f))
            setOnClickListener { range = 1 - range; paint() }
        })
        val from = if (range == 0) dayStart(0) else dayStart(6)
        val all = WLog.all(this)
        val es = all.filter { it.t >= from }
        val urgent = es.count { Sounds.byId[it.id]?.urgent == true }
        // big numbers
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(-1, -2) }
        for ((num, lab, col) in listOf(Triple(es.size, Sounds.t("هەموو", "All", "الكل"), 0xFF2A2350.toInt()), Triple(urgent, "🚨 " + Sounds.t("مەترسی", "Danger", "خطر"), 0xFF5A1626.toInt()))) {
            row.addView(card(col).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(3f); marginEnd = px(3f) }
                addView(tv("$num", 26f, bold = true)); addView(tv(lab, 12f, 0xCCFFFFFF.toInt()))
            })
        }
        list.addView(row)
        // which hours
        list.addView(card().apply {
            addView(tv(Sounds.t("لە کام کاتژمێردا", "At which hours", "في أي ساعة"), 12.5f, 0xFFB5ADFF.toInt()))
            val counts = IntArray(24); val danger = IntArray(24)
            val cal = Calendar.getInstance()
            for (e in es) { cal.timeInMillis = e.t; val h = cal.get(Calendar.HOUR_OF_DAY); counts[h]++; if (Sounds.byId[e.id]?.urgent == true) danger[h]++ }
            addView(Hours(this@DashActivity, counts, danger), LinearLayout.LayoutParams(-1, px(70f)).apply { topMargin = px(6f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                for (l in listOf("0", "6", "12", "18", "24")) addView(tv(l, 9.5f, 0x88FFFFFF.toInt()), LinearLayout.LayoutParams(0, -2, 1f))
            })
        })
        // which kinds
        val byGroup = es.groupBy { Sounds.byId[it.id]?.cat ?: "" }.mapValues { it.value.size }.entries.sortedByDescending { it.value }.take(4)
        if (byGroup.isNotEmpty()) list.addView(card().apply {
            addView(tv(Sounds.t("زۆرترین", "Most heard", "الأكثر"), 12.5f, 0xFFB5ADFF.toInt()))
            for ((g, n) in byGroup) {
                val grp = Sounds.groups.find { it.id == g } ?: continue
                addView(tv(grp.emoji + " " + grp.name() + "  ·  " + n, 14f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4f) })
            }
        })
        // each one, newest first
        list.addView(tv(Sounds.t("تۆمار", "Log", "السجل"), 13f, 0xFFB5ADFF.toInt(), true).apply { setPadding(0, px(14f), 0, px(4f)) })
        if (es.isEmpty()) list.addView(tv(Sounds.t("هێشتا هیچ تۆمار نەکراوە", "Nothing yet", "لا شيء بعد"), 13.5f, 0x99FFFFFF.toInt()))
        var lastDay = -1
        for (e in es.take(80)) {
            val k = Sounds.byId[e.id] ?: continue
            val cal = Calendar.getInstance().apply { timeInMillis = e.t }
            val day = cal.get(Calendar.DAY_OF_YEAR)
            if (range == 1 && day != lastDay) {
                lastDay = day
                val back = ((dayStart(0) - dayStart(0).let { _ -> Calendar.getInstance().apply { timeInMillis = e.t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }) / 86_400_000).toInt()
                list.addView(tv(when (back) { 0 -> Sounds.t("ئەمڕۆ", "Today", "اليوم"); 1 -> Sounds.t("دوێنێ", "Yesterday", "أمس")
                    else -> "%d/%d".format(cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.MONTH) + 1) }, 12f, 0x99FFFFFF.toInt()).apply { setPadding(0, px(8f), 0, px(2f)) })
            }
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(50f); setPadding(px(12f), px(6f), px(12f), px(6f))
                background = GradientDrawable().apply { cornerRadius = 25 * d; setColor(if (k.urgent) 0xFF4A1424.toInt() else 0xFF1B1640.toInt()) }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(5f) }
                addView(TextView(context).apply { text = hm(e.t); textSize = 14f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); setTextColor(0xFF7CE0B5.toInt()) })
                addView(TextView(context).apply { text = "  " + k.emoji + " " + k.name(); textSize = 14.5f; setTextColor(0xFFFFFFFF.toInt()); maxLines = 2 },
                    LinearLayout.LayoutParams(0, -2, 1f))
                val dist = WLog.distance(e.lv)
                if (dist.isNotEmpty()) addView(TextView(context).apply { text = dist; textSize = 11.5f; setTextColor(0xFFB5ADFF.toInt()) })
            })
        }
        if (all.isNotEmpty()) list.addView(TextView(this).apply {
            text = if (System.currentTimeMillis() - confirmClear < 3000) Sounds.t("دووبارە دابگرە بۆ سڕینەوە", "Tap again to clear", "اضغط مجدداً للمسح") else "🗑️ " + Sounds.t("سڕینەوەی تۆمار", "Clear log", "مسح السجل")
            textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFFFF8A9A.toInt()); minHeight = px(52f); setPadding(0, px(14f), 0, 0)
            setOnClickListener {
                val now = System.currentTimeMillis()
                if (now - confirmClear < 3000) { WLog.clear(this@DashActivity); confirmClear = 0 } else confirmClear = now
                paint()
            }
        })
    }

    /** 24 small bars, one per hour; the red part is danger sounds */
    private class Hours(c: Context, val n: IntArray, val red: IntArray) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val r = RectF()
        override fun onDraw(cv: Canvas) {
            val max = maxOf(1, n.maxOrNull() ?: 1)
            val w = width / 24f; val h = height.toFloat()
            for (i in 0 until 24) {
                val x = i * w + w * 0.15f; val bw = w * 0.7f
                p.color = 0x22FFFFFF; r.set(x, h - 3f, x + bw, h); cv.drawRoundRect(r, 2f, 2f, p)
                if (n[i] == 0) continue
                val bh = maxOf(4f, h * n[i] / max)
                p.color = 0xFF7C6CFF.toInt(); r.set(x, h - bh, x + bw, h); cv.drawRoundRect(r, bw / 2, bw / 2, p)
                if (red[i] > 0) { p.color = 0xFFFF4D5E.toInt(); r.set(x, h - bh * red[i] / n[i], x + bw, h); cv.drawRoundRect(r, bw / 2, bw / 2, p) }
            }
        }
    }
}
