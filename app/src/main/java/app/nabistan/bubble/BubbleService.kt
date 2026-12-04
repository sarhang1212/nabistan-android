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
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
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
        /** the running bubble, so the settings screen can restyle it live */
        @Volatile var live: BubbleService? = null
    }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var root: FrameLayout? = null
    private var card: FrameLayout? = null
    private var icon: ImageView? = null
    private var web: WebView? = null
    private var projection: MediaProjection? = null
    private var listener: AudioListener? = null
    private var realtime: RealtimeStt? = null
    private var source = "test"
    private var apiKey = ""
    private var apiLang = "ckb"
    /** true = the avatar follows the people around the phone (microphone), focused on the nearest one */
    private var around = false
    private var aroundB: ImageView? = null
    /** last time the videos/apps were playing something audible (their sound also reaches the microphone) */
    @Volatile private var lastAppSound = 0L
    /** after "no", don't ask again about outside voices until this time */
    private var askMuteUntil = 0L
    private val main = Handler(Looper.getMainLooper())
    // several pieces of speech are recognised at the same time; the lines still come out in order
    private val stt = Executors.newFixedThreadPool(3)
    private val seqIn = java.util.concurrent.atomic.AtomicLong(0)
    private var seqOut = 0L
    private val done = java.util.TreeMap<Long, List<Pair<String, String?>>>()
    private val pending = AtomicInteger(0)
    private var webReady = false
    private val waiting = ArrayList<Pair<String, String?>>()
    private var lastStatus: String? = null
    /** bubble width in dp; the height is always 4/3 of it */
    private var bubW = 180f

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
        nm.createNotificationChannel(NotificationChannel(CHANNEL, Tr.t(this, "بڵقی نابیستان"), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(Tr.t(this, "نابیستان گوێ دەگرێت"))
            .setContentText(Tr.t(this, "قسەکان دەکرێنە ئاماژە"))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), Tr.t(this, "ڕاگرتن"), stop).build())
            .setOngoing(true)
            .build()
        // the microphone is also used to notice sounds around the phone
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val type = if (projectionType) {
            if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return try { startForeground(7, n, type); true } catch (e: Exception) { false }
    }

    /* ---------------- floating bubble ---------------- */
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun showBubble() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dp = resources.displayMetrics.density
        bubW = Prefs.bubbleW(this).coerceIn(MIN_W, maxW())
        val r = FrameLayout(this)
        // a see-through layer drawn over the bubble; its edge glows when an outside sound is heard
        val ring = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(Color.TRANSPARENT); setStroke((1 * dp).toInt(), EDGE) }
        cardBg = ring
        val c = FrameLayout(this).apply {
            foreground = ring
            // the page inside draws the (possibly see-through) background itself
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(Color.TRANSPARENT) }
            clipToOutline = true
            elevation = 10 * dp
        }
        val loader = AssetServer.loader(this)
        val w = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.textZoom = 100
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
        // a clear layer over the page: one finger drags the bubble anywhere, two fingers pinch it bigger or smaller
        c.addView(View(this).apply { setOnTouchListener(mover()) },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // one small handle at the bottom: press (or hold) it for the bubble's menu
        val handle = ImageView(this).apply {
            setImageDrawable(IconDrawable("menu"))
            background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(Color.argb(110, 0, 0, 0)); setStroke(maxOf(1, (0.8f * dp).toInt()), Color.argb(70, 255, 255, 255)) }
            contentDescription = "لیستی بڵق"
            setOnClickListener { toggleMenu() }
            setOnLongClickListener { toggleMenu(); true }
        }
        c.addView(handle, FrameLayout.LayoutParams((34 * dp).toInt(), (18 * dp).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (5 * dp).toInt() })
        handleV = handle
        aroundB = null; ctrls.clear(); glassV = null; gripV = null

        val ic = ImageView(this).apply {
            setImageResource(R.drawable.bubble_icon)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#4B3BD6")) }
            clipToOutline = true
            elevation = 10 * dp
            visibility = View.GONE
        }
        r.addView(c, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        r.addView(ic, FrameLayout.LayoutParams((60 * dp).toInt(), (60 * dp).toInt()))

        lp = WindowManager.LayoutParams(
            (bubW * dp).toInt(), (bubW * 4 / 3 * dp).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (resources.displayMetrics.widthPixels - bubW * dp - 12 * dp).toInt()
            y = (120 * dp).toInt()
        }

        ic.setOnTouchListener(dragger { expand(true) })

        root = r; card = c; icon = ic; web = w
        sizeCtrls()
        try { ic.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor(Prefs.bubbleColor(this@BubbleService))) } } catch (_: Exception) {}
        live = this
        wm.addView(r, lp)
    }

    private fun expand(open: Boolean) {
        val dp = resources.displayMetrics.density
        card?.visibility = if (open) View.VISIBLE else View.GONE
        icon?.visibility = if (open) View.GONE else View.VISIBLE
        lp.width = if (open) (bubW * dp).toInt() else (60 * dp).toInt()
        lp.height = if (open) (bubW * 4 / 3 * dp).toInt() else (60 * dp).toInt()
        root?.let { wm.updateViewLayout(it, lp) }
        if (!open) hideMenu()
        placeAlert()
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
                    if (moved) { val m = resources.displayMetrics; lp.x = (sx + dx.toInt()).coerceIn(0, maxOf(0, m.widthPixels - lp.width)); lp.y = (sy + dy.toInt()).coerceIn(0, maxOf(0, m.heightPixels - lp.height)); root?.let { wm.updateViewLayout(it, lp) }; placeAlert() }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap?.invoke()
            }
            true
        }
    }

    private val MIN_W = 96f   // the buttons and grip shrink with the bubble
    private fun maxW(): Float { val m = resources.displayMetrics; return (m.widthPixels / m.density - 16f).coerceAtLeast(MIN_W) }

    /** Sets the bubble size (dp width), keeping its top-left corner where it is. */
    private fun setBubbleW(wdp: Float) {
        val dp = resources.displayMetrics.density
        bubW = wdp.coerceIn(MIN_W, maxW())
        sizeCtrls(); sizeSource()
        if (card?.visibility == View.GONE) return
        lp.width = (bubW * dp).toInt(); lp.height = (bubW * 4 / 3 * dp).toInt()
        root?.let { wm.updateViewLayout(it, lp) }
        placeAlert()
    }

    /** Drag with one finger to move; pinch with two fingers to resize around the middle. */
    private fun mover(): View.OnTouchListener {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        var pinch = false; var d0 = 1f; var w0 = 180f; var cx = 0f; var cy = 0f
        val slop = 6 * resources.displayMetrics.density
        fun dist(e: MotionEvent): Float { val dx = e.getX(0) - e.getX(1); val dy = e.getY(0) - e.getY(1); return Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() }
        return View.OnTouchListener { _, e ->
            val dp = resources.displayMetrics.density
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false; pinch = false }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                    pinch = true; d0 = dist(e).coerceAtLeast(1f); w0 = bubW
                    cx = lp.x + lp.width / 2f; cy = lp.y + lp.height / 2f
                }
                MotionEvent.ACTION_MOVE -> if (pinch && e.pointerCount >= 2) {
                    setBubbleW(w0 * dist(e) / d0)
                    val m = resources.displayMetrics
                    lp.x = (cx - lp.width / 2f).toInt().coerceIn(0, maxOf(0, m.widthPixels - lp.width))
                    lp.y = (cy - lp.height / 2f).toInt().coerceIn(0, maxOf(0, m.heightPixels - lp.height))
                    root?.let { wm.updateViewLayout(it, lp) }
                    placeAlert()
                } else if (!pinch) {
                    val dx = e.rawX - tx; val dy = e.rawY - ty
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        val m = resources.displayMetrics
                        lp.x = (sx + dx.toInt()).coerceIn(0, maxOf(0, m.widthPixels - lp.width))
                        lp.y = (sy + dy.toInt()).coerceIn(0, maxOf(0, m.heightPixels - lp.height))
                        root?.let { wm.updateViewLayout(it, lp) }; placeAlert()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (pinch) Prefs.setBubbleW(this, bubW); pinch = false; main.postDelayed({ placeAlert() }, 60) }
            }
            true
        }
    }

    /** The corner grip: dragging it right/down makes the bubble bigger, left/up smaller. */
    private fun resizer(): View.OnTouchListener {
        var tx = 0f; var ty = 0f; var w0 = 180f
        return View.OnTouchListener { _, e ->
            val dp = resources.displayMetrics.density
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { tx = e.rawX; ty = e.rawY; w0 = bubW }
                MotionEvent.ACTION_MOVE -> {
                    val d = maxOf(e.rawX - tx, (e.rawY - ty) * 3 / 4)
                    setBubbleW(w0 + d / dp)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Prefs.setBubbleW(this, bubW)
            }
            true
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun ready() { main.post { onWebReady() } }

        @JavascriptInterface
        fun askAsync(id: String, prompt: String): Boolean = AskBridge.ask(this@BubbleService, prompt) { r ->
            js("window.__nabAsk&&window.__nabAsk(${JSONObject.quote(id)},${if (r == null) "null" else JSONObject.quote(r)})")
        }
    }

    private fun applySpeed() {
        if (webReady) js("window.NabistanBubble&&NabistanBubble.setSpeed&&NabistanBubble.setSpeed(${Prefs.signSpeed(this)})")
    }

    private fun applyGlass() {
        if (webReady) {
            js("window.NabistanBubble&&NabistanBubble.setGlass&&NabistanBubble.setGlass(${Prefs.glass(this)})")
            js("window.NabistanBubble&&NabistanBubble.setColor&&NabistanBubble.setColor(${JSONObject.quote(Prefs.bubbleColor(this))})")
            js("typeof I18N!=='undefined'&&I18N.set(${JSONObject.quote(Prefs.uiLang(this))})")
        }
        try { icon?.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor(Prefs.bubbleColor(this@BubbleService))) } } catch (_: Exception) {}
        aroundB?.background = glassDisc(around)
        voicesView?.background = voicesBg()
        paintSource()
    }
    /** called by the settings screen after the colour, see-through level or size changed */
    fun restyle() { main.post { applyGlass(); setBubbleW(Prefs.bubbleW(this)) } }

    /** the bubble colour, and a lighter / darker shade of it */
    private fun bubbleRgb(): Int = try { Color.parseColor(Prefs.bubbleColor(this)) } catch (_: Exception) { Color.parseColor("#4B3BD6") }
    private fun shade(c: Int, f: Float, a: Int = 255): Int {
        val m = { v: Int -> if (f >= 1f) (v + (255 - v) * (f - 1f)).toInt().coerceIn(0, 255) else (v * f).toInt().coerceIn(0, 255) }
        return Color.argb(a, m(Color.red(c)), m(Color.green(c)), m(Color.blue(c)))
    }
    /** the small "people talking" sign takes the bubble's colour */
    private fun voicesBg(): GradientDrawable {
        val dp = resources.displayMetrics.density
        val b = bubbleRgb()
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if (around) intArrayOf(shade(b, 1.5f, 240), shade(b, 1.15f, 240)) else intArrayOf(shade(b, 1.0f, 230), shade(b, 0.7f, 230))).apply {
            cornerRadius = 12 * dp
            setStroke(maxOf(1, (0.8f * dp).toInt()), Color.argb(if (around) 220 else 110, 255, 255, 255))
        }
    }
    /** a round glassy button: dark see-through fill, a thin light rim; "on" fills it with the bubble colour */
    private fun glassDisc(on: Boolean): GradientDrawable {
        val dp = resources.displayMetrics.density
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if (on) intArrayOf(shade(bubbleRgb(), 1.45f, 245), shade(bubbleRgb(), 1.1f, 245))
            else intArrayOf(Color.argb(120, 30, 34, 38), Color.argb(150, 8, 10, 12))).apply {
            shape = GradientDrawable.OVAL
            setStroke(maxOf(1, (0.8f * dp).toInt()), Color.argb(if (on) 200 else 90, 255, 255, 255))
        }
    }

    /* the small buttons and the grip get smaller with the bubble; the least needed one hides when it is tiny */
    private val ctrls = mutableListOf<View>()
    private var gripV: View? = null
    private var glassV: View? = null
    private var handleV: ImageView? = null
    private fun sizeCtrls() {
        val dp = resources.displayMetrics.density
        handleV?.let { h ->
            val k = (bubW / 180f).coerceIn(0.7f, 1.15f)
            val l = h.layoutParams as FrameLayout.LayoutParams
            l.width = (34 * k * dp).toInt(); l.height = (18 * k * dp).toInt(); l.bottomMargin = (5 * k * dp).toInt()
            h.layoutParams = l
            val pd = (3 * k * dp).toInt(); h.setPadding(pd, pd, pd, pd)
        }
        val s = (bubW / 6.5f).coerceIn(18f, 26f)
        for (v in ctrls) {
            val l = v.layoutParams as LinearLayout.LayoutParams
            l.width = (s * dp).toInt(); l.height = (s * dp).toInt(); l.marginEnd = ((if (s < 22f) 2 else 4) * dp).toInt()
            v.layoutParams = l
            if (v is TextView) v.textSize = 13f * s / 26f
            if (v is ImageView) { val pd = (s * (if (v === aroundB) 0.2f else 0.24f) * dp).toInt(); v.setPadding(pd, pd, pd, pd) }
        }
        glassV?.visibility = if (bubW < 135f) View.GONE else View.VISIBLE
        gripV?.let { g ->
            val l = g.layoutParams as FrameLayout.LayoutParams
            l.width = (s * dp).toInt(); l.height = (s * dp).toInt(); g.layoutParams = l
            val pd = (s * 0.24f * dp).toInt(); g.setPadding(pd, pd, pd, pd)
        }
    }

    private fun onWebReady() {
        if (webReady) return
        webReady = true
        applyGlass()
        applySpeed()
        js("window.NabistanBubble&&NabistanBubble.setCharacter(${JSONObject.quote(Prefs.character(this))})")
        lastStatus?.let { status(it) }
        for ((t, a) in waiting) say(t, a)
        waiting.clear()
    }

    private fun js(code: String) { web?.evaluateJavascript(code, null) }

    private fun say(text: String, avatar: String? = null) {
        if (!webReady) { waiting.add(Pair(text, avatar)); if (waiting.size > 30) waiting.removeAt(0); return }
        applySpeed() // a speed changed in the settings takes effect at once
        val who = if (avatar == null) "null" else JSONObject.quote(avatar)
        js("window.NabistanBubble&&NabistanBubble.say(${JSONObject.quote(text)},$who)")
    }

    /** Problems with the speech-to-text account are not written in the bubble: one quiet notification instead. */
    private var issueAt = 0L
    private fun issue(kind: String) {
        val now = System.currentTimeMillis()
        if (now - issueAt < 10 * 60_000) return
        issueAt = now
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("issues", Tr.t(this, "ئاگادارییەکانی نابیستان"), NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(this, 3, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val text = Tr.t(this, if (kind == "KEY") "کلیلی گۆڕینی دەنگ بۆ نووسین کار ناکات. لە ڕێکخستنەکان بیپشکنە."
                       else "کاتی گۆڕینی دەنگ بۆ نووسین بۆ ئەم مانگە تەواو بووە. ئاگادارکەرەوەی دەنگەکان هەر کار دەکەن.")
            nm.notify(9, Notification.Builder(this, "issues").setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(Tr.t(this, "نابیستان")).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Exception) {}
    }

    private fun status(msg: String) {
        lastStatus = msg
        val shown = Tr.t(this, msg)
        if (webReady) js("window.NabistanBubble&&NabistanBubble.status(${JSONObject.quote(shown)})")
    }

    /* ---------------- listening ---------------- */
    private fun startAudio(source: String, code: Int, data: Intent?) {
        this.source = source
        if (source == "test") {
            showSource("phone")
            main.postDelayed({
                val two = Prefs.voices(this)
                say("سڵاو چۆنی", if (two) "m" else null)
                say("باشم، سوپاس", if (two) "f" else null)
            }, 2500)
            if (Prefs.sounds(this)) {
                main.postDelayed({ soundAlert("ambulance") }, 4500)
                main.postDelayed({ soundAlert("gun") }, 10000)
                main.postDelayed({ showQuestionForTest() }, 15500)
                main.postDelayed({ soundAlert("bird") }, 26000)
                // the small "people talking" sign: 1, then 2, then 3 voices, then quiet
                main.postDelayed({ showVoices(1) }, 31000)
                main.postDelayed({ showVoices(2) }, 34000)
                main.postDelayed({ showVoices(3) }, 37000)
                main.postDelayed({ showVoices(0) }, 41000)
            }
            return
        }
        apiKey = Prefs.key(this)
        if (apiKey.isBlank()) { issue("KEY"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status("مۆڵەتی مایکرۆفۆن نەدراوە"); return
        }
        // with translation on, any language is recognised and the AI turns it into Kurdish
        apiLang = if (Prefs.translate(this)) "auto" else Prefs.language(this)
        if (source == "apps" && data != null) {
            try {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("projection")
                p.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { main.post { if (projection === p) stopSelf() } }
                }, main)
                projection = p
            } catch (e: Exception) { status("دەنگ ناگیرێت"); return }
        }
        startListening()
    }

    /** (Re)starts listening: to the videos/apps, or to the people around the phone when [around] is on. */
    private fun startListening() {
        watcher?.stop(); watcher = null
        listener?.stop(); listener = null
        stopRef()
        quietVideo(around)
        val fromApps = projection != null && !around
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(16000)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec: AudioRecord = try {
            if (fromApps) {
                val cfg = AudioPlaybackCaptureConfiguration.Builder(projection!!)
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
                // around mode: the "call" microphone setting, which most phones tune for the closest voice
                @SuppressLint("MissingPermission")
                val ar = AudioRecord.Builder()
                    .setAudioSource(if (around) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION)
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
        if (!fromApps) try {
            // remove the phone's own speaker sound from the microphone where the phone supports it
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
            if (around && NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
        } catch (_: Exception) {}
        // sounds around the phone: from the same microphone, or a second one when listening to apps
        var hook: ((ShortArray, Int) -> Unit)? = null
        if (Prefs.sounds(this) && !WatchLink.watchListening(this)) {     // the linked watch listens instead
            val people = Prefs.people(this) != "off"
            val w = SoundWatcher(this, { id -> main.post { soundAlert(id) } },
                if (people) { n -> main.post { showVoices(n) } } else null)
            if (w.start(fromApps)) {
                watcher = w
                if (!fromApps) hook = { s, n -> w.feed(s, n) }
            }
        }
        if (fromApps) {
            val feed = hook
            val ws = watcher
            hook = { s, n ->
                feed?.invoke(s, n)
                ws?.feedRef(s, n)
                var sum = 0.0
                for (i in 0 until n) { val v = s[i].toDouble(); sum += v * v }
                val lvl = Math.sqrt(sum / n)
                if (lvl > 350) lastAppSound = System.currentTimeMillis()
                if (lvl > 20) lastAppAny = System.currentTimeMillis()
            }
        }
        val focus = around
        // fast mode: stream the sound while it is spoken; each finished sentence comes back almost at once
        realtime?.stop(); realtime = null
        val fast = Prefs.fast(this) && !focus
        if (fast) {
            val rt = RealtimeStt(apiKey, if (Prefs.translate(this)) "auto" else Prefs.language(this),
                onText = { t -> fastText(t) },
                onPartial = { p -> if (p.isNotBlank()) main.post { js("window.NabistanBubble&&NabistanBubble.hearing&&NabistanBubble.hearing(true)") } },
                onError = { e -> main.post { val t = RealtimeStt.errorText(e); if (t == "KEY" || t == "QUOTA") issue(t) else status(t) } })
            rt.start(); realtime = rt
            val prev = hook
            hook = { s, n -> prev?.invoke(s, n); rt.feed(s, n) }
        }
        listener = AudioListener(rec, hook, focus) { pcm -> if (!fast) onSpeech(pcm, apiKey, apiLang, focus) }.also { it.start() }
        // listening around while a video plays: keep a copy of the video's sound so it can be told apart
        if (around && projection != null) startRef(fmt, minBuf)
        // a deaf user doesn't need the speaker: muting it keeps the microphone clean for outside sounds
        muteSpeaker(projection != null)
        watcher?.phoneSilent = phoneSilent()
        // where the sound comes from is a small icon outside the bubble, not words over the avatar
        if (lastStatus != null) status("")
        showSource(if (around) "ear" else if (fromApps) "phone" else "mic")
    }

    /* ---- the bubble menu: size, see-through, colour, hide, remove ---- */
    private var menuView: View? = null
    private val closeMenu = Runnable { hideMenu() }
    private fun hideMenu() {
        main.removeCallbacks(closeMenu)
        menuView?.let { v -> v.animate().alpha(0f).setDuration(140).withEndAction { try { wm.removeView(v) } catch (_: Exception) {} }.start() }
        menuView = null
    }
    private fun toggleMenu() {
        if (menuView != null) { hideMenu(); return }
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val b = bubbleRgb()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(px(6f), px(6f), px(6f), px(6f))
            background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(shade(b, 0.22f, 245)); setStroke(maxOf(1, px(0.8f)), Color.argb(80, 255, 255, 255)) }
            elevation = 12 * dp
        }
        fun row(icon: String, label: String, tint: Int = Color.WHITE, onTap: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(px(10f), px(7f), px(12f), px(7f))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), null,
                GradientDrawable().apply { cornerRadius = 10 * dp; setColor(Color.WHITE) })
            addView(ImageView(this@BubbleService).apply { setImageDrawable(IconDrawable(icon, tint)) }, LinearLayout.LayoutParams(px(18f), px(18f)))
            addView(TextView(this@BubbleService).apply { text = label; setTextColor(tint); textSize = 13f; setPadding(px(10f), 0, 0, 0) })
            setOnClickListener { onTap() }
        }
        // size: − and + on one row
        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(px(10f), px(4f), px(6f), px(4f))
            addView(ImageView(this@BubbleService).apply { setImageDrawable(IconDrawable("resize")) }, LinearLayout.LayoutParams(px(18f), px(18f)))
            addView(TextView(this@BubbleService).apply { text = "قەبارە"; setTextColor(Color.WHITE); textSize = 13f; setPadding(px(10f), 0, px(10f), 0) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            fun step(ic: String, d: Float) = ImageView(this@BubbleService).apply {
                setImageDrawable(IconDrawable(ic)); val pd = px(6f); setPadding(pd, pd, pd, pd)
                background = glassDisc(false)
                layoutParams = LinearLayout.LayoutParams(px(28f), px(28f)).apply { marginStart = px(6f) }
                setOnClickListener {
                    setBubbleW(bubW + d); Prefs.setBubbleW(this@BubbleService, bubW)
                    main.removeCallbacks(closeMenu); main.postDelayed(closeMenu, 6000)
                    placeMenu()
                }
            }
            addView(step("plus", 30f)); addView(step("minus", -30f))
        }
        box.addView(sizeRow)
        box.addView(row("glass", "ڕوونی") {
            val steps = intArrayOf(100, 75, 50, 30)
            val cur = Prefs.glass(this)
            val i = steps.indexOfFirst { it <= cur }.let { if (it < 0) 0 else it }
            Prefs.setGlass(this, steps[(i + 1) % steps.size]); applyGlass()
            main.removeCallbacks(closeMenu); main.postDelayed(closeMenu, 6000)
        })
        box.addView(row("palette", "ڕەنگ") {
            val cols = Prefs.BUBBLE_COLORS
            val i = cols.indexOfFirst { it.equals(Prefs.bubbleColor(this), true) }
            Prefs.setBubbleColor(this, cols[(i + 1) % cols.size]); applyGlass()
            (menuView?.background as? GradientDrawable)?.setColor(shade(bubbleRgb(), 0.22f, 245))
            main.removeCallbacks(closeMenu); main.postDelayed(closeMenu, 6000)
        })
        box.addView(View(this).apply { setBackgroundColor(Color.argb(40, 255, 255, 255)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, px(0.8f))).apply { setMargins(px(8f), px(3f), px(8f), px(3f)) })
        box.addView(row("minimize", "شاردنەوە") { hideMenu(); expand(false) })
        box.addView(row("close", "لابردن", Color.parseColor("#FF8A80")) { hideMenu(); stopSelf() })
        Tr.apply(this, box)
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val mlp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.LEFT }
        box.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) { hideMenu(); true } else false }
        box.tag = mlp
        menuView = box
        placeMenu()
        box.alpha = 0f
        try { wm.addView(box, mlp) } catch (_: Exception) { menuView = null; return }
        box.animate().alpha(1f).setDuration(150).start()
        main.postDelayed(closeMenu, 6000)
    }
    private fun placeMenu() {
        val v = menuView ?: return
        val mlp = v.tag as? WindowManager.LayoutParams ?: return
        val dp = resources.displayMetrics.density
        val m = resources.displayMetrics
        val w = v.measuredWidth; val h = v.measuredHeight
        val r = bubbleRect()
        mlp.x = (r[0] + r[2] / 2 - w / 2).coerceIn(4, maxOf(4, m.widthPixels - w - 4))
        // over the lower part of the bubble, just above the handle, staying on screen
        mlp.y = (r[1] + r[3] - h - (28 * dp).toInt()).coerceIn(4, maxOf(4, m.heightPixels - h - 4))
        if (v.isAttachedToWindow) try { wm.updateViewLayout(v, mlp) } catch (_: Exception) {}
    }

    /* ---- the pill above the bubble: what it listens to, inside (the phone) or outside (the room), and the switch ---- */
    private var srcView: LinearLayout? = null
    private var srcLp: WindowManager.LayoutParams? = null
    private var srcKind = ""
    private var srcAbove = true
    private fun showSource(kind: String) {
        srcKind = kind
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        var v = srcView
        if (v == null) {
            v = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                elevation = 6 * dp
            }
            val slp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.LEFT }
            srcView = v; srcLp = slp
            try { wm.addView(v, slp) } catch (_: Exception) { srcView = null; srcLp = null; return }
            v.alpha = 0f; v.animate().alpha(1f).setDuration(200).start()
        }
        paintSource()
    }
    private fun paintSource() {
        val v = srcView ?: return
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val k = (bubW / 180f).coerceIn(0.85f, 1.1f)
        val b = bubbleRgb()
        v.removeAllViews()
        v.setPadding(px(2.5f), px(2.5f), px(2.5f), px(2.5f))
        v.background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(shade(b, 0.25f, 235)); setStroke(maxOf(1, px(0.8f)), Color.argb(90, 255, 255, 255)) }
        val inside = projection != null || source == "test"
        // segments: inside (phone) / outside (room); with only the microphone: all sounds / the nearest person
        val segs = if (inside) listOf(Triple("phone", "ناوەوە", false), Triple("mic", "دەرەوە", true))
                   else listOf(Triple("mic", "دەرەوە", false), Triple("ear", "کەسی نزیک", true))
        for ((ic, label, isAround) in segs) {
            val on = isAround == around
            val seg = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(px(7f * k), px(3f * k), px(9f * k), px(3f * k))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    if (on) intArrayOf(shade(b, 1.45f, 255), shade(b, 1.05f, 255)) else intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT)).apply { cornerRadius = 99 * dp }
                alpha = if (on) 1f else 0.72f
                addView(ImageView(this@BubbleService).apply { setImageDrawable(IconDrawable(ic)) }, LinearLayout.LayoutParams(px(13f * k), px(13f * k)))
                addView(TextView(this@BubbleService).apply {
                    text = label; setTextColor(Color.WHITE); textSize = 10.5f * k
                    setTypeface(typeface, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    setPadding(px(4f * k), 0, 0, 0); includeFontPadding = false
                })
                contentDescription = "گوێ لە " + label
                setOnClickListener { if (!on) { autoOn = false; setAround(isAround) } }
            }
            v.addView(seg)
        }
        Tr.apply(this, v)
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        placeSource()
    }
    private fun sourceBg(): GradientDrawable = GradientDrawable()   // kept for restyle(); the pill paints itself
    private fun sizeSource() { if (srcView != null) paintSource() }
    private fun placeSource() {
        val v = srcView ?: return
        val slp = srcLp ?: return
        val dp = resources.displayMetrics.density
        v.visibility = if (card?.visibility == View.GONE) View.GONE else View.VISIBLE
        if (v.measuredWidth == 0) v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = v.measuredWidth; val h = v.measuredHeight
        val gap = (5 * dp).toInt()
        val r = bubbleRect()
        val m = resources.displayMetrics
        slp.x = (r[0] + r[2] / 2 - w / 2).coerceIn(4, maxOf(4, m.widthPixels - w - 4))
        val above = r[1] - h - gap
        srcAbove = above >= (4 * dp).toInt()
        slp.y = if (srcAbove) above else r[1] + r[3] + gap
        if (v.isAttachedToWindow) try { wm.updateViewLayout(v, slp) } catch (_: Exception) {}
    }
    private fun hideSource() {
        srcView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        srcView = null; srcLp = null
        hideMenu()
    }

    private fun showQuestionForTest() {
        if (around) return
        val info = soundInfo["speech"] ?: return
        showAlertBadge("speech", info[1], Color.parseColor(info[2]), Color.parseColor(info[3]))
    }

    /** Switches the avatar between the phone's videos/apps and the people around, focused on the nearest person. */
    private fun setAround(on: Boolean) {
        around = on
        aroundB?.background = glassDisc(on)
        voicesView?.background = voicesBg()
        paintSource()
        alertView?.let { main.removeCallbacks(hideAlert); hideAlert.run() }
        if (voicesN > 0) { val n = voicesN; voicesN = -1; showVoices(n) }
        if (source == "test") { quietVideo(on); showSource(if (on) "ear" else "phone"); return }
        if (apiKey.isNotBlank()) startListening()
    }

    private val voices = VoiceTracker()

    /** the last few lines shown, given to the AI as context */
    private val recent = ArrayDeque<String>()
    private var aiWarned = false

    /** Lets the AI correct a recognised line; returns null when it was only noise. */
    private fun polish(text: String, lang: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val key = Prefs.aiKey(this)
        if (!Prefs.aiFix(this) || key.isBlank()) return t
        val before = synchronized(recent) { recent.toList() }
        val fixed = try {
            AiFixer(key, lang, Prefs.translate(this)).fix(t, before)
        } catch (e: AiFixer.AiException) {
            if (!aiWarned && (e.code == 401 || e.code == 403)) { aiWarned = true; main.post { status("کلیلی زیرەکی دەستکرد هەڵەیە") } }
            t
        } catch (e: Exception) { t }
        if (fixed.isBlank()) return null
        synchronized(recent) { recent.addLast(fixed); while (recent.size > 5) recent.removeFirst() }
        return fixed
    }

    /** Hands the lines of piece [seq] to the avatar, keeping the order in which they were said. */
    private fun deliver(seq: Long, lines: List<Pair<String, String?>>) {
        val ready = ArrayList<Pair<String, String?>>()
        synchronized(done) {
            done[seq] = lines
            while (done.containsKey(seqOut)) { ready.addAll(done.remove(seqOut)!!); seqOut++ }
        }
        main.post {
            for ((t, a) in ready) say(t, a)
            if (pending.get() == 0) js("window.NabistanBubble&&NabistanBubble.hearing&&NabistanBubble.hearing(false)")
        }
    }

    private fun onSpeech(pcm: ByteArray, key: String, lang: String, focus: Boolean = false) {
        if (focus) lastNear = System.currentTimeMillis()
        // nothing is skipped any more: every piece is recognised, in parallel
        val seq = seqIn.getAndIncrement()
        pending.incrementAndGet()
        main.post { js("window.NabistanBubble&&NabistanBubble.hearing&&NabistanBubble.hearing(true)") }
        val split = Prefs.voices(this)
        stt.execute {
            val out = ArrayList<Pair<String, String?>>()
            try {
                if (focus) {
                    // many people may be talking: keep only the closest (loudest) person's words
                    val (text, words) = SttClient(key, lang).transcribe(pcm, true)
                    polish(mainSpeaker(words, pcm) ?: text, lang)?.let { out.add(it to null) }
                } else if (!split) {
                    val (text, _) = SttClient(key, lang).transcribe(pcm, false)
                    polish(text, lang)?.let { out.add(it to null) }
                } else {
                    // samples of the voices heard before go with the new speech, so each person keeps their avatar
                    val plan = synchronized(voices) { voices.plan(pcm) }
                    val (_, words) = SttClient(key, lang).transcribe(plan.audio, true)
                    val lines = synchronized(voices) { voices.resolve(plan, words, pcm) }
                    for (l in lines) polish(l.text, lang)?.let { out.add(it to l.avatar) }
                }
            } catch (e: SttException) {
                main.post {
                    when (e.code) {
                        401, 403 -> issue("KEY")
                        402, 429 -> issue("QUOTA")
                        else -> status("هەڵەی خزمەتگوزاری (${e.code})")
                    }
                }
            } catch (e: Exception) {
                main.post { status("ئینتەرنێت نییە") }
            } finally {
                pending.decrementAndGet()
                deliver(seq, out)
            }
        }
    }

    /** The words of the person who is loudest (closest to the phone), or null when there are no speaker labels. */
    private fun mainSpeaker(words: List<Word>, pcm: ByteArray): String? {
        val ws = words.filter { it.isWord && it.text.isNotBlank() }
        if (ws.isEmpty() || ws.map { it.speaker }.distinct().size < 2) return null
        val n = pcm.size / 2
        fun level(w: Word): Double {
            val a = (w.start * 16000).toInt().coerceIn(0, n); val e = (w.end * 16000).toInt().coerceIn(a, n)
            if (e - a < 80) return 0.0
            var s = 0.0
            for (i in a until e) { val v = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toShort().toDouble(); s += v * v }
            return Math.sqrt(s / (e - a))
        }
        val best = ws.groupBy { it.speaker }.maxByOrNull { (_, g) -> g.sumOf { level(it) * (it.end - it.start) } / g.sumOf { it.end - it.start }.coerceAtLeast(0.01) }?.key
        return ws.filter { it.speaker == best }.joinToString(" ") { it.text.trim() }
    }

    private var watcher: SoundWatcher? = null
    private var asking = false
    private var askedOnce = false

    private fun groupOf(id: String) = when (id) {
        "gun", "machinegun", "explosion", "fireworks" -> "weapons"
        "ambulance", "police", "fire", "siren", "alarm", "shatter", "scream", "baby" -> "emergency"
        "dog", "cat", "rooster", "farm", "bird", "insect", "frog" -> "animals"
        "thunder", "rain", "wind", "sea", "water", "flame" -> "nature"
        "music" -> "music"
        "knock", "doorclose", "cupboard", "keys", "microwave", "kettle", "blender", "vacuum", "hairdryer",
        "tap", "toilet", "kitchen", "sewing", "shaver", "fan", "steps", "clock" -> "house"
        else -> "home"
    }

    /* ---- small "people are talking" sign beside the bubble (1–4 little heads) ---- */
    private var voicesView: LinearLayout? = null
    private var voicesLp: WindowManager.LayoutParams? = null
    private var voicesN = 0

    /** The mic can't hear the phone itself: its speaker is muted by us, or headphones are on. */
    private fun phoneSilent() = mutedByUs || headphonesOn()

    /* ---- automatic: follow a person who talks near the phone, then go back to the screen ---- */
    @Volatile private var lastNear = 0L
    private var autoOn = false
    private fun autoFollow() {
        if (Prefs.people(this) != "auto" || around || source == "test") return
        autoOn = true
        setAround(true)
        main.removeCallbacks(autoBack)
        main.postDelayed(autoBack, 5000)
    }
    private val autoBack = object : Runnable {
        override fun run() {
            if (!autoOn || !around) return
            // nobody near has talked for a while: back to the videos
            if (System.currentTimeMillis() - lastNear > 15000) { autoOn = false; setAround(false) }
            else main.postDelayed(this, 3000)
        }
    }

    private fun showVoices(n0: Int) {
        var n = n0
        // while the video itself is talking, its voice reaches the microphone too: don't count it
        if (n > 0 && projection != null && !around && !phoneSilent() && watcher?.outsideNow != true && System.currentTimeMillis() - lastAppSound < 1500) n = 0
        if (n > 0) { lastNear = System.currentTimeMillis(); if (!around) autoFollow() }
        if (n == voicesN) return
        voicesN = n
        val dp = resources.displayMetrics.density
        if (n == 0) {
            val v = voicesView ?: return
            voicesView = null; voicesLp = null
            v.animate().alpha(0f).setDuration(250).withEndAction { try { wm.removeView(v) } catch (_: Exception) {} }.start()
            return
        }
        var v = voicesView
        if (v == null) {
            v = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((7 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
                elevation = 6 * dp
                setOnClickListener { setAround(!around) }
                contentDescription = "قسەکەر"
            }
            val vlp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.LEFT }
            voicesView = v; voicesLp = vlp
            v.alpha = 0f
            try { wm.addView(v, vlp) } catch (_: Exception) { voicesView = null; voicesLp = null; return }
            v.animate().alpha(1f).setDuration(200).start()
        }
        v.background = voicesBg()
        v.removeAllViews()
        fun img(name: String, size: Float, a: Float) = ImageView(this).apply {
            setImageResource(resources.getIdentifier(name, "drawable", packageName))
            alpha = a
            layoutParams = LinearLayout.LayoutParams((size * dp).toInt(), (size * dp).toInt()).apply { marginStart = (1 * dp).toInt(); marginEnd = (1 * dp).toInt() }
        }
        v.addView(img("ic_snd_speech", 14f, 1f))
        v.addView(View(this), LinearLayout.LayoutParams((3 * dp).toInt(), 1))
        for (k in 0 until n) v.addView(img("ic_snd_person", 11f, 0.95f))
        Tr.apply(this, v)
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        placeVoices()
    }

    /** Keeps the small sign at the bubble's side (left, or right when there is no room), near the top. */
    /** Where the bubble really is, in window coordinates (the system may have pushed it back inside the screen). */
    private fun bubbleRect(): IntArray {
        val m = resources.displayMetrics
        val r = root
        val w = if (r != null && r.width > 0) r.width else lp.width
        val h = if (r != null && r.height > 0) r.height else lp.height
        // the system keeps overlay windows inside the screen, so the bubble is where its clamped position says
        val x = lp.x.coerceIn(0, maxOf(0, m.widthPixels - w))
        val y = lp.y.coerceIn(0, maxOf(0, m.heightPixels - h))
        return intArrayOf(x, y, w, h)
    }

    private fun placeVoices() {
        val v = voicesView ?: return
        val vlp = voicesLp ?: return
        val dp = resources.displayMetrics.density
        val w = v.measuredWidth
        val gap = (5 * dp).toInt()
        val (bx, by, bw, _) = bubbleRect().let { listOf(it[0], it[1], it[2], it[3]) }
        val left = bx - w - gap
        vlp.x = if (left >= 2) left else minOf(bx + bw + gap, resources.displayMetrics.widthPixels - w - 2)
        vlp.y = by + (10 * dp).toInt()
        if (v.isAttachedToWindow) try { wm.updateViewLayout(v, vlp) } catch (_: Exception) {}
    }
    private val EDGE = Color.parseColor("#66FFFFFF")
    private var cardBg: GradientDrawable? = null
    private var alertView: LinearLayout? = null
    private var alertLp: WindowManager.LayoutParams? = null
    private val hideAlert = Runnable {
        val v = alertView ?: return@Runnable
        v.animate().alpha(0f).translationY(-6 * resources.displayMetrics.density).setDuration(220).withEndAction {
            try { wm.removeView(v) } catch (_: Exception) {}
            if (alertView === v) { alertView = null; alertLp = null }
        }.start()
    }

    /** emoji, name, main colour, dark colour */
    // id → [unused, name, colour 1, colour 2]; the icon is res/drawable ic_snd_<id>
    private val soundInfo = mapOf(
        "gun" to arrayOf("", "تەقەی دەمانچە", "#E0243A", "#6E0A1A"), "machinegun" to arrayOf("", "تەقەی چەکی ئۆتۆماتیک", "#E0243A", "#6E0A1A"),
        "explosion" to arrayOf("", "تەقینەوە", "#FF2E63", "#8F0B35"), "fireworks" to arrayOf("", "یاری ئاگرین / فیشەکی ئاهەنگ", "#B44DFF", "#5B1BB0"),
        "ambulance" to arrayOf("", "ئامبولانس", "#FF3B4E", "#B5162F"), "police" to arrayOf("", "پۆلیس", "#3B6CFF", "#1D2FA8"),
        "fire" to arrayOf("", "ئاگرکوژێنەوە", "#FF5A2A", "#B8260E"), "siren" to arrayOf("", "سایرێن", "#FF3B4E", "#B5162F"),
        "alarm" to arrayOf("", "ئاگادارکەرەوە", "#FF4D4D", "#B01E1E"), "shatter" to arrayOf("", "شکانی شووشە", "#FF6B3D", "#B23A12"),
        "scream" to arrayOf("", "هاوار", "#FF5470", "#A8193A"), "baby" to arrayOf("", "گریانی منداڵ", "#FF7AA8", "#C93B72"),
        "door" to arrayOf("", "زەنگی دەرگا", "#2FB7FF", "#126FC4"), "phone" to arrayOf("", "زەنگی تەلەفۆن", "#2FB7FF", "#126FC4"),
        "horn" to arrayOf("", "هۆڕنی ئۆتۆمبێل", "#FFB21F", "#E06A00"), "motorcycle" to arrayOf("", "ماتۆڕ", "#FFB21F", "#E06A00"),
        "plane" to arrayOf("", "فڕۆکە / هەلیکۆپتەر", "#5A8DEE", "#2C4FA8"), "train" to arrayOf("", "شەمەندەفەر", "#5A8DEE", "#2C4FA8"),
        "dog" to arrayOf("", "سەگ", "#1FBF93", "#0B7A62"), "cat" to arrayOf("", "پشیلە", "#20B8B0", "#0B6F80"),
        "rooster" to arrayOf("", "کەڵەشێر و مریشک", "#E8A13A", "#A35D12"), "farm" to arrayOf("", "ئاژەڵی ماڵی", "#B0834F", "#6E4A22"),
        "bird" to arrayOf("", "باڵندە", "#3CC1E0", "#137A9E"), "insect" to arrayOf("", "مێش و مێروو", "#9DBA2E", "#5A7414"),
        "frog" to arrayOf("", "بۆق", "#4CC46A", "#1E7A38"),
        "thunder" to arrayOf("", "هەورەتریشقە", "#6B6FD6", "#2E2F82"), "rain" to arrayOf("", "باران", "#4A9BE0", "#1D5A9E"),
        "wind" to arrayOf("", "با", "#6FB6C9", "#2F6F84"), "sea" to arrayOf("", "شەپۆلی دەریا", "#2E9FD8", "#0F5C8C"),
        "water" to arrayOf("", "ئاو", "#35B5E5", "#0E6F9A"), "flame" to arrayOf("", "ئاگر", "#FF7A1F", "#B53A08"),
        "music" to arrayOf("", "مۆسیقا", "#9B6BFF", "#5A2FD0"),
        "typing" to arrayOf("", "تایپکردن", "#5B7CFA", "#2D3FA8"),
        "knock" to arrayOf("", "لە دەرگا دەدرێت", "#2FB7FF", "#126FC4"), "doorclose" to arrayOf("", "دەرگا کرایەوە یان داخرا", "#3AA6D9", "#1B5F8C"),
        "cupboard" to arrayOf("", "دۆلاب یان چەکمەجە", "#C48A4A", "#7A4E1E"), "keys" to arrayOf("", "کلیل", "#E8B23A", "#9A6A0C"),
        "microwave" to arrayOf("", "مایکرۆوەیڤ", "#F08A3C", "#A44A12"), "kettle" to arrayOf("", "کەتڵی / ئاوی کوڵاو", "#F06A3C", "#A43412"),
        "blender" to arrayOf("", "تێکەڵکەر (بلێندەر)", "#E06A9A", "#8E2A56"), "vacuum" to arrayOf("", "گسکی کارەبایی", "#8A7CF0", "#4A3CA8"),
        "hairdryer" to arrayOf("", "سێشوار", "#E07AD0", "#8E2A80"), "tap" to arrayOf("", "شیری ئاو کراوەتەوە", "#35B5E5", "#0E6F9A"),
        "toilet" to arrayOf("", "ئاوی تەوالێت", "#4AA8C9", "#1D5F7A"), "kitchen" to arrayOf("", "ئاشپەزخانە (قاپ و مەنجەڵ)", "#E8903A", "#9A520C"),
        "sewing" to arrayOf("", "مەکینەی دروومان", "#C07AE0", "#6E2A8E"), "shaver" to arrayOf("", "مەکینەی ڕیش تاشین", "#7A9AB0", "#3A5A70"),
        "fan" to arrayOf("", "پانکە / سپلیت", "#5AC0C9", "#1E6E7A"), "steps" to arrayOf("", "پێی کەسێک", "#9A8A7A", "#5A4A3A"),
        "clock" to arrayOf("", "کاتژمێر", "#8A9AA8", "#4A5A68"),
        "crowd" to arrayOf("", "خەڵک قسە دەکەن", "#14A3A0", "#0B5E6B"),
        "speech" to arrayOf("", "کەسێک قسە دەکات", "#14A3A0", "#0B5E6B")
    )

    /** A sign above (or below) the bubble, outside it, saying which outside sound was heard. */
    private fun showAlertBadge(emoji: String, name: String, c1: Int, c2: Int) {   // emoji = sound id, picks ic_snd_<id>
        alertView?.let { old -> main.removeCallbacks(hideAlert); try { wm.removeView(old) } catch (_: Exception) {} }
        val dp = resources.displayMetrics.density
        val size = Prefs.alertSize(this)
        if (size != "normal") { showAlertPill(emoji, name, c1, c2, size == "tiny"); return }
        val small = false
        val k = 1f
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((14 * k * dp).toInt(), (7 * k * dp).toInt(), (14 * k * dp).toInt(), (9 * k * dp).toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply {
                cornerRadius = 18 * k * dp
                setStroke((1 * dp).toInt(), Color.parseColor("#55FFFFFF"))
            }
            elevation = 12 * dp
        }
        fun iconRes(name: String): Int = resources.getIdentifier(name, "drawable", packageName)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        head.addView(ImageView(this).apply {
            setImageResource(iconRes("ic_snd_outside"))
            layoutParams = LinearLayout.LayoutParams((13 * k * dp).toInt(), (13 * k * dp).toInt()).apply { marginEnd = (4 * k * dp).toInt() }
            alpha = 0.92f
        })
        head.addView(TextView(this).apply {
            text = if (emoji == "crowd" || emoji == "speech") "دەنگی دەرەوە ⟵ ئاماژە؟" else "دەنگی دەرەوە"
            setTextColor(Color.parseColor("#EBFFFFFF"))
            textSize = 10.5f
            letterSpacing = 0.02f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        if (!small || emoji == "crowd" || emoji == "speech") v.addView(head)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(0, (5 * k * dp).toInt(), 0, 0) }
        val disc = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#33FFFFFF")); setStroke((1 * dp).toInt(), Color.parseColor("#55FFFFFF")) }
            layoutParams = LinearLayout.LayoutParams((38 * k * dp).toInt(), (38 * k * dp).toInt())
        }
        disc.addView(ImageView(this).apply { setImageResource(iconRes("ic_snd_$emoji")) }, FrameLayout.LayoutParams((24 * k * dp).toInt(), (24 * k * dp).toInt(), Gravity.CENTER))
        row.addView(disc)
        row.addView(TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            textSize = 17f * (if (small) 0.82f else 1f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((9 * k * dp).toInt(), 0, (4 * k * dp).toInt(), 0)
        })
        v.addView(row)
        val action = (emoji == "crowd" || emoji == "speech") && !around
        asking = action
        if (action) {
            // ✓ = show the outside voices as signs, ✗ = stay with the screen
            val choice = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, (8 * k * dp).toInt(), 0, 0) }
            fun choiceBtn(ic: String, fill: String, onTap: () -> Unit) = FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor(fill)); setStroke((1 * dp).toInt(), Color.parseColor("#88FFFFFF")) }
                addView(ImageView(this@BubbleService).apply { setImageResource(iconRes(ic)) }, FrameLayout.LayoutParams((20 * k * dp).toInt(), (20 * k * dp).toInt(), Gravity.CENTER))
                layoutParams = LinearLayout.LayoutParams((40 * k * dp).toInt(), (40 * k * dp).toInt()).apply { marginStart = (8 * k * dp).toInt(); marginEnd = (8 * k * dp).toInt() }
                setOnClickListener { onTap() }
            }
            choice.addView(choiceBtn("ic_snd_no", "#40FFFFFF") {
                askMuteUntil = System.currentTimeMillis() + 120_000
                main.removeCallbacks(hideAlert); hideAlert.run()
            })
            choice.addView(choiceBtn("ic_snd_yes", "#1FBF93") { setAround(true) })
            v.addView(choice)
        }
        Tr.apply(this, v)
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val alp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or (if (action) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.LEFT }
        alertView = v; alertLp = alp
        placeAlert()
        v.alpha = 0f; v.scaleX = 0.85f; v.scaleY = 0.85f
        try { wm.addView(v, alp) } catch (_: Exception) { alertView = null; alertLp = null; return }
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start()
        if (action) askMuteUntil = System.currentTimeMillis() + 10_000 // no answer = ask again later, not at once
        main.postDelayed(hideAlert, if (action) 10_000L else 4200L)
    }

    /**
     * The compact sign: one slim glass pill — a coloured icon disc and the sound's name.
     * For people talking it also carries two tiny ✓ / ✗ buttons.
     */
    private fun showAlertPill(id: String, name: String, c1: Int, c2: Int, tiny: Boolean) {
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        fun iconRes(n: String): Int = resources.getIdentifier(n, "drawable", packageName)
        val h = if (tiny) 26f else 32f
        val disc = if (tiny) 20f else 25f
        val glyph = if (tiny) 12f else 15f
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            minimumHeight = px(h)
            setPadding(px(3f), px(3f), px(if (tiny) 9f else 11f), px(3f))
            background = GradientDrawable().apply {
                cornerRadius = h * dp
                setColor(shade(bubbleRgb(), 0.28f, 235))
                // a thin ring in the sound's colour
                setStroke(px(1f), Color.argb(150, Color.red(c1), Color.green(c1), Color.blue(c1)))
            }
            elevation = 8 * dp
        }
        val d = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(px(disc), px(disc))
        }
        d.addView(ImageView(this).apply { setImageResource(iconRes("ic_snd_$id")) }, FrameLayout.LayoutParams(px(glyph), px(glyph), Gravity.CENTER))
        v.addView(d)
        v.addView(TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            textSize = if (tiny) 11.5f else 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            setPadding(px(6f), 0, 0, 0)
        })
        val action = (id == "crowd" || id == "speech") && !around
        asking = action
        if (action) {
            fun mini(ic: String, fill: String, onTap: () -> Unit) = FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor(fill)) }
                addView(ImageView(this@BubbleService).apply { setImageResource(iconRes(ic)) }, FrameLayout.LayoutParams(px(if (tiny) 11f else 13f), px(if (tiny) 11f else 13f), Gravity.CENTER))
                layoutParams = LinearLayout.LayoutParams(px(disc), px(disc)).apply { marginStart = px(6f) }
                setOnClickListener { onTap() }
            }
            v.addView(View(this), LinearLayout.LayoutParams(px(2f), 1))
            v.addView(mini("ic_snd_no", "#40FFFFFF") {
                askMuteUntil = System.currentTimeMillis() + 120_000
                main.removeCallbacks(hideAlert); hideAlert.run()
            })
            v.addView(mini("ic_snd_yes", "#1FBF93") { setAround(true) })
        }
        Tr.apply(this, v)
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val alp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or (if (action) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.LEFT }
        alertView = v; alertLp = alp
        placeAlert()
        v.alpha = 0f; v.translationY = 6 * dp
        try { wm.addView(v, alp) } catch (_: Exception) { alertView = null; alertLp = null; return }
        v.animate().alpha(1f).translationY(0f).setDuration(220).start()
        if (action) askMuteUntil = System.currentTimeMillis() + 10_000
        main.postDelayed(hideAlert, if (action) 10_000L else 4000L)
    }

    /** Keeps the sign just above the bubble, or just below it when there is no room above. */
    private fun placeAlert() {
        placeVoices()
        placeSource()
        placeMenu()
        val v = alertView ?: return
        val alp = alertLp ?: return
        val dp = resources.displayMetrics.density
        val sw = resources.displayMetrics.widthPixels
        val w = v.measuredWidth
        val h = v.measuredHeight
        val gap = (4 * dp).toInt() // close to the bubble, never on it
        var (bx, by, bw, bh) = bubbleRect().let { listOf(it[0], it[1], it[2], it[3]) }
        // the source pill sits above (or below) the bubble: alerts go beyond it
        srcView?.let { sv -> if (sv.visibility == View.VISIBLE) { val ph = sv.measuredHeight + (5 * dp).toInt(); if (srcAbove) { by -= ph; bh += ph } else bh += ph } }
        val sh = resources.displayMetrics.heightPixels
        val above = by - h - gap
        val below = by + bh + gap
        if (above >= (6 * dp).toInt()) { alp.x = (bx + bw / 2 - w / 2).coerceIn(4, maxOf(4, sw - w - 4)); alp.y = above }
        else if (below + h <= sh - (6 * dp).toInt()) { alp.x = (bx + bw / 2 - w / 2).coerceIn(4, maxOf(4, sw - w - 4)); alp.y = below }
        else {
            // no room above or below: beside it
            val leftX = bx - w - gap
            alp.x = if (leftX >= 4) leftX else minOf(bx + bw + gap, sw - w - 4)
            alp.y = by + (bh - h) / 2
        }
        if (v.isAttachedToWindow) try { wm.updateViewLayout(v, alp) } catch (_: Exception) {}
    }

    /** Makes a drawable's edge pulse in the given colour for a few seconds. */
    private fun glow(d: GradientDrawable, color: Int) {
        val dp = resources.displayMetrics.density
        var k = 0
        val blink = object : Runnable {
            override fun run() {
                d.setStroke((if (k % 2 == 0) 4 * dp else 1.5f * dp).toInt(), color)
                k++
                if (k < 12) main.postDelayed(this, 350) else d.setStroke(if (d === cardBg) (1 * dp).toInt() else 0, if (d === cardBg) EDGE else color)
            }
        }
        main.post(blink)
    }

    /** Shows which outside sound was heard: a sign outside the bubble, a glowing edge, and a short buzz for urgent ones. */
    /* ---- bands and smartwatches: they mirror the phone's notifications, so an important sound becomes one ---- */
    private val watchLast = HashMap<String, Long>()
    private val homeForWatch = setOf("door", "knock", "phone", "kettle", "microwave", "horn", "doorclose")
    /** the watch's microphone took over (or gave back) listening for sounds */
    fun watchListening(on: Boolean) {
        main.post {
            if (listener != null || watcher != null) startListening()
            status(if (on) "⌚ " + Tr.t(this, "کاتژمێرەکە گوێ دەگرێت، مایکی مۆبایل بۆ دەنگەکان داخرا") else "📱 " + Tr.t(this, "مۆبایل دیسان گوێ لە دەنگەکان دەگرێت"))
        }
    }

    /** the linked watch heard something: show it on the bubble with a small watch mark */
    fun watchSound(id: String, emoji: String, name: String) {
        main.post {
            val info = soundInfo[id]
            val c1 = Color.parseColor(info?.get(2) ?: "#7C6CFF"); val c2 = Color.parseColor(info?.get(3) ?: "#4B3BD6")
            showAlertBadge(id, "⌚ " + (info?.get(1) ?: name), c1, c2)
        }
    }

    private fun toWatch(id: String, label: String, urgent: Boolean) {
        if (WatchLink.linked(this)) return              // the watch hears and buzzes by itself
        val mode = Prefs.watch(this)
        if (mode == "off" || !(urgent || (mode == "all" && id in homeForWatch))) return
        val now = System.currentTimeMillis()
        if (now - (watchLast[id] ?: 0L) < 30_000) return        // the same sound at most every 30 seconds
        watchLast[id] = now
        try {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = if (urgent) "watch_urgent" else "watch_home"
            if (nm.getNotificationChannel(ch) == null) {
                val c = NotificationChannel(ch, Tr.t(this, if (urgent) "دەنگی مەترسیدار (باند و کاتژمێر)" else "دەنگەکانی ماڵ (باند و کاتژمێر)"),
                    if (urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
                c.enableVibration(true)
                c.vibrationPattern = if (urgent) longArrayOf(0, 400, 150, 400, 150, 700) else longArrayOf(0, 180, 120, 180)
                c.setSound(null, null)
                c.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(c)
            }
            val title = (if (urgent) "⚠️ " else "🔔 ") + Tr.t(this, label)
            val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(this, ch).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title).setContentText(Tr.t(this, "دەنگێک لە دەوروبەرت"))
                .setCategory(if (urgent) Notification.CATEGORY_ALARM else Notification.CATEGORY_EVENT)
                .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(90_000)
                .setOnlyAlertOnce(false).setShowWhen(true).build()
            nm.notify(100 + (id.hashCode() and 0x3ff), n)
        } catch (_: Exception) {}
    }

    private fun soundAlert(id: String) {
        if (id == "speech" || id == "crowd") {
            // ask only once whether the avatar should follow the voices around; after that the small sign is enough
            val now = System.currentTimeMillis()
            if (id == "speech" && projection != null && !phoneSilent() && watcher?.outsideNow != true && now - lastAppSound < 1500) return // probably the video itself
            lastNear = now
            if (!around) autoFollow()
            if (askedOnce || around || Prefs.people(this) != "ask" || now < askMuteUntil) return
            if (alertView != null && asking) return
            askedOnce = true
        } else if (!Prefs.groupOn(this, groupOf(id))) return
        val info = soundInfo[id] ?: return
        val c1 = Color.parseColor(info[2])
        val c2 = Color.parseColor(info[3])
        showAlertBadge(id, info[1], c1, c2)
        val urgent = id in setOf("gun", "machinegun", "explosion", "ambulance", "police", "fire", "siren", "alarm", "shatter", "scream", "baby")
        if (urgent) {
            try {
                val v = getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 120, 250, 120, 400), -1))
            } catch (_: Exception) {}
        }
        toWatch(id, info[1], urgent)
        val ic = icon
        if (ic != null && ic.visibility == View.VISIBLE) {
            val bg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#4B3BD6")) }
            ic.background = bg
            glow(bg, c1)
        } else cardBg?.let { glow(it, c1) }
    }

    /* ---- the phone's own video while listening around ---- */
    private var focusReq: AudioFocusRequest? = null
    private var refRec: AudioRecord? = null
    @Volatile private var refRun = false

    /** Makes the playing video quieter (or pauses it) so the person near the phone is heard clearly. */
    private fun quietVideo(on: Boolean) {
        val am = getSystemService(AudioManager::class.java) ?: return
        focusReq?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        focusReq = null
        val mode = Prefs.videoAround(this)
        if (!on || mode == "none") return
        val req = AudioFocusRequest.Builder(
            if (mode == "pause") AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { }
            .build()
        try { if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focusReq = req } catch (_: Exception) {}
    }

    /** Captures the apps' sound beside the microphone, only as a reference (never sent anywhere). */
    @SuppressLint("MissingPermission")
    private fun startRef(fmt: AudioFormat, minBuf: Int) {
        val p = projection ?: return
        val r = try {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(minBuf * 4).setAudioPlaybackCaptureConfig(cfg).build()
        } catch (_: Exception) { return }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return }
        refRec = r
        refRun = true
        val w = watcher
        Thread({
            val buf = ShortArray(320)
            try { r.startRecording() } catch (_: Exception) { return@Thread }
            while (refRun) {
                val n = try { r.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
                if (n <= 0) { if (n < 0) break; continue }
                w?.feedRef(buf, n)
                var sum = 0.0
                for (i in 0 until n) { val v = buf[i].toDouble(); sum += v * v }
                val lvl = Math.sqrt(sum / n)
                if (lvl > 350) lastAppSound = System.currentTimeMillis()
                if (lvl > 20) lastAppAny = System.currentTimeMillis()
            }
        }, "nabistan-ref").start()
    }

    private fun stopRef() {
        refRun = false
        val r = refRec ?: return
        refRec = null
        try { r.stop() } catch (_: Exception) {}
        try { r.release() } catch (_: Exception) {}
    }

    /* ---- silent speaker: the video still plays and is captured, but not out loud ---- */
    private var mutedByUs = false
    private var muteBroken = false
    @Volatile private var lastAppAny = 0L

    private fun headphonesOn(): Boolean = try {
        val types = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, 26)
        getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in types } == true
    } catch (_: Exception) { false }

    private fun muteSpeaker(on: Boolean) {
        val am = getSystemService(AudioManager::class.java) ?: return
        if (on) {
            if (mutedByUs || muteBroken || !Prefs.silentSpeaker(this) || headphonesOn()) return
            try {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                mutedByUs = true
                lastAppAny = System.currentTimeMillis()
                main.postDelayed(muteCheck, 5000)
            } catch (_: Exception) {}
        } else if (mutedByUs) {
            main.removeCallbacks(muteCheck)
            try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
            mutedByUs = false
        }
    }

    /** On some phones muting also silences the captured copy: then give the sound back, so signs keep working. */
    private val muteCheck = object : Runnable {
        override fun run() {
            if (!mutedByUs) return
            val am = getSystemService(AudioManager::class.java)
            if (am?.isMusicActive == true && System.currentTimeMillis() - lastAppAny > 3500) {
                muteSpeaker(false)
                muteBroken = true
                status("لەم مۆبایلەدا بڵندگۆ کپ ناکرێت")
            } else main.postDelayed(this, 5000)
        }
    }

    /** A sentence from fast mode: only text in another language goes through the AI (to become Kurdish). */
    private fun fastText(t: String) {
        val seq = seqIn.getAndIncrement()
        pending.incrementAndGet()
        stt.execute {
            val out = ArrayList<Pair<String, String?>>()
            try {
                val kurdish = Regex("[ێۆڕڵەڤ]").containsMatchIn(t)
                val line = if (Prefs.translate(this) && !kurdish) polish(t, "auto") else t.trim()
                if (!line.isNullOrBlank()) out.add(line to null)
            } catch (_: Exception) {
            } finally {
                pending.decrementAndGet()
                deliver(seq, out)
            }
        }
    }

    private fun stopAudio() {
        realtime?.stop(); realtime = null
        muteSpeaker(false)
        stopRef()
        quietVideo(false)
        watcher?.stop(); watcher = null
        listener?.stop(); listener = null
        val p = projection
        projection = null
        try { p?.stop() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        if (live === this) live = null
        running = false
        stopAudio()
        stt.shutdownNow()
        main.removeCallbacks(hideAlert)
        alertView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        alertView = null
        voicesView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        voicesView = null
        hideSource()
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        web?.destroy()
        root = null; web = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        super.onDestroy()
    }
}
