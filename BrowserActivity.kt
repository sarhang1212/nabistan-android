package app.nabistan.bubble

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.graphics.Typeface
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.math.hypot

/**
 * The Nabistan browser: any web page, with the signing avatar floating over it.
 * What is said in a video comes from the site's own captions when it has them (no delay),
 * otherwise from the video's sound, otherwise from the microphone.
 */
class BrowserActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val dp by lazy { resources.displayMetrics.density }
    private fun px(v: Float) = (v * dp).toInt()

    private lateinit var root: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var urlField: EditText
    private lateinit var reloadB: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var page: WebView
    private lateinit var fullBox: FrameLayout
    private var fullView: View? = null
    private var fullCb: WebChromeClient.CustomViewCallback? = null

    // the avatar bubble
    private lateinit var card: FrameLayout
    private lateinit var bubble: WebView
    private lateinit var pill: LinearLayout
    private var menu: View? = null
    private var chip: ImageView? = null        // the bubble folded into a small round button
    private var bubW = 170f
    private var bubbleOn = true
    private var bubbleReady = false
    private val waiting = ArrayList<String>()

    // where the words come from
    private var source = "idle"                // idle | captions | video | mic
    private var forced = "auto"                // auto | captions | video | mic
    private var stt: RealtimeStt? = null
    private var mic: AudioRecord? = null
    @Volatile private var micOn = false
    private val token = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private var injectJs = ""
    private var syncLevel = 0
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var desktop = false
    @Volatile private var adBlock = true

    /** ad companies: their requests are never loaded (YouTube, Facebook... themselves are untouched) */
    private val AD_HOSTS = arrayOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com", "taboola.com",
        "outbrain.com", "criteo.com", "criteo.net", "amazon-adsystem.com", "pubmatic.com", "rubiconproject.com", "openx.net",
        "adsrvr.org", "moatads.com", "popads.net", "propellerads.com", "adform.net", "smartadserver.com", "teads.tv",
        "33across.com", "sharethrough.com", "media.net", "casalemedia.com", "bidswitch.net", "mgid.com", "revcontent.com",
        "zedo.com", "yieldmo.com", "adcolony.com", "applovin.com", "unityads.unity3d.com", "inmobi.com", "popcash.net",
        "exoclick.com", "juicyads.com", "trafficjunky.net", "adsterra.com", "hilltopads.net", "onclickads.net", "admob.com")
    private fun isAd(host: String): Boolean {
        val h = host.lowercase()
        for (a in AD_HOSTS) if (h == a || h.endsWith(".$a")) return true
        return false
    }

    private val home get() = "https://appassets.androidplatform.net/assets/web/start.html?ui=" + Prefs.uiLang(this)

    @SuppressLint("SetJavaScriptEnabled")
    private fun chromeUa(ua: String): String =
        ua.replace("; wv", "").replace(Regex("Version/\\d+(\\.\\d+)* "), "")

    /** App-store pages that sites open to push their own app. */
    private fun isStore(u: Uri): Boolean {
        val h = (u.host ?: return false).lowercase()
        val p = u.path ?: ""
        return (h == "play.google.com" && p.startsWith("/store")) || h == "market.android.com" ||
            h == "apps.apple.com" || h == "itunes.apple.com"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Prefs.shade(Prefs.accent(this), 0.78f)
        injectJs = try { assets.open("web/browser-inject.js").bufferedReader().use { it.readText() }.replace("__TOKEN__", token) } catch (_: Exception) { "" }
        bubW = Prefs.bubbleW(this).coerceIn(110f, 300f)
        adBlock = Prefs.adBlock(this)

        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0F0D24")) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        /* ---- the address bar ---- */
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(6f), px(6f), px(6f), px(6f))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Prefs.tint(Prefs.accent(this@BrowserActivity), 0.08f), Prefs.shade(Prefs.accent(this@BrowserActivity), 0.78f)))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        fun barBtn(icon: String, desc: String, onTap: (View) -> Unit) = ImageView(this).apply {
            setImageDrawable(IconDrawable(icon)); contentDescription = Tr.t(this@BrowserActivity, desc)
            val pd = px(9f); setPadding(pd, pd, pd, pd)
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), null,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            setOnClickListener { v -> onTap(v) }
            layoutParams = LinearLayout.LayoutParams(px(40f), px(40f))
        }
        bar.addView(barBtn("home", "سەرەکی") { page.loadUrl(home) })
        urlField = EditText(this).apply {
            setSingleLine(); textSize = 14.5f
            setTextColor(Color.WHITE); setHintTextColor(Color.argb(170, 255, 255, 255))
            hint = Tr.t(this@BrowserActivity, "بگەڕێ یان ناونیشانێک بنووسە")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(Color.argb(46, 255, 255, 255)) }
            setPadding(px(14f), 0, px(14f), 0)
            textDirection = View.TEXT_DIRECTION_LTR
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) { go(text.toString()); true } else false
            }
        }
        bar.addView(urlField, LinearLayout.LayoutParams(0, px(40f), 1f).apply { marginStart = px(4f); marginEnd = px(4f) })
        reloadB = barBtn("reload", "نوێکردنەوە") { if (progress.visibility == View.VISIBLE) page.stopLoading() else page.reload() }
        bar.addView(reloadB)
        bar.addView(barBtn("hand", "ئەڤاتار") { setBubble(!bubbleOn || chip != null) })
        bar.addView(barBtn("more", "زیاتر") { showMore(it) })
        col.addView(bar, LinearLayout.LayoutParams(-1, -2))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF8A5B"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
        }
        col.addView(progress, LinearLayout.LayoutParams(-1, px(3f)).apply { topMargin = -px(1.5f); bottomMargin = -px(1.5f) })

        /* ---- the web page ---- */
        val loader = AssetServer.loader(this)
        page = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.allowFileAccess = false
            // full sites: some refuse a page that says it is an app's web view
            settings.userAgentString = chromeUa(settings.userAgentString)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(PageBridge(), "__nabPage")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val host = request.url.host ?: return null
                    if (host == "appassets.androidplatform.net") return loader.shouldInterceptRequest(request.url)
                    // ads: known ad companies get an empty answer
                    if (adBlock && isAd(host)) return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    return null
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val s = (u.scheme ?: return false).lowercase()
                    if (s == "http" || s == "https") {
                        // a site sending you to the app store on its own (TikTok, Instagram...): stay on the site
                        if (isStore(u) && !request.hasGesture()) return true
                        return false
                    }
                    // TikTok, Facebook, Instagram, YouTube... try to jump into their own apps with special links
                    // (intent:, snssdk..., fb://, instagram://, vnd.youtube:...). Stay here in the browser instead.
                    if (s == "intent") {
                        try {
                            val i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                            val fb = i.getStringExtra("browser_fallback_url")
                            if (fb != null && (fb.startsWith("https://") || fb.startsWith("http://")) && !isStore(Uri.parse(fb))) view.loadUrl(fb)
                        } catch (_: Exception) {}
                        return true
                    }
                    // only phone, e-mail, SMS and maps links open another app, and only when you tapped them yourself
                    if (s in setOf("tel", "mailto", "sms", "smsto", "geo") && request.hasGesture()) {
                        try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                    }
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    showUrl(url); setLoading(true)
                    if (source != "mic") setSource("idle")
                }
                override fun onPageFinished(view: WebView, url: String) {
                    showUrl(url); setLoading(false); inject()
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { showUrl(url); inject() }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) {
                    this@BrowserActivity.progress.progress = p
                    if (p >= 70) inject()
                }
                override fun onShowCustomView(view: View, callback: CustomViewCallback) { enterFull(view, callback) }
                override fun onHideCustomView() { exitFull() }
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }   // sites never get the camera or microphone
                override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    fileCb?.onReceiveValue(null); fileCb = cb
                    return try { startActivityForResult(params.createIntent(), 41); true } catch (_: Exception) { fileCb = null; false }
                }
            }
            setDownloadListener { url, ua, cd, mime, _ ->
                try {
                    val name = URLUtil.guessFileName(url, cd, mime)
                    val r = DownloadManager.Request(Uri.parse(url))
                        .addRequestHeader("User-Agent", ua)
                        .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                    toast(Tr.t(this@BrowserActivity, "دابەزاندن") + ": " + name)
                } catch (_: Exception) {}
            }
        }
        col.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))

        fullBox = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        root.addView(fullBox, FrameLayout.LayoutParams(-1, -1))

        buildBubble()
        setContentView(root)
        Tr.font(this, root)

        val start = linkFrom(intent) ?: home
        page.loadUrl(start)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkFrom(intent)?.let { page.loadUrl(it) }
    }

    /** a link shared from another app ("Share → Nabistan") or opened with Nabistan */
    private fun linkFrom(i: Intent?): String? {
        if (i == null) return null
        i.data?.let { if (it.scheme == "http" || it.scheme == "https") return it.toString() }
        i.getStringExtra("url")?.let { if (it.isNotBlank()) return it }
        val t = i.getStringExtra(Intent.EXTRA_TEXT) ?: return null
        return Regex("https?://\\S+").find(t)?.value
    }

    private fun go(text: String) {
        val v = text.trim(); if (v.isEmpty()) return
        val url = when {
            v.startsWith("http://") || v.startsWith("https://") -> v
            !v.contains(' ') && Regex("^[^\\s]+\\.[^\\s]{2,}$").matches(v) -> "https://$v"
            else -> "https://www.google.com/search?q=" + Uri.encode(v)
        }
        page.loadUrl(url)
        urlField.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlField.windowToken, 0)
        page.requestFocus()
    }

    private fun showUrl(url: String) {
        if (urlField.hasFocus()) return
        urlField.setText(if (url.startsWith("https://appassets.androidplatform.net")) "" else url)
    }

    private fun setLoading(on: Boolean) {
        progress.visibility = if (on) View.VISIBLE else View.INVISIBLE
        reloadB.setImageDrawable(IconDrawable(if (on) "close" else "reload"))
    }

    private fun inject() { if (injectJs.isNotEmpty()) page.evaluateJavascript(injectJs, null); pushMode() }

    private fun pushMode() {
        val m = when (forced) { "captions" -> "captions"; "video" -> "video"; "mic" -> "off"; else -> "auto" }
        page.evaluateJavascript("window.__nabMode&&window.__nabMode('$m')", null)
    }

    /* ---------------- what the page tells us ---------------- */
    inner class PageBridge {
        private var audioWindow = 0L
        private var audioCount = 0
        private fun ok(t: String) = t == token

        @JavascriptInterface
        fun captions(t: String, text: String, host: String) {
            if (!ok(t)) return
            main.post { if (forced == "auto" || forced == "captions") { setSource("captions"); say(text) } }
        }

        @JavascriptInterface
        fun audio(t: String, b64: String) {
            if (!ok(t) || forced == "captions" || forced == "mic") return
            // never more than real time: a page cannot run up the speech-to-text bill
            val now = System.currentTimeMillis()
            if (now - audioWindow > 1000) { audioWindow = now; audioCount = 0 }
            val bytes = try { Base64.decode(b64, Base64.DEFAULT) } catch (_: Exception) { return }
            audioCount += bytes.size / 2
            if (audioCount > 20000) return
            val n = bytes.size / 2
            val s = ShortArray(n)
            for (i in 0 until n) s[i] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
            main.post { if (source != "video") setSource("video") }
            ensureStt()?.feed(s, n)
        }

        @JavascriptInterface
        fun noAudio(t: String) {
            if (!ok(t)) return
            // the site does not let us hear its video: listen with the microphone instead
            main.post { if (forced == "auto" && source != "captions") startMic() }
        }

        @JavascriptInterface
        fun state(t: String, s: String) {
            if (!ok(t)) return
            main.post {
                when (s) {
                    "idle" -> { if (source != "mic") setSource("idle"); bubbleJs("window.NabistanBubble&&NabistanBubble.hearing(false)") }
                    "captions" -> setSource("captions")
                    "video" -> { if (source != "mic") setSource("video"); bubbleJs("window.NabistanBubble&&NabistanBubble.hearing(true)") }
                }
            }
        }
    }

    /* ---------------- speech to text (video sound or microphone) ---------------- */
    private fun ensureStt(): RealtimeStt? {
        stt?.let { return it }
        val key = Prefs.key(this)
        if (key.isBlank()) { main.post { bubbleStatus("بۆ ناسینەوەی دەنگ، کلیلی دەنگ بۆ نووسین لە ڕێکخستنی بڵقدا دابنێ") }; return null }
        val s = RealtimeStt(key, Prefs.language(this),
            onText = { t -> main.post { say(t) } },
            onPartial = { },
            onError = { e -> main.post { val m = RealtimeStt.errorText(e); bubbleStatus(when (m) { "KEY" -> "کلیلی دەنگ بۆ نووسین کار ناکات"; "QUOTA" -> "کاتی دەنگ بۆ نووسین تەواو بووە"; else -> m }) } })
        s.start()
        stt = s
        return s
    }

    private fun stopStt() { stt?.stop(); stt = null }

    private fun startMic() {
        if (micOn) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        val st = ensureStt() ?: return
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400)) } catch (_: Exception) { null }
        if (r == null || r.state != AudioRecord.STATE_INITIALIZED) { bubbleStatus("مایکرۆفۆن کار ناکات"); return }
        mic = r; micOn = true
        r.startRecording()
        setSource("mic")
        Thread({
            val b = ShortArray(1600)
            while (micOn) { val n = r.read(b, 0, b.size); if (n > 0) st.feed(b, n) }
            try { r.stop(); r.release() } catch (_: Exception) {}
        }, "nabistan-browser-mic").start()
    }

    private fun stopMic() { micOn = false; mic = null; if (source == "mic") setSource("idle") }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == 7 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startMic()
    }

    /* ---------------- the avatar bubble ---------------- */
    private fun bubbleRgb(): Int = try { Color.parseColor(Prefs.bubbleColor(this)) } catch (_: Exception) { Color.parseColor("#4B3BD6") }
    private fun shade(c: Int, f: Float, a: Int = 255): Int {
        val m = { v: Int -> if (f >= 1f) (v + (255 - v) * (f - 1f)).toInt().coerceIn(0, 255) else (v * f).toInt().coerceIn(0, 255) }
        return Color.argb(a, m(Color.red(c)), m(Color.green(c)), m(Color.blue(c)))
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildBubble() {
        card = FrameLayout(this).apply {
            foreground = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(Color.TRANSPARENT); setStroke(px(1f), Color.argb(90, 255, 255, 255)) }
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(Color.TRANSPARENT) }
            clipToOutline = true
            elevation = 14 * dp
        }
        val loader = AssetServer.loader(this)
        bubble = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.textZoom = 100
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            isVerticalScrollBarEnabled = false
            addJavascriptInterface(BubbleBridge(), "NabistanAndroid")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(request.url)
                override fun onPageFinished(view: WebView, url: String) { main.postDelayed({ if (!bubbleReady) onBubbleReady() }, 3000) }
            }
            loadUrl("https://appassets.androidplatform.net/assets/web/index.html?bubble=1")
        }
        card.addView(bubble, FrameLayout.LayoutParams(-1, -1))
        // one finger drags it, two fingers make it bigger or smaller; the web page inside needs no touches
        val touch = View(this)
        touch.setOnTouchListener(mover())
        card.addView(touch, FrameLayout.LayoutParams(-1, -1))
        val handle = ImageView(this).apply {
            setImageDrawable(IconDrawable("menu"))
            background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(Color.argb(110, 0, 0, 0)); setStroke(px(0.8f), Color.argb(70, 255, 255, 255)) }
            val pd = px(3f); setPadding(pd, pd, pd, pd)
            contentDescription = Tr.t(this@BrowserActivity, "لیستی بڵق")
            setOnClickListener { toggleMenu() }
            setOnLongClickListener { toggleMenu(); true }
        }
        card.addView(handle, FrameLayout.LayoutParams(px(34f), px(18f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = px(5f) })
        root.addView(card, FrameLayout.LayoutParams(px(bubW), px(bubW * 4 / 3)))

        pill = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; elevation = 14 * dp }
        root.addView(pill, FrameLayout.LayoutParams(-2, -2))
        paintPill()

        // start low on the right, above the page's own buttons
        root.post {
            card.x = (root.width - px(bubW) - px(12f)).toFloat()
            card.y = (root.height - px(bubW * 4 / 3) - px(90f)).toFloat()
            placePill()
        }
        main.postDelayed(syncLoop, 800)
    }

    private fun onBubbleReady() {
        if (bubbleReady) return
        bubbleReady = true
        bubbleJs("window.NabistanBubble&&NabistanBubble.setSpeed&&NabistanBubble.setSpeed(${Prefs.signSpeed(this)})")
        bubbleJs("window.NabistanBubble&&NabistanBubble.setGlass&&NabistanBubble.setGlass(${Prefs.glass(this)})")
        bubbleJs("window.NabistanBubble&&NabistanBubble.setColor&&NabistanBubble.setColor(${JSONObject.quote(Prefs.bubbleColor(this))})")
        for (t in waiting) say(t)
        waiting.clear()
    }

    inner class BubbleBridge {
        @JavascriptInterface fun ready() { main.post { onBubbleReady() } }
        @JavascriptInterface
        fun askAsync(id: String, prompt: String): Boolean = AskBridge.ask(this@BrowserActivity, prompt) { r ->
            bubbleJs("window.__nabAsk&&window.__nabAsk(${JSONObject.quote(id)},${if (r == null) "null" else JSONObject.quote(r)})")
        }
    }

    private fun bubbleJs(code: String) { if (::bubble.isInitialized) bubble.evaluateJavascript(code, null) }

    private fun say(text: String) {
        if (!bubbleOn) return
        if (!bubbleReady) { waiting.add(text); if (waiting.size > 30) waiting.removeAt(0); return }
        bubbleJs("window.NabistanBubble&&NabistanBubble.say(${JSONObject.quote(text)},null)")
    }

    private fun bubbleStatus(msg: String) {
        val m = Tr.t(this, msg)
        bubbleJs("window.NabistanBubble&&NabistanBubble.status(${JSONObject.quote(m)})")
        main.postDelayed({ bubbleJs("window.NabistanBubble&&NabistanBubble.status('')") }, 5000)
    }

    /** the avatar falls behind: slow the video down, and if it keeps falling behind, pause it a moment */
    private val syncLoop = object : Runnable {
        override fun run() {
            if (isFinishing) return
            if (bubbleReady && bubbleOn && chip == null) {
                bubble.evaluateJavascript("window.NabistanBubble&&NabistanBubble.backlog?NabistanBubble.backlog():0") { r ->
                    val n = r?.trim('"')?.toIntOrNull() ?: 0
                    val mode = Prefs.browserSync(this@BrowserActivity)
                    val lvl = when {
                        mode == "off" -> 0
                        n >= 6 && mode == "pause" -> 2
                        syncLevel == 2 && n > 1 && mode == "pause" -> 2
                        n >= 3 -> 1
                        syncLevel >= 1 && n > 1 -> 1
                        else -> 0
                    }
                    if (lvl != syncLevel) { syncLevel = lvl; page.evaluateJavascript("window.__nabSync&&window.__nabSync($lvl)", null) }
                }
            } else if (syncLevel != 0) { syncLevel = 0; page.evaluateJavascript("window.__nabSync&&window.__nabSync(0)", null) }
            main.postDelayed(this, 600)
        }
    }

    private fun mover(): View.OnTouchListener {
        var sx = 0f; var sy = 0f; var dx0 = 0f; var dy0 = 0f; var d0 = 0f; var w0 = 0f; var pinch = false; var moved = false
        fun dist(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; dx0 = card.x; dy0 = card.y; moved = false; pinch = false; hideMenu() }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) { pinch = true; d0 = dist(e); w0 = bubW }
                MotionEvent.ACTION_MOVE -> {
                    if (pinch && e.pointerCount >= 2) {
                        if (d0 > 10) { setBubW(w0 * dist(e) / d0) }
                    } else if (!pinch) {
                        val ddx = e.rawX - sx; val ddy = e.rawY - sy
                        if (!moved && hypot(ddx, ddy) > 8 * dp) moved = true
                        if (moved) { card.x = (dx0 + ddx).coerceIn(0f, (root.width - card.width).toFloat()); card.y = (dy0 + ddy).coerceIn(0f, (root.height - card.height).toFloat()); placePill() }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (pinch) Prefs.setBubbleW(this, bubW); pinch = false }
            }
            true
        }
    }

    private fun setBubW(w: Float) {
        bubW = w.coerceIn(96f, minOf(320f, root.width / dp - 16f))
        val l = card.layoutParams; l.width = px(bubW); l.height = px(bubW * 4 / 3); card.layoutParams = l
        card.post {
            card.x = card.x.coerceIn(0f, maxOf(0f, (root.width - card.width).toFloat()))
            card.y = card.y.coerceIn(0f, maxOf(0f, (root.height - card.height).toFloat()))
            placePill()
        }
    }

    /* the pill over the bubble: where the words come from (captions / video sound / microphone); tap one to choose it */
    private fun setSource(s: String) { if (s == source) return; source = s; paintPill() }

    private fun paintPill() {
        pill.removeAllViews()
        val b = bubbleRgb()
        pill.setPadding(px(2.5f), px(2.5f), px(2.5f), px(2.5f))
        pill.background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(shade(b, 0.25f, 235)); setStroke(px(0.8f), Color.argb(90, 255, 255, 255)) }
        pill.layoutDirection = if (Tr.ltr(this)) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        val segs = listOf(Triple("cc", "ژێرنووس", "captions"), Triple("speaker", "دەنگی ڤیدیۆ", "video"), Triple("mic", "مایکرۆفۆن", "mic"))
        for ((ic, label, key) in segs) {
            val on = source == key
            val chosen = forced == key
            pill.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(px(7f), px(3f), px(9f), px(3f))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    if (on) intArrayOf(shade(b, 1.45f, 255), shade(b, 1.05f, 255)) else intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT)).apply {
                    cornerRadius = 99 * dp
                    if (chosen && !on) setStroke(px(1f), Color.argb(150, 255, 255, 255))
                }
                alpha = if (on) 1f else 0.7f
                addView(ImageView(this@BrowserActivity).apply { setImageDrawable(IconDrawable(ic)) }, LinearLayout.LayoutParams(px(13f), px(13f)))
                if (on || chosen) addView(TextView(this@BrowserActivity).apply {
                    text = Tr.t(this@BrowserActivity, label); setTextColor(Color.WHITE); textSize = 10.5f
                    setPadding(px(4f), 0, 0, 0); includeFontPadding = false
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                contentDescription = Tr.t(this@BrowserActivity, label)
                setOnClickListener { choose(key) }
            })
        }
        Tr.font(this, pill)
        pill.post { placePill() }
    }

    /** tapping the source you already forced gives the choice back to the app (automatic) */
    private fun choose(key: String) {
        forced = if (forced == key) "auto" else key
        if (forced == "mic") startMic() else stopMic()
        if (forced == "captions") stopStt()
        pushMode()
        toast(Tr.t(this, if (forced == "auto") "خۆکار" else when (key) { "captions" -> "ژێرنووس"; "video" -> "دەنگی ڤیدیۆ"; else -> "مایکرۆفۆن" }))
        paintPill()
    }

    private fun placePill() {
        if (!::pill.isInitialized) return
        pill.visibility = if (bubbleOn && chip == null && card.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        val w = pill.width; val h = pill.height
        pill.x = (card.x + card.width / 2f - w / 2f).coerceIn(4f, maxOf(4f, (root.width - w - 4).toFloat()))
        val above = card.y - h - px(5f)
        pill.y = if (above >= 4) above else card.y + card.height + px(5f)
        menu?.let { placeMenu(it) }
    }

    /* the ≡ menu: size, see-through, colour, fold away, turn off */
    private fun hideMenu() { menu?.let { root.removeView(it) }; menu = null }

    private fun toggleMenu() {
        if (menu != null) { hideMenu(); return }
        val b = bubbleRgb()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6f), px(6f), px(6f), px(6f))
            background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(shade(b, 0.22f, 245)); setStroke(px(0.8f), Color.argb(80, 255, 255, 255)) }
            elevation = 20 * dp
            layoutDirection = if (Tr.ltr(this@BrowserActivity)) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        }
        fun row(icon: String, label: String, tint: Int = Color.WHITE, onTap: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(7f), px(12f), px(7f))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), null,
                GradientDrawable().apply { cornerRadius = 10 * dp; setColor(Color.WHITE) })
            addView(ImageView(this@BrowserActivity).apply { setImageDrawable(IconDrawable(icon, tint)) }, LinearLayout.LayoutParams(px(18f), px(18f)))
            addView(TextView(this@BrowserActivity).apply { text = Tr.t(this@BrowserActivity, label); setTextColor(tint); textSize = 13f; setPadding(px(10f), 0, px(4f), 0) })
            setOnClickListener { onTap() }
        }
        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(4f), px(6f), px(4f))
            addView(ImageView(this@BrowserActivity).apply { setImageDrawable(IconDrawable("resize")) }, LinearLayout.LayoutParams(px(18f), px(18f)))
            addView(TextView(this@BrowserActivity).apply { text = Tr.t(this@BrowserActivity, "قەبارە"); setTextColor(Color.WHITE); textSize = 13f; setPadding(px(10f), 0, px(10f), 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            for ((ic, d) in listOf("plus" to 30f, "minus" to -30f)) addView(ImageView(this@BrowserActivity).apply {
                setImageDrawable(IconDrawable(ic)); val pd = px(6f); setPadding(pd, pd, pd, pd)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(120, 30, 34, 38)); setStroke(px(0.8f), Color.argb(90, 255, 255, 255)) }
                setOnClickListener { setBubW(bubW + d); Prefs.setBubbleW(this@BrowserActivity, bubW) }
            }, LinearLayout.LayoutParams(px(28f), px(28f)).apply { marginStart = px(6f) })
        }
        box.addView(sizeRow)
        box.addView(row("glass", "ڕوونی") {
            val steps = intArrayOf(100, 75, 50, 30); val cur = Prefs.glass(this)
            val i = steps.indexOfFirst { it <= cur }.let { if (it < 0) 0 else it }
            Prefs.setGlass(this, steps[(i + 1) % steps.size])
            bubbleJs("window.NabistanBubble&&NabistanBubble.setGlass(${Prefs.glass(this)})")
        })
        box.addView(row("palette", "ڕەنگ") {
            val cols = Prefs.BUBBLE_COLORS; val i = cols.indexOfFirst { it.equals(Prefs.bubbleColor(this), true) }
            Prefs.setBubbleColor(this, cols[(i + 1) % cols.size])
            bubbleJs("window.NabistanBubble&&NabistanBubble.setColor(${JSONObject.quote(Prefs.bubbleColor(this))})")
            (menu?.background as? GradientDrawable)?.setColor(shade(bubbleRgb(), 0.22f, 245)); paintPill()
        })
        box.addView(View(this).apply { setBackgroundColor(Color.argb(40, 255, 255, 255)) }, LinearLayout.LayoutParams(-1, maxOf(1, px(0.8f))).apply { setMargins(px(8f), px(3f), px(8f), px(3f)) })
        box.addView(row("minimize", "شاردنەوە") { hideMenu(); fold(true) })
        box.addView(row("close", "لابردن", Color.parseColor("#FF8A80")) { hideMenu(); setBubble(false) })
        menu = box
        Tr.font(this, box)
        root.addView(box, FrameLayout.LayoutParams(-2, -2))
        box.post { placeMenu(box) }
    }

    private fun placeMenu(v: View) {
        v.x = (card.x + card.width / 2f - v.width / 2f).coerceIn(4f, maxOf(4f, (root.width - v.width - 4).toFloat()))
        v.y = (card.y + card.height - v.height - px(28f)).coerceIn(4f, maxOf(4f, (root.height - v.height - 4).toFloat()))
    }

    /** folded: a small round avatar button that opens it again */
    private fun fold(on: Boolean) {
        if (on) {
            if (chip != null) return
            card.visibility = View.INVISIBLE
            val c = ImageView(this).apply {
                setImageResource(R.drawable.bubble_icon)
                val pd = px(8f); setPadding(pd, pd, pd, pd)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bubbleRgb()); setStroke(px(1.5f), Color.WHITE) }
                elevation = 14 * dp
                contentDescription = Tr.t(this@BrowserActivity, "ئەڤاتار")
                setOnClickListener { fold(false) }
            }
            chip = c
            root.addView(c, FrameLayout.LayoutParams(px(52f), px(52f)))
            c.x = (card.x + card.width - px(52f)).coerceAtLeast(0f); c.y = (card.y + card.height - px(52f)).coerceAtLeast(0f)
        } else {
            chip?.let { root.removeView(it) }; chip = null
            card.visibility = View.VISIBLE
        }
        placePill()
    }

    private fun setBubble(on: Boolean) {
        bubbleOn = on
        if (on) { fold(false); card.visibility = View.VISIBLE }
        else { fold(false); card.visibility = View.GONE; stopMic(); stopStt() }
        placePill()
    }

    /* ---------------- ⋮ menu ---------------- */
    private fun showMore(anchor: View) {
        val pm = android.widget.PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, Tr.t(this, "پاشەوە"))
        pm.menu.add(0, 2, 1, Tr.t(this, "پێشەوە"))
        pm.menu.add(0, 3, 2, Tr.t(this, if (desktop) "ماڵپەڕی مۆبایل" else "ماڵپەڕی کۆمپیوتەر"))
        pm.menu.add(0, 4, 3, Tr.t(this, "ناردنی لینک"))
        pm.menu.add(0, 5, 4, Tr.t(this, "کردنەوە لە وێبگەڕێکی تر"))
        val sync = Prefs.browserSync(this)
        pm.menu.add(0, 7, 6, Tr.t(this, "دەرچوون لە هەموو ماڵپەڕەکان"))
        pm.menu.add(0, 8, 7, Tr.t(this, "بلۆککردنی ڕیکلام") + ": " + Tr.t(this, if (adBlock) "کراوە" else "داخراوە"))
        pm.menu.add(0, 6, 5, Tr.t(this, "کاتێک ئەڤاتار دوا دەکەوێت") + ": " + Tr.t(this, when (sync) { "slow" -> "تەنها خاوکردنەوە"; "off" -> "هیچ مەکە"; else -> "خاوکردنەوە و ڕاگرتن" }))
        pm.setOnMenuItemClickListener { it ->
            when (it.itemId) {
                1 -> if (page.canGoBack()) page.goBack()
                2 -> if (page.canGoForward()) page.goForward()
                3 -> {
                    desktop = !desktop
                    page.settings.userAgentString = if (desktop) "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36" else null
                    if (!desktop) page.settings.userAgentString = chromeUa(page.settings.userAgentString)
                    page.reload()
                }
                4 -> page.url?.let { u -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), null)) }
                5 -> page.url?.let { u -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(null)) } catch (_: Exception) {} }
                6 -> Prefs.setBrowserSync(this, when (sync) { "pause" -> "slow"; "slow" -> "off"; else -> "pause" })
                8 -> { adBlock = !adBlock; Prefs.setAdBlock(this, adBlock); page.reload() }
                7 -> android.app.AlertDialog.Builder(this)
                    .setMessage(Tr.t(this, "لە هەموو ماڵپەڕەکان دەردەچیت (فەیسبووک، یوتیوب...). دڵنیای؟"))
                    .setPositiveButton(Tr.t(this, "دەرچوون")) { _, _ ->
                        CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush() }
                        android.webkit.WebStorage.getInstance().deleteAllData()
                        page.clearCache(true); page.clearHistory(); page.loadUrl(home)
                        toast(Tr.t(this, "لە هەموو ماڵپەڕەکان دەرچوویت"))
                    }
                    .setNegativeButton(Tr.t(this, "نەخێر"), null)
                    .show()
            }
            true
        }
        pm.show()
    }

    /* ---------------- full-screen video (the avatar stays on top) ---------------- */
    private fun enterFull(v: View, cb: WebChromeClient.CustomViewCallback) {
        if (fullView != null) { cb.onCustomViewHidden(); return }
        fullView = v; fullCb = cb
        fullBox.addView(v, FrameLayout.LayoutParams(-1, -1))
        fullBox.visibility = View.VISIBLE
        bar.visibility = View.GONE
        // the bubble, its pill and menu stay above the video
        card.bringToFront(); pill.bringToFront(); chip?.bringToFront(); menu?.bringToFront()
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY }
        root.post { setBubW(bubW) }
    }

    private fun exitFull() {
        val v = fullView ?: return
        fullBox.removeView(v); fullBox.visibility = View.GONE
        fullView = null; fullCb?.onCustomViewHidden(); fullCb = null
        bar.visibility = View.VISIBLE
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.show(WindowInsets.Type.systemBars())
        else { window.decorView.systemUiVisibility = 0 }
        root.post { setBubW(bubW) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullView != null -> exitFull()
            menu != null -> hideMenu()
            page.canGoBack() -> page.goBack()
            else -> super.onBackPressed()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 41) {
            fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data)); fileCb = null
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    // sign-ins (cookies) are written to storage at once, so you stay signed in even if Android closes the app
    override fun onPause() { super.onPause(); shown = false; page.onPause(); CookieManager.getInstance().flush() }
    override fun onResume() {
        super.onResume(); live = this; shown = true; page.onResume()
        watchListening(WatchLink.watchListening(this))
    }

    /* ---------------- the linked watch ---------------- */
    private var wPill: TextView? = null
    private var wBanner: View? = null

    /** a small "⌚ the watch is listening" pill under the address bar */
    fun watchListening(on: Boolean) = main.post {
        if (!on) { wPill?.let { root.removeView(it) }; wPill = null; return@post }
        if (wPill != null) return@post
        val t = TextView(this).apply {
            text = "⌚ " + Tr.t(this@BrowserActivity, "کاتژمێرەکەت گوێ دەگرێت")
            setTextColor(Color.WHITE); textSize = 11.5f; setTypeface(typeface, Typeface.BOLD)
            setPadding(px(11f), px(4f), px(11f), px(4f)); elevation = 6 * dp
            background = GradientDrawable().apply { cornerRadius = 99 * dp; setColor(Color.argb(215, 20, 24, 40)); setStroke(px(1f), Color.parseColor("#5CF0A8")) }
        }
        root.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = bar.bottom + px(8f); marginStart = px(10f) })
        wPill = t
    }

    /** the watch heard a sound while you browse: a banner at the top, so you see it without leaving the video */
    fun watchSound(em: String, name: String, urgent: Boolean) = main.post {
        wBanner?.let { root.removeView(it) }
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14f), px(10f), px(16f), px(10f)); elevation = 20 * dp
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                if (urgent) intArrayOf(Color.parseColor("#FF4D5E"), Color.parseColor("#C2185B")) else intArrayOf(Prefs.accent(this@BrowserActivity), Color.parseColor("#2A2F55"))).apply { cornerRadius = 18 * dp }
            addView(TextView(context).apply { text = em; textSize = 26f })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(px(10f), 0, 0, 0)
                addView(TextView(context).apply { text = Tr.t(this@BrowserActivity, name); setTextColor(Color.WHITE); textSize = 15f; setTypeface(typeface, Typeface.BOLD) })
                addView(TextView(context).apply { text = "⌚ " + Tr.t(this@BrowserActivity, "کاتژمێرەکەت هەستی بەم دەنگە کرد"); setTextColor(Color.argb(220, 255, 255, 255)); textSize = 11.5f })
            })
            setOnClickListener { root.removeView(this); if (wBanner === this) wBanner = null }
            alpha = 0f; translationY = -20 * dp
        }
        root.addView(b, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = bar.bottom + px(36f) })
        wBanner = b
        b.animate().alpha(1f).translationY(0f).setDuration(220).start()
        main.postDelayed({ if (wBanner === b) b.animate().alpha(0f).setDuration(300).withEndAction { root.removeView(b); if (wBanner === b) wBanner = null }.start() }, if (urgent) 9000 else 5000)
    }

    companion object {
        @Volatile var live: BrowserActivity? = null
        @Volatile var shown = false
    }

    override fun onDestroy() {
        if (live === this) { live = null; shown = false }
        main.removeCallbacks(syncLoop)
        stopMic(); stopStt()
        try { (page.parent as? ViewGroup)?.removeView(page); page.destroy() } catch (_: Exception) {}
        try { bubble.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
