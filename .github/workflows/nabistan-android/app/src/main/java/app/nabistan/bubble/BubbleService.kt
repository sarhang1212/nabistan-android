package app.nabistan.bubble

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class BubbleService : Service() {
    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_SOURCE = "source"
        const val ACTION_STOP = "app.nabistan.bubble.STOP"
        private const val CHANNEL = "bubble"
        @Volatile var running = false
    }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var root: FrameLayout? = null
    private var card: FrameLayout? = null
    private var icon: ImageView? = null
    private var web: WebView? = null
    private var projection: MediaProjection? = null
    private var listener: AudioListener? = null
    private val main = Handler(Looper.getMainLooper())
    private val stt = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger(0)
    private var webReady = false
    private val waiting = ArrayList<String>()
    private var lastStatus: String? = null
    private var sizeIdx = 1
    private val sizes = arrayOf(intArrayOf(140, 186), intArrayOf(180, 240), intArrayOf(230, 306))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val source = intent?.getStringExtra(EXTRA_SOURCE) ?: "test"
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        }
        if (source != "test") {
            if (!goForeground(source == "apps" && data != null)) { stopSelf(); return START_NOT_STICKY }
        }
        running = true
        if (root == null) showBubble()
        stopAudio()
        startAudio(source, code, data)
        return START_NOT_STICKY
    }

    private fun goForeground(projectionType: Boolean): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "بڵقی نابیستان", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("نابیستان گوێ دەگرێت")
            .setContentText("قسەکان دەکرێنە ئاماژە")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), "ڕاگرتن", stop).build())
            .setOngoing(true)
            .build()
        val type = if (projectionType) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return try { startForeground(7, n, type); true } catch (e: Exception) { false }
    }

    /* ---------------- floating bubble ---------------- */
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun showBubble() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dp = resources.displayMetrics.density
        val r = FrameLayout(this)
        val c = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(Color.parseColor("#0A4245")) }
            clipToOutline = true
            elevation = 10 * dp
        }
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val w = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0A4245"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            addJavascriptInterface(Bridge(), "NabistanAndroid")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
                override fun onPageFinished(view: WebView, url: String) {
                    main.postDelayed({ if (!webReady) onWebReady() }, 3000)
                }
            }
            loadUrl("https://appassets.androidplatform.net/assets/web/index.html?bubble=1")
        }
        c.addView(w, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // small buttons: move, size, hide, close
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), 0) }
        fun btn(label: String): TextView = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#66000000")) }
            layoutParams = LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply { marginEnd = (4 * dp).toInt() }
        }
        val move = btn("✥")
        val size = btn("⤢")
        val hide = btn("–")
        val close = btn("✕")
        bar.addView(move); bar.addView(size); bar.addView(hide); bar.addView(close)
        c.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.LEFT))

        val ic = ImageView(this).apply {
            setImageResource(R.drawable.bubble_icon)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#0D5559")) }
            clipToOutline = true
            elevation = 10 * dp
            visibility = View.GONE
        }
        r.addView(c, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        r.addView(ic, FrameLayout.LayoutParams((60 * dp).toInt(), (60 * dp).toInt()))

        lp = WindowManager.LayoutParams(
            (sizes[sizeIdx][0] * dp).toInt(), (sizes[sizeIdx][1] * dp).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (resources.displayMetrics.widthPixels - sizes[sizeIdx][0] * dp - 12 * dp).toInt()
            y = (120 * dp).toInt()
        }

        move.setOnTouchListener(dragger(null))
        ic.setOnTouchListener(dragger { expand(true) })
        size.setOnClickListener {
            sizeIdx = (sizeIdx + 1) % sizes.size
            lp.width = (sizes[sizeIdx][0] * dp).toInt(); lp.height = (sizes[sizeIdx][1] * dp).toInt()
            wm.updateViewLayout(r, lp)
        }
        hide.setOnClickListener { expand(false) }
        close.setOnClickListener { stopSelf() }

        root = r; card = c; icon = ic; web = w
        wm.addView(r, lp)
    }

    private fun expand(open: Boolean) {
        val dp = resources.displayMetrics.density
        card?.visibility = if (open) View.VISIBLE else View.GONE
        icon?.visibility = if (open) View.GONE else View.VISIBLE
        lp.width = if (open) (sizes[sizeIdx][0] * dp).toInt() else (60 * dp).toInt()
        lp.height = if (open) (sizes[sizeIdx][1] * dp).toInt() else (60 * dp).toInt()
        root?.let { wm.updateViewLayout(it, lp) }
    }

    private fun dragger(onTap: (() -> Unit)?): View.OnTouchListener {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        val slop = 8 * resources.displayMetrics.density
        return View.OnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - tx; val dy = e.rawY - ty
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) { lp.x = sx + dx.toInt(); lp.y = sy + dy.toInt(); root?.let { wm.updateViewLayout(it, lp) } }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap?.invoke()
            }
            true
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun ready() { main.post { onWebReady() } }
    }

    private fun onWebReady() {
        if (webReady) return
        webReady = true
        js("window.NabistanBubble&&NabistanBubble.setCharacter(${JSONObject.quote(Prefs.character(this))})")
        lastStatus?.let { status(it) }
        for (t in waiting) say(t)
        waiting.clear()
    }

    private fun js(code: String) { web?.evaluateJavascript(code, null) }

    private fun say(text: String) {
        if (!webReady) { waiting.add(text); if (waiting.size > 3) waiting.removeAt(0); return }
        js("window.NabistanBubble&&NabistanBubble.say(${JSONObject.quote(text)})")
    }

    private fun status(msg: String) {
        lastStatus = msg
        if (webReady) js("window.NabistanBubble&&NabistanBubble.status(${JSONObject.quote(msg)})")
    }

    /* ---------------- listening ---------------- */
    private fun startAudio(source: String, code: Int, data: Intent?) {
        if (source == "test") {
            status("تاقیکردنەوە: بەبێ دەنگ")
            main.postDelayed({ say("سڵاو چۆنی، من نابیستانم") }, 2500)
            return
        }
        val key = Prefs.key(this)
        if (key.isBlank()) { status("کلیلی ElevenLabs دانەنراوە"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status("مۆڵەتی مایکرۆفۆن نەدراوە"); return
        }
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(16000)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec: AudioRecord = try {
            if (source == "apps" && data != null) {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("projection")
                p.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { main.post { if (projection === p) stopSelf() } }
                }, main)
                projection = p
                val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                @SuppressLint("MissingPermission")
                val ar = AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 4)
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build()
                ar
            } else {
                @SuppressLint("MissingPermission")
                val ar = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 4)
                    .build()
                ar
            }
        } catch (e: Exception) {
            status("دەنگ ناگیرێت")
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { status("دەنگ ناگیرێت"); rec.release(); return }
        val lang = Prefs.language(this)
        listener = AudioListener(rec) { pcm -> onSpeech(pcm, key, lang) }.also { it.start() }
        status(if (source == "apps") "گوێ لە ڤیدیۆکان دەگرێت..." else "گوێ لە مایکرۆفۆن دەگرێت...")
    }

    private fun onSpeech(pcm: ByteArray, key: String, lang: String) {
        if (pending.get() >= 2) return // already behind: skip this piece
        pending.incrementAndGet()
        stt.execute {
            try {
                val text = SttClient(key, lang).transcribe(pcm)
                if (text.isNotBlank()) main.post { say(text) }
            } catch (e: SttException) {
                val msg = when (e.code) {
                    401, 403 -> "کلیلی ElevenLabs هەڵەیە"
                    402, 429 -> "سنووری بەکارهێنانی ElevenLabs تەواو بوو"
                    else -> "هەڵەی خزمەتگوزاری (${e.code})"
                }
                main.post { status(msg) }
            } catch (e: Exception) {
                main.post { status("ئینتەرنێت نییە") }
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    private fun stopAudio() {
        listener?.stop(); listener = null
        val p = projection
        projection = null
        try { p?.stop() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        running = false
        stopAudio()
        stt.shutdownNow()
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        web?.destroy()
        root = null; web = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        super.onDestroy()
    }
}
