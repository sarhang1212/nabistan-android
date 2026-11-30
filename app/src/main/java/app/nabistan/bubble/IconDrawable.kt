package app.nabistan.bubble

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Small line icons drawn in code, so they stay sharp at every bubble size:
 * "close", "minimize", "glass", "resize", "ear".
 */
class IconDrawable(private val kind: String, private val color: Int = 0xFFFFFFFF.toInt()) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = this@IconDrawable.color
    }
    private val path = Path()

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val u = s / 24f                       // a 24-unit grid, like Material icons
        fun x(v: Float) = cx + (v - 12f) * u
        fun y(v: Float) = cy + (v - 12f) * u
        p.strokeWidth = 2.1f * u
        p.style = Paint.Style.STROKE
        path.reset()
        when (kind) {
            "close" -> {
                c.drawLine(x(7f), y(7f), x(17f), y(17f), p)
                c.drawLine(x(17f), y(7f), x(7f), y(17f), p)
            }
            "minimize" -> {
                // a chevron pointing down: fold the bubble away
                path.moveTo(x(6.5f), y(9.5f)); path.lineTo(x(12f), y(15f)); path.lineTo(x(17.5f), y(9.5f))
                c.drawPath(path, p)
            }
            "glass" -> {
                // a drop, half filled: how see-through the bubble is
                path.moveTo(x(12f), y(4f))
                path.cubicTo(x(15.5f), y(8.5f), x(18f), y(11.5f), x(18f), y(14.2f))
                path.cubicTo(x(18f), y(17.6f), x(15.3f), y(20f), x(12f), y(20f))
                path.cubicTo(x(8.7f), y(20f), x(6f), y(17.6f), x(6f), y(14.2f))
                path.cubicTo(x(6f), y(11.5f), x(8.5f), y(8.5f), x(12f), y(4f))
                path.close()
                c.drawPath(path, p)
                val f = Path()
                f.moveTo(x(6.3f), y(14.5f)); f.lineTo(x(17.7f), y(14.5f))
                f.cubicTo(x(17.4f), y(17.7f), x(15f), y(19.6f), x(12f), y(19.6f))
                f.cubicTo(x(9f), y(19.6f), x(6.6f), y(17.7f), x(6.3f), y(14.5f))
                f.close()
                p.style = Paint.Style.FILL
                c.drawPath(f, p)
            }
            "resize" -> {
                // two small arrows pulling the corner apart
                c.drawLine(x(7f), y(17f), x(17f), y(7f), p)
                path.moveTo(x(11.5f), y(7f)); path.lineTo(x(17f), y(7f)); path.lineTo(x(17f), y(12.5f))
                path.moveTo(x(7f), y(11.5f)); path.lineTo(x(7f), y(17f)); path.lineTo(x(12.5f), y(17f))
                c.drawPath(path, p)
            }
            "back" -> { path.moveTo(x(14.5f), y(6f)); path.lineTo(x(8.5f), y(12f)); path.lineTo(x(14.5f), y(18f)); c.drawPath(path, p) }
            "fwd" -> { path.moveTo(x(9.5f), y(6f)); path.lineTo(x(15.5f), y(12f)); path.lineTo(x(9.5f), y(18f)); c.drawPath(path, p) }
            "reload" -> {
                c.drawArc(RectF(x(5.5f), y(5.5f), x(18.5f), y(18.5f)), -60f, 300f, false, p)
                path.moveTo(x(18.6f), y(4.6f)); path.lineTo(x(18.4f), y(8.8f)); path.lineTo(x(14.3f), y(8.4f)); c.drawPath(path, p)
            }
            "home" -> {
                path.moveTo(x(4.5f), y(11f)); path.lineTo(x(12f), y(4.5f)); path.lineTo(x(19.5f), y(11f))
                path.moveTo(x(7f), y(9.5f)); path.lineTo(x(7f), y(19f)); path.lineTo(x(17f), y(19f)); path.lineTo(x(17f), y(9.5f))
                c.drawPath(path, p)
            }
            "more" -> {
                p.style = Paint.Style.FILL
                c.drawCircle(cx, y(6f), 1.6f * u, p); c.drawCircle(cx, cy, 1.6f * u, p); c.drawCircle(cx, y(18f), 1.6f * u, p)
                p.style = Paint.Style.STROKE
            }
            "cc" -> {
                c.drawRoundRect(RectF(x(3.5f), y(6f), x(20.5f), y(18f)), 3f * u, 3f * u, p)
                c.drawArc(RectF(x(6.5f), y(9.2f), x(11.3f), y(14.8f)), 45f, 270f, false, p)
                c.drawArc(RectF(x(12.7f), y(9.2f), x(17.5f), y(14.8f)), 45f, 270f, false, p)
            }
            "speaker" -> {
                path.moveTo(x(4f), y(9.5f)); path.lineTo(x(8f), y(9.5f)); path.lineTo(x(12.5f), y(5.5f)); path.lineTo(x(12.5f), y(18.5f))
                path.lineTo(x(8f), y(14.5f)); path.lineTo(x(4f), y(14.5f)); path.close(); c.drawPath(path, p)
                c.drawArc(RectF(x(12f), y(8.5f), x(17f), y(15.5f)), -55f, 110f, false, p)
                c.drawArc(RectF(x(12f), y(5.5f), x(20.5f), y(18.5f)), -55f, 110f, false, p)
            }
            "hand" -> {
                c.drawLine(x(8.5f), y(12f), x(8.5f), y(6.5f), p); c.drawLine(x(11f), y(11f), x(11f), y(4.5f), p)
                c.drawLine(x(13.5f), y(11f), x(13.5f), y(5.5f), p); c.drawLine(x(16f), y(12f), x(16f), y(7.5f), p)
                c.drawLine(x(7f), y(15f), x(5f), y(12f), p)
                c.drawRoundRect(RectF(x(7f), y(11.5f), x(17.5f), y(20f)), 3.5f * u, 3.5f * u, p)
            }
            "desktop" -> {
                c.drawRoundRect(RectF(x(3.5f), y(5f), x(20.5f), y(16f)), 2f * u, 2f * u, p)
                c.drawLine(x(12f), y(16f), x(12f), y(19.5f), p); c.drawLine(x(8.5f), y(19.5f), x(15.5f), y(19.5f), p)
            }
            "menu" -> {
                c.drawLine(x(6f), y(8f), x(18f), y(8f), p)
                c.drawLine(x(6f), y(12f), x(18f), y(12f), p)
                c.drawLine(x(6f), y(16f), x(18f), y(16f), p)
            }
            "plus" -> { c.drawLine(x(12f), y(6.5f), x(12f), y(17.5f), p); c.drawLine(x(6.5f), y(12f), x(17.5f), y(12f), p) }
            "minus" -> c.drawLine(x(6.5f), y(12f), x(17.5f), y(12f), p)
            "palette" -> {
                c.drawCircle(cx, cy, 8f * u, p)
                p.style = Paint.Style.FILL
                c.drawCircle(x(9f), y(10f), 1.4f * u, p); c.drawCircle(x(12.5f), y(8f), 1.4f * u, p); c.drawCircle(x(15.5f), y(10.5f), 1.4f * u, p)
                p.style = Paint.Style.STROKE
            }
            "phone" -> {
                // a phone with a play sign: sound coming from inside the phone (videos, apps)
                val r = RectF(x(7f), y(3f), x(17f), y(21f))
                c.drawRoundRect(r, 2.4f * u, 2.4f * u, p)
                c.drawLine(x(10.8f), y(18.2f), x(13.2f), y(18.2f), p)
                path.moveTo(x(10.6f), y(8.6f)); path.lineTo(x(14.6f), y(11f)); path.lineTo(x(10.6f), y(13.4f)); path.close()
                p.style = Paint.Style.FILL; c.drawPath(path, p); p.style = Paint.Style.STROKE
            }
            "mic" -> {
                // a microphone: sound from the room around the phone
                c.drawRoundRect(RectF(x(9.2f), y(3f), x(14.8f), y(14f)), 2.8f * u, 2.8f * u, p)
                c.drawArc(RectF(x(6f), y(6.5f), x(18f), y(17f)), 20f, 140f, false, p)
                c.drawLine(x(12f), y(17f), x(12f), y(20.5f), p)
                c.drawLine(x(9f), y(20.5f), x(15f), y(20.5f), p)
            }
            "ear" -> {
                path.moveTo(x(8f), y(9.5f))
                path.cubicTo(x(8f), y(6.2f), x(10.4f), y(4f), x(13f), y(4f))
                path.cubicTo(x(15.8f), y(4f), x(18f), y(6.2f), x(18f), y(9.2f))
                path.cubicTo(x(18f), y(12.2f), x(15f), y(13f), x(14.6f), y(15.6f))
                path.cubicTo(x(14.2f), y(18.6f), x(12.6f), y(20f), x(10.8f), y(20f))
                path.cubicTo(x(9.6f), y(20f), x(8.6f), y(19.4f), x(8f), y(18.4f))
                c.drawPath(path, p)
                val q = Path()
                q.moveTo(x(11f), y(10f)); q.cubicTo(x(11f), y(8.4f), x(12f), y(7.4f), x(13.2f), y(7.4f))
                q.cubicTo(x(14.4f), y(7.4f), x(15.3f), y(8.3f), x(15.3f), y(9.5f))
                c.drawPath(q, p)
                val o = RectF(x(2.2f), y(8.2f), x(6.6f), y(15.8f))
                c.drawArc(o, 120f, 120f, false, p)
            }
        }
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
