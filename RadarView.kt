package app.nabistan.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * A full-screen sound radar. Each sound the watch recognised is a coloured dot (the colour of its group):
 * near the centre = it was loud (probably near you), at the edge = it was quiet (probably far).
 * A dot stays 10 seconds (fading in its last 4), so the radar never gets crowded; everything stays in the dashboard. A light sound wave breathes around the middle while there is sound.
 * The watch has one microphone, so it can tell loud/quiet but not the direction: each kind of sound keeps its own place on the circle.
 */
class RadarView(c: Context) : View(c) {
    private val LIFE = 10f      // seconds a dot stays on the radar
    var running = false
        set(v) { field = v; invalidate() }
    var onCenterTap: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * d }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private var sweep: SweepGradient? = null
    private var bg: RadialGradient? = null
    private var smooth = 0f
    private var downX = 0f; private var downY = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f; val cy = h / 2f
        sweep = SweepGradient(cx, cy, intArrayOf(0x00000000, 0x0034E0B0, 0x6634E0B0, 0x0034E0B0), floatArrayOf(0f, 0.72f, 0.995f, 1f))
        bg = RadialGradient(cx, cy, min(w, h) / 2f, intArrayOf(0xFF13183A.toInt(), 0xFF0B0820.toInt(), 0xFF05040F.toInt()), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
    }

    /** a stable place on the circle for each kind of sound */
    private fun angleOf(id: String): Double = Math.toRadians(((id.hashCode() and 0x7fffffff) % 360).toDouble())

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val cy = h / 2
        val R = min(w, h) / 2f - 4 * d
        val now = System.currentTimeMillis()
        fill.shader = bg; fill.alpha = 255; cv.drawCircle(cx, cy, min(w, h) / 2f + 40 * d, fill); fill.shader = null

        // rings: near, middle, far
        val labels = listOf(Sounds.t("نزیک", "near", "قريب"), Sounds.t("ناوەند", "mid", "متوسط"), Sounds.t("دوور", "far", "بعيد"))
        val rs = floatArrayOf(0.36f, 0.64f, 0.92f)
        for (i in 0..2) {
            ring.color = if (running) 0x5534E0B0 else 0x33FFFFFF
            cv.drawCircle(cx, cy, R * rs[i], ring)
            txt.textSize = 9.5f * d; txt.color = if (running) 0x9934E0B0.toInt() else 0x66FFFFFF
            cv.drawText(labels[i], cx, cy - R * rs[i] + 12 * d, txt)
        }
        ring.color = 0x22FFFFFF
        cv.drawLine(cx - R, cy, cx + R, cy, ring); cv.drawLine(cx, cy - R, cx, cy + R, ring)

        // the turning sweep
        val turn = (now % 4000L) / 4000f * 360f
        if (running) {
            cv.save(); cv.rotate(turn, cx, cy)
            fill.shader = sweep; cv.drawCircle(cx, cy, R * 0.98f, fill); fill.shader = null
            cv.restore()
        }

        // a light sound wave around the middle, only when there is sound
        val lv = ListenService.levels; val p = ListenService.levelPos
        val cur = if (running && p > 0) lv[(p - 1) % lv.size] else 0f
        smooth += (cur - smooth) * 0.25f
        if (running && smooth > 0.06f) {
            path.reset()
            val n = 96; val base = R * 0.5f
            for (i in 0..n) {
                val a = i * 2 * Math.PI / n
                val s = lv[((p - 1 - (i % lv.size)) % lv.size + lv.size) % lv.size]
                val r = base + R * 0.22f * s * (0.55f + 0.45f * sin(a * 5 + now / 260.0).toFloat())
                val x = cx + (r * cos(a)).toFloat(); val y = cy + (r * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            wave.color = Color.argb((40 + 120 * smooth).toInt().coerceAtMost(150), 190, 180, 255)
            cv.drawPath(path, wave)
        }

        // the sounds: coloured dots
        val bl = synchronized(ListenService.blips) { ListenService.blips.toList() }
        val newest = bl.maxOfOrNull { it.t } ?: 0L
        for (b in bl) {
            val age = (now - b.t) / 1000f
            if (age > LIFE) continue
            val k = Sounds.byId[b.id] ?: continue
            val fade = if (age < LIFE - 4f) 1f else ((LIFE - age) / 4f).coerceIn(0f, 1f)
            val rr = R * (0.18f + 0.76f * (1f - b.lv).coerceIn(0f, 1f))
            val a = angleOf(b.id)
            val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat()
            // brighter when the sweep passes over it
            var diff = ((Math.toDegrees(a) - turn) % 360 + 360) % 360
            val hit = if (running && diff > 340) 1f - (360 - diff.toFloat()) / 20f else 0f
            val isNew = b.t == newest && age < LIFE
            val pulse = if (isNew) (0.5f + 0.5f * sin(now / 140.0).toFloat()) else 0f
            fill.color = k.color
            fill.alpha = (60 * fade + 70 * hit + 60 * pulse).toInt().coerceIn(0, 255)
            cv.drawCircle(x, y, (11 + 6 * pulse) * d * (0.7f + 0.3f * fade), fill)
            fill.alpha = (255 * fade).toInt()
            cv.drawCircle(x, y, (if (isNew) 6.5f else 4.5f) * d, fill)
            txt.textSize = (if (isNew) 15f else 12f) * d; txt.color = Color.argb((255 * fade).toInt(), 255, 255, 255)
            cv.drawText(k.emoji, x, y - 9 * d, txt)
        }

        // the centre: listen / stop
        val cr = R * 0.2f
        fill.color = if (running) 0xFF2A2350.toInt() else 0xFF4B3BD6.toInt(); fill.alpha = 255
        cv.drawCircle(cx, cy, cr, fill)
        ring.color = 0xFF7C6CFF.toInt(); cv.drawCircle(cx, cy, cr, ring)
        txt.color = Color.WHITE; txt.typeface = Typeface.DEFAULT_BOLD
        if (running) {
            txt.textSize = 18f * d; cv.drawText("■", cx, cy + 2 * d, txt)
            txt.textSize = 10f * d; cv.drawText(Sounds.t("ڕاگرتن", "Stop", "إيقاف"), cx, cy + 15 * d, txt)
        } else {
            txt.textSize = 20f * d; cv.drawText("👂", cx, cy + 2 * d, txt)
            txt.textSize = 10.5f * d; cv.drawText(Sounds.t("گوێبگرە", "Listen", "استمع"), cx, cy + 16 * d, txt)
        }
        txt.typeface = Typeface.DEFAULT
        if (running || bl.any { now - it.t < LIFE * 1000 }) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; return true }
            MotionEvent.ACTION_UP -> {
                val R = min(width, height) / 2f
                if (abs(e.x - downX) < 12 * d && abs(e.y - downY) < 12 * d && hypot(e.x - width / 2f, e.y - height / 2f) < R * 0.3f) {
                    performClick(); onCenterTap?.invoke()
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
