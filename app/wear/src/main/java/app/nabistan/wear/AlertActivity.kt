package app.nabistan.wear

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** The sound, big and clear on the whole watch face. Tap to close; it closes by itself after 10 seconds. */
class AlertActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val k = Sounds.kinds.find { it.id == intent.getStringExtra("id") } ?: run { finish(); return }
        val dark = (k.color and 0xFEFEFE shr 1) or (0xFF shl 24)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(k.color, dark))
            setOnClickListener { finish() }
        }
        root.addView(TextView(this).apply { text = k.emoji; textSize = 52f; gravity = Gravity.CENTER })
        root.addView(TextView(this).apply {
            text = k.name(); textSize = 20f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(24, 8, 24, 0)
        })
        root.addView(TextView(this).apply {
            text = if (k.urgent) Sounds.t("ئاگاداربە!", "Be careful!", "انتبه!") else Sounds.t("لە نزیکتە", "Near you", "بالقرب منك")
            textSize = 13f; setTextColor(0xDDFFFFFF.toInt()); gravity = Gravity.CENTER
        })
        setContentView(root)
        h.postDelayed({ finish() }, 10_000)
    }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }
}
