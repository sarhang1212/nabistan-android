package app.nabistan.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A live sound wave: bars that follow how loud it is around you, drawn from the newest tenths of a second. */
class WaveView(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val shown = FloatArray(11)
    private val r = RectF()
    var running = false
        set(v) { field = v; invalidate() }

    override fun onDraw(cv: Canvas) {
        val n = shown.size
        val lv = ListenService.levels; val p = ListenService.levelPos
        val w = width.toFloat(); val h = height.toFloat()
        val gap = w / (n * 2f); val bw = gap * 1.1f
        val t = System.currentTimeMillis() / 160.0
        for (i in 0 until n) {
            // the middle bars use the newest sound, the outer ones older sound: the wave seems to spread outwards
            val age = kotlin.math.abs(i - n / 2)
            val raw = if (p > 0) lv[((p - 1 - age) % lv.size + lv.size) % lv.size] else 0f
            val idle = 0.08f + 0.04f * kotlin.math.sin(t + i).toFloat()          // a small breath even when it is quiet
            val target = maxOf(idle, raw * (1f - age * 0.07f))
            shown[i] += (target - shown[i]) * 0.35f
            val bh = (0.12f + shown[i] * 0.88f) * h
            val x = gap / 2 + i * gap * 2f - bw / 2 + gap / 2
            r.set(x, (h - bh) / 2, x + bw, (h + bh) / 2)
            paint.alpha = (150 + 105 * shown[i]).toInt().coerceIn(0, 255)
            cv.drawRoundRect(r, bw / 2, bw / 2, paint)
        }
        if (running) postInvalidateOnAnimation()
    }
}
