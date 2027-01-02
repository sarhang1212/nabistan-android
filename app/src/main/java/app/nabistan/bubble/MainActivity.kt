package app.nabistan.bubble

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.view.View
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/** The whole Silvo app (home, talk, dictionary, sounds, camera) in a full-screen web view. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var pendingPermission: PermissionRequest? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val reqPerm = 51
    // location: asked only after the person taps "detect" in the welcome; only the country is worked out, on the phone
    private val reqGeo = 52
    // phone notifications: the permission (Android 13+) and a notification tapped while the app was closed
    private val reqPush = 53
    private var pendingPush: String? = null
    private var geoOrigin: String? = null
    private var geoCb: GeolocationPermissions.Callback? = null
    private val reqFile = 52

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loader = AssetServer.loader(this)
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#F6F8F8"))
            // like an app: the page never stretches or bounces at its ends
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setGeolocationEnabled(true)
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            addJavascriptInterface(AppBridge(), "NabistanApp")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.host == "appassets.androidplatform.net") return false
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread { handlePermission(request) }
                }

                override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                    if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        callback.invoke(origin, true, false); return
                    }
                    geoOrigin = origin; geoCb = callback
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), reqGeo)
                }

                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
                    fileCallback?.onReceiveValue(null)
                    fileCallback = callback
                    return try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(params.createIntent(), reqFile)
                        true
                    } catch (e: Exception) {
                        fileCallback = null
                        false
                    }
                }
            }
        }
        setContentView(web)
        // full screen: the app also fills the strip around the camera (the page keeps its content clear of it)
        if (android.os.Build.VERSION.SDK_INT >= 28) try {
            val lp = window.attributes; lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; window.attributes = lp
        } catch (_: Exception) {}
        try { android.app.backup.BackupManager(this).dataChanged() } catch (_: Exception) {}
        web.postDelayed({ if (!isFinishing) Updater.check(this, true) }, 4000)
        pendingPush = pushJson(intent)
        Push.onToken = { runOnUiThread { try { web.evaluateJavascript("window.__nabPushToken&&window.__nabPushToken()", null) } catch (_: Exception) {} } }
        Push.start(this)
        if (savedInstanceState == null) {
            val h = if (intent?.data?.scheme == "silvo") "pulse" else intent?.getStringExtra("hash")?.filter { it.isLetterOrDigit() || it == '-' }
            web.loadUrl("https://appassets.androidplatform.net/assets/web/index.html" + if (h.isNullOrEmpty()) "" else "#$h")
        } else {
            web.restoreState(savedInstanceState)
        }
    }

    /** What a tapped notification should open: {"pv":"act"} or {"pv":"chat","pa":uid}. */
    private fun pushJson(i: Intent?): String? {
        if (i == null) return null
        // a Silvo QR code: silvo://u/<username> or silvo://id/<account>
        val d = i.data
        if (d != null && d.scheme == "silvo") {
            val kind = d.host ?: ""
            val who = (d.pathSegments?.firstOrNull() ?: "").filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(40)
            if ((kind == "u" || kind == "id") && who.isNotEmpty()) return org.json.JSONObject().put("pv", kind).put("pa", who).toString()
            return null
        }
        val pv = i.getStringExtra("pv")?.filter { it.isLetterOrDigit() } ?: return null
        if (pv.isEmpty()) return null
        val pa = i.getStringExtra("pa")?.filter { it.isLetterOrDigit() || it == '_' }?.take(60) ?: ""
        // a call notification rings until it is answered: opening the app stops it
        if (pv == "call" && pa.isNotEmpty()) try { getSystemService(android.app.NotificationManager::class.java)?.cancel(pa.hashCode()) } catch (_: Throwable) {}
        return org.json.JSONObject().put("pv", pv).put("pa", pa).toString()
    }

    // the app is already open (one window): a tapped notification goes straight to its page
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val o = pushJson(intent)
        if (o != null) {
            web.evaluateJavascript("window.__nabPushOpen&&window.__nabPushOpen(${org.json.JSONObject.quote(o)})", null)
            return
        }
        val h = intent.getStringExtra("hash")?.filter { it.isLetterOrDigit() || it == '-' }
        if (!h.isNullOrEmpty()) web.evaluateJavascript("location.hash=${org.json.JSONObject.quote(h)}", null)
    }

    private fun notifOn(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return try { getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() ?: false } catch (_: Exception) { false }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private fun handlePermission(request: PermissionRequest) {
        val need = mutableListOf<String>()
        for (r in request.resources) {
            if (r == PermissionRequest.RESOURCE_VIDEO_CAPTURE) need.add(Manifest.permission.CAMERA)
            if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE) need.add(Manifest.permission.RECORD_AUDIO)
        }
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            request.grant(request.resources)
        } else {
            pendingPermission?.deny()
            pendingPermission = request
            requestPermissions(missing.toTypedArray(), reqPerm)
        }
    }

    /* ---- live Kurdish speech for the app itself: the phone records, ElevenLabs turns it into text ----
       (the browser's own speech recognition is not available inside an Android WebView, and has no Sorani) */
    private var sttListener: AudioListener? = null
    private var sttRealtime: RealtimeStt? = null
    private val sttPool = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val sttRecent = ArrayDeque<String>()
    private val reqMic = 7
    private var sttLangWanted = "ckb"

    @Volatile private var lastFinal = ""
    @Volatile private var lastFinalAt = 0L
    private val vidFrames = ArrayList<ByteArray>()
    private val vidFiles = ArrayList<java.io.File>()
    private fun googleJs(tok: String?, err: String) {
        runOnUiThread { web.evaluateJavascript("window.__nabGoogle&&window.__nabGoogle(" + org.json.JSONObject.quote(tok ?: "") + "," + org.json.JSONObject.quote(err) + ")", null) }
    }
    private fun sttJs(type: String, text: String = "") {
        if (type == "final") {
            // the same sentence twice in a row (end of speech committed again when the mic stops) is sent once
            val k = text.replace(Regex("[\\p{Punct}،؟]"), " ").replace(Regex("\\s+"), " ").trim()
            val now = System.currentTimeMillis()
            if (k == lastFinal && now - lastFinalAt < 8000) return
            lastFinal = k; lastFinalAt = now
        }
        runOnUiThread { web.evaluateJavascript("window.__nabStt&&window.__nabStt(${org.json.JSONObject.quote(type)},${org.json.JSONObject.quote(text)})", null) }
    }

    @SuppressLint("MissingPermission")
    private fun sttBegin(lang: String): String {
        val key = Prefs.key(this)
        if (key.isBlank()) return "nokey"
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            sttLangWanted = lang
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqMic)
            return "perm"
        }
        sttListener?.stop(); sttListener = null
        val min = android.media.AudioRecord.getMinBufferSize(16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, min * 4)
        } catch (e: Exception) { return "nomic" }
        if (rec.state != android.media.AudioRecord.STATE_INITIALIZED) { rec.release(); return "nomic" }
        try { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(rec.audioSessionId)?.enabled = true } catch (_: Exception) {}
        sttRealtime?.stop(); sttRealtime = null
        var lvN = 0; var lvMax = 0.0
        val level: (ShortArray, Int) -> Unit = { a, n ->
            var sum = 0.0
            for (i in 0 until n) { val v = a[i] / 32768.0; sum += v * v }
            val r = Math.sqrt(sum / maxOf(1, n)); if (r > lvMax) lvMax = r
            if (++lvN >= 5) {   // ten times a second
                val v = (Math.log10(1 + lvMax * 60) / Math.log10(61.0)).coerceIn(0.0, 1.0)
                sttJs("lv", String.format(java.util.Locale.US, "%.2f", v)); lvN = 0; lvMax = 0.0
            }
        }
        if (Prefs.fast(this)) {
            // fast mode: streamed while spoken; each finished sentence is signed almost at once
            val rt = RealtimeStt(key, lang,
                onText = { t ->
                    sttPool.execute {
                        var line = t.trim()
                        val ai = Prefs.aiKey(this)
                        if (Prefs.translate(this) && ai.isNotBlank() && !Regex("[ێۆڕڵەڤ]").containsMatchIn(line)) {
                            line = try { AiFixer(ai, "auto", true).fix(line, sttRecent.toList()) } catch (_: Exception) { line }
                        }
                        if (line.isNotBlank()) { sttRecent.addLast(line); while (sttRecent.size > 5) sttRecent.removeFirst(); sttJs("final", line) }
                    }
                },
                onPartial = { p -> if (p.isNotBlank()) sttJs("busy") },
                onError = { e -> sttJs("error", when (val t = RealtimeStt.errorText(e)) { "KEY" -> "کلیلی دەنگ بۆ نووسین کار ناکات"; "QUOTA" -> "کاتی دەنگ بۆ نووسین تەواو بووە"; else -> t }) })
            rt.start(); sttRealtime = rt
            sttListener = AudioListener(rec, { s, n -> rt.feed(s, n); level(s, n) }, false) { }.also { it.start() }
            sttJs("listening")
            return "ok"
        }
        sttListener = AudioListener(rec, { s, n -> level(s, n) }, false) { pcm ->
            sttJs("busy")
            sttPool.execute {
                try {
                    val (text, _) = SttClient(key, lang).transcribe(pcm, false)
                    var line = text.trim()
                    val ai = Prefs.aiKey(this)
                    if (line.isNotEmpty() && Prefs.aiFix(this) && ai.isNotBlank()) {
                        line = try { AiFixer(ai, lang, Prefs.translate(this)).fix(line, sttRecent.toList()) } catch (_: Exception) { line }
                    }
                    if (line.isNotBlank()) {
                        sttRecent.addLast(line); while (sttRecent.size > 5) sttRecent.removeFirst()
                        sttJs("final", line)
                    } else sttJs("idlebusy")
                } catch (e: SttException) {
                    sttJs("error", if (e.code == 401 || e.code == 403) "کلیلی دەنگ بۆ نووسین کار ناکات" else if (e.code == 402 || e.code == 429) "کاتی دەنگ بۆ نووسین تەواو بووە" else "هەڵەی خزمەتگوزاری")
                } catch (e: Exception) {
                    sttJs("error", "ئینتەرنێت نییە")
                }
            }
        }.also { it.start() }
        sttJs("listening")
        return "ok"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqMic) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                val r = sttBegin(sttLangWanted)
                if (r != "ok") sttJs("error", "مایکرۆفۆن کار ناکات")
            } else sttJs("error", "ڕێگە بە مایکرۆفۆن نەدرا")
            return
        }
        if (requestCode == reqPush) {
            val ok = notifOn()
            if (ok) Push.start(this)
            web.evaluateJavascript("window.__nabPushPerm&&window.__nabPushPerm($ok)", null)
            return
        }
        if (requestCode == reqGeo) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            geoCb?.invoke(geoOrigin, ok, false); geoCb = null; geoOrigin = null
            return
        }
        if (requestCode != reqPerm) return
        val req = pendingPermission ?: return
        pendingPermission = null
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) req.grant(req.resources) else req.deny()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqFile) return
        // a picker that lets you choose more than one (Google Photos does) returns them in clipData, which parseResult does not read
        var uris: Array<Uri>? = null
        if (resultCode == Activity.RESULT_OK && data != null) {
            val clip = data.clipData
            uris = if (clip != null && clip.itemCount > 0) Array(clip.itemCount) { clip.getItemAt(it).uri }
                   else data.data?.let { arrayOf(it) }
        }
        if (uris == null) uris = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    inner class AppBridge {
        /** Phone notifications: this phone's address (empty until Firebase gives one), the permission, topics, the settings page. */
        @JavascriptInterface fun pushToken(): String { val t = Push.token(this@MainActivity); if (t.isEmpty()) Push.start(this@MainActivity); return t }
        @JavascriptInterface fun pushAllowed(): Boolean = notifOn()
        @JavascriptInterface fun pushAsk() {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqPush)
                else web.evaluateJavascript("window.__nabPushPerm&&window.__nabPushPerm(${notifOn()})", null)
            }
        }
        @JavascriptInterface fun pushSettings() {
            runOnUiThread {
                try { startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)) } catch (_: Exception) {}
            }
        }
        @JavascriptInterface fun pushTopic(name: String, on: Boolean) { if (Regex("[A-Za-z0-9_]{1,40}").matches(name)) Push.topic(name, on) }
        @JavascriptInterface fun pushOpen(): String { val o = pendingPush ?: ""; pendingPush = null; return o }
        // stop a ringing call notification (answered or declined inside the app)
        @JavascriptInterface fun pushClear(pa: String) { val k = pa.filter { it.isLetterOrDigit() || it == '_' }.take(60); if (k.isNotEmpty()) try { getSystemService(android.app.NotificationManager::class.java)?.cancel(k.hashCode()) } catch (_: Throwable) {} }

        @JavascriptInterface
        fun openBubble() {
            runOnUiThread { startActivity(Intent(this@MainActivity, SetupActivity::class.java)) }
        }

        @JavascriptInterface
        fun bubbleRunning(): Boolean = BubbleService.running

        /** Starts live speech recognition for the app (Kurdish by default). Returns ok, perm, nokey or nomic. */
        @JavascriptInterface
        fun sttStart(lang: String): String {
            val l = if (lang == "ckb" || lang == "en" || lang == "auto") lang else "ckb"
            return try { sttBegin(l) } catch (e: Exception) { "nomic" }
        }

        /** The page asks Claude (translation into Kurdish, sign glosses); the answer arrives in window.__nabAsk(id, text). */
        @JavascriptInterface
        fun askAsync(id: String, prompt: String): Boolean = AskBridge.ask(this@MainActivity, prompt) { r ->
            web.evaluateJavascript("window.__nabAsk&&window.__nabAsk(${org.json.JSONObject.quote(id)},${if (r == null) "null" else org.json.JSONObject.quote(r)})", null)
        }

        /** The settings page's "translate any language" switch, shared with the bubble. */
        @JavascriptInterface
        fun setTranslate(on: Boolean) { Prefs.setTranslate(this@MainActivity, on) }

        /** How far the camera cut-out reaches into the top of the screen, in CSS pixels (0 if none). */
        @JavascriptInterface
        fun cutTop(): Float = try {
            if (android.os.Build.VERSION.SDK_INT >= 28) (window.decorView.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0) / resources.displayMetrics.density else 0f
        } catch (_: Exception) { 0f }

        @JavascriptInterface
        fun setImmersive(on: Boolean) {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
                    if (on) { it.hide(android.view.WindowInsets.Type.systemBars()); it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
                    else it.show(android.view.WindowInsets.Type.systemBars())
                } else {
                    window.decorView.systemUiVisibility = if (on) (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) else 0
                }
            }
        }

        /** The app colour the person picked: the phone's top bar follows it. */
        @JavascriptInterface
        fun setAccent(hex: String) {
            try { val c = android.graphics.Color.parseColor(hex); getSharedPreferences("nabistan_ui", MODE_PRIVATE).edit().putInt("accent", c).apply()
                runOnUiThread { try { @Suppress("DEPRECATION") run { window.statusBarColor = c } } catch (_: Exception) {} } } catch (_: Exception) {}
        }

        /** 11.32: the phone's top bar takes a screen's own colour for a while (a chat's bar), with light or dark icons to match. Nothing is saved. */
        @JavascriptInterface
        fun setBar(hex: String) {
            try { val c = android.graphics.Color.parseColor(hex)
                val light = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) > 170
                runOnUiThread { try {
                    @Suppress("DEPRECATION") run { window.statusBarColor = c }
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = light
                } catch (_: Exception) {} } } catch (_: Exception) {}
        }

        // Hand in Hand: the ongoing notification while Silvo is in the background, and soft haptics
        @JavascriptInterface fun bondOn(title: String, start: String) { runOnUiThread { Bond.on(this@MainActivity, title, start.toLongOrNull() ?: System.currentTimeMillis()) } }
        @JavascriptInterface fun bondOff() { runOnUiThread { Bond.off(this@MainActivity) } }
        @JavascriptInterface fun bondVibe(json: String) { Bond.vibe(this@MainActivity, json) }
        @JavascriptInterface fun appVersion(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
        @JavascriptInterface fun shareFile(name: String, mime: String, b64: String, text: String): Boolean {
            return try {
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                val cv = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, safe)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Silvo")
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .apply { if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text) }
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runOnUiThread { startActivity(Intent.createChooser(send, Tr.t(this@MainActivity, "ناردنی ئاماژە بۆ..."))) }
                true
            } catch (e: Exception) { false }
        }
        /* signing in with Google: the phone's own account chooser (Google does not allow it inside a web view);
           the page gets back a one-time token through window.__nabGoogle(token, error) */
        @JavascriptInterface fun googleSignIn(clientId: String) {
            runOnUiThread {
                try {
                    val opt = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder(clientId).build()
                    val req = androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(opt).build()
                    androidx.credentials.CredentialManager.create(this@MainActivity).getCredentialAsync(this@MainActivity, req, null, mainExecutor,
                        object : androidx.credentials.CredentialManagerCallback<androidx.credentials.GetCredentialResponse, androidx.credentials.exceptions.GetCredentialException> {
                            override fun onResult(result: androidx.credentials.GetCredentialResponse) {
                                val c = result.credential
                                val tok = if (c is androidx.credentials.CustomCredential &&
                                    c.type == com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                                    try { com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(c.data).idToken } catch (e: Exception) { null }
                                else null
                                googleJs(tok, if (tok == null) "type" else "")
                            }
                            override fun onError(e: androidx.credentials.exceptions.GetCredentialException) { googleJs(null, e.javaClass.simpleName) }
                        })
                } catch (e: Exception) { googleJs(null, "fail") }
            }
        }
        /* a silent MP4 of the signs (social apps keep a video moving; a GIF often becomes a still picture) */
        @JavascriptInterface fun videoBegin() { synchronized(vidFrames) { vidFrames.clear() } }
        @JavascriptInterface fun videoFrame(b64: String) {
            try { val b = android.util.Base64.decode(b64, android.util.Base64.DEFAULT); synchronized(vidFrames) { vidFrames.add(b) } } catch (e: Exception) {}
        }
        /** makes the video in the background, then opens the share list; the page hears back through window.__nabVid("ok"|"err") */
        @JavascriptInterface fun videoShare(name: String, fps: Int, text: String) {
            val frames = synchronized(vidFrames) { ArrayList(vidFrames).also { vidFrames.clear() } }
            Thread {
                val res = try {
                    if (frames.isEmpty()) throw IllegalStateException("no frames")
                    val tmp = java.io.File(cacheDir, "nabistan-video.mp4"); tmp.delete()
                    VideoMaker.encode(frames, fps.coerceIn(1, 30), tmp)
                    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                    val cv = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, safe)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_MOVIES + "/Silvo")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("no uri")
                    contentResolver.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o) } } ?: throw IllegalStateException("no stream")
                    tmp.delete()
                    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                        .apply { if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text) }
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runOnUiThread { startActivity(Intent.createChooser(send, Tr.t(this@MainActivity, "ناردنی ئاماژە بۆ..."))) }
                    "ok"
                } catch (e: Exception) { android.util.Log.w("Silvo", "video", e); "err" }
                runOnUiThread { web.evaluateJavascript("window.__nabVid&&window.__nabVid(\"$res\")", null) }
            }.start()
        }
        /* the share sheet: one app chosen in Silvo ("" = the phone's own list, "save" = only into the gallery) */
        private val shareApps = listOf(
            "com.instagram.android" to "Instagram", "com.facebook.katana" to "Facebook", "com.snapchat.android" to "Snapchat",
            "com.zhiliaoapp.musically" to "TikTok", "com.ss.android.ugc.trill" to "TikTok", "com.google.android.youtube" to "YouTube",
            "com.whatsapp" to "WhatsApp", "org.telegram.messenger" to "Telegram")
        private fun deliver(uri: Uri, mime: String, text: String, pkg: String) {
            if (pkg == "save") return
            val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .apply { if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text) }
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runOnUiThread {
                val chooser = Intent.createChooser(send, Tr.t(this@MainActivity, "ناردنی ئاماژە بۆ..."))
                if (pkg.isBlank()) { startActivity(chooser); return@runOnUiThread }
                try { startActivity(Intent(send).setPackage(pkg)) } catch (e: Exception) { try { startActivity(chooser) } catch (_: Exception) {} }
            }
        }
        /** the share apps that are on this phone, with their own icons: [{pkg,label,icon}] */
        @JavascriptInterface fun apps(): String {
            val out = org.json.JSONArray(); val seen = HashSet<String>()
            for ((pkg, label) in shareApps) {
                if (label in seen) continue
                try {
                    val d = packageManager.getApplicationIcon(pkg)
                    val bmp = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                    val c = android.graphics.Canvas(bmp); d.setBounds(0, 0, 96, 96); d.draw(c)
                    val bo = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bo)
                    out.put(org.json.JSONObject().put("pkg", pkg).put("label", label)
                        .put("icon", "data:image/png;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)))
                    seen.add(label)
                } catch (_: Exception) {}
            }
            return out.toString()
        }
        @JavascriptInterface fun shareFile2(name: String, mime: String, b64: String, text: String, pkg: String): Boolean {
            return try {
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                val cv = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, safe)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Silvo")
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                deliver(uri, mime, text, pkg)
                true
            } catch (e: Exception) { false }
        }
        /* the share sheet's pictures go into files, not memory, so a long sentence is recorded whole */
        @JavascriptInterface fun videoBegin2() {
            synchronized(vidFiles) { vidFiles.clear(); java.io.File(cacheDir, "vframes").let { it.deleteRecursively(); it.mkdirs() } }
        }
        @JavascriptInterface fun videoFrame2(b64: String): Boolean = try {
            val b = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            synchronized(vidFiles) { val f = java.io.File(java.io.File(cacheDir, "vframes"), "f" + vidFiles.size + ".jpg"); f.writeBytes(b); vidFiles.add(f) }
            true
        } catch (e: Exception) { false }
        @JavascriptInterface fun videoShare2(name: String, fps: Int, text: String, pkg: String) {
            val files = synchronized(vidFiles) { ArrayList(vidFiles).also { vidFiles.clear() } }
            Thread {
                val res = try {
                    if (files.isEmpty()) throw IllegalStateException("no frames")
                    val tmp = java.io.File(cacheDir, "nabistan-video.mp4"); tmp.delete()
                    VideoMaker.encodeFiles(files, fps.coerceIn(1, 30), tmp, 1, 0) { p ->
                        runOnUiThread { web.evaluateJavascript("window.__nabVidP&&window.__nabVidP($p)", null) }
                    }
                    java.io.File(cacheDir, "vframes").deleteRecursively()
                    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                    val cv = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, safe)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_MOVIES + "/Silvo")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("no uri")
                    contentResolver.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o) } } ?: throw IllegalStateException("no stream")
                    tmp.delete()
                    deliver(uri, "video/mp4", text, pkg)
                    if (pkg == "save") "saved" else "ok"
                } catch (e: Exception) { android.util.Log.w("Silvo", "video", e); "err" }
                runOnUiThread { web.evaluateJavascript("window.__nabVid&&window.__nabVid(\"$res\")", null) }
            }.start()
        }
        @JavascriptInterface fun soundLog(): String = SoundLog.json(this@MainActivity)
        @JavascriptInterface fun logSound(id: String, urgent: Boolean) = SoundLog.add(this@MainActivity, id, "phone", urgent)
        @JavascriptInterface fun clearSoundLog() = SoundLog.clear(this@MainActivity)
        @JavascriptInterface fun soundCfg(): String = SoundPrefs.json(this@MainActivity).toString()
        @JavascriptInterface fun setSoundCfg(json: String) = SoundPrefs.save(this@MainActivity, json)
        /** plays one choice so the person feels/hears it before picking: kind = vib | tone | torch */
        @JavascriptInterface fun previewAlert(kind: String, value: String, strength: String, volume: Int) {
            when (kind) {
                "vib" -> Alerts.vibrate(this@MainActivity, value, strength)
                "tone" -> Alerts.tone(this@MainActivity, value, volume / 100f, false)
                "torch" -> Alerts.torch(this@MainActivity, false)
            }
        }
        @JavascriptInterface fun fireAlert(urgent: Boolean) = Alerts.fire(this@MainActivity, urgent)
        @JavascriptInterface fun watchConfig(): String { WatchLink.askCfg(this@MainActivity); return WatchLink.cfg(this@MainActivity) }
        @JavascriptInterface fun setWatchConfig(json: String) = WatchLink.setCfg(this@MainActivity, json)
        @JavascriptInterface fun watchSync() = WatchLink.askLog(this@MainActivity)
        @JavascriptInterface fun watchLive(on: Boolean) = WatchLink.live(this@MainActivity, on)
        @JavascriptInterface fun watchPreview(kind: String, value: String) = WatchLink.preview(this@MainActivity, kind, value)
        @JavascriptInterface fun watchCmd(what: String) = WatchLink.command(this@MainActivity, what)
        @JavascriptInterface fun unlinkWatch() { WatchLink.unlink(this@MainActivity); watchCfg("{}") }
        @JavascriptInterface fun pairWatch(code: String) {
            WatchLink.onPair = { ok, msg -> runOnUiThread { web.evaluateJavascript("window.NabWatch&&NabWatch.paired($ok," + org.json.JSONObject.quote(if (ok) msg else Tr.t(this@MainActivity, msg)) + ")", null) } }
            WatchLink.pair(this@MainActivity, code.trim())
        }
        @JavascriptInterface fun watchListening(): Boolean = WatchLink.watchListening(this@MainActivity)
        @JavascriptInterface fun watchHistory(): String = WatchLink.history(this@MainActivity)
        @JavascriptInterface fun watchLinked(): String = if (WatchLink.linked(this@MainActivity)) WatchLink.name(this@MainActivity).ifEmpty { "⌚" } else ""

        @JavascriptInterface
        fun checkUpdate() { runOnUiThread { Updater.check(this@MainActivity, false) } }

        @JavascriptInterface
        fun openBrowser(url: String) { startActivity(Intent(this@MainActivity, BrowserActivity::class.java).putExtra("url", url)) }

        /** Soft, controller-like haptics: tick (scroll/step), soft (select), confirm (enter), heavy (alert). */
        @JavascriptInterface
        fun haptic(kind: String) {
            try {
                val vib: android.os.Vibrator? = if (android.os.Build.VERSION.SDK_INT >= 31)
                    (getSystemService(android.os.VibratorManager::class.java))?.defaultVibrator
                else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator)
                if (vib == null || !vib.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    val P = android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    val T = android.os.VibrationEffect.Composition.PRIMITIVE_TICK
                    val C = android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
                    val R = android.os.VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
                    val wanted = when (kind) { "tick" -> intArrayOf(P); "soft" -> intArrayOf(T); "confirm" -> intArrayOf(R, C); else -> intArrayOf(C) }
                    if (vib.areAllPrimitivesSupported(*wanted)) {
                        val c = android.os.VibrationEffect.startComposition()
                        when (kind) {
                            "tick" -> c.addPrimitive(P, 0.55f)
                            "soft" -> c.addPrimitive(T, 0.7f)
                            "confirm" -> { c.addPrimitive(R, 0.45f); c.addPrimitive(C, 0.8f, 40) }
                            else -> c.addPrimitive(C, 1f)
                        }
                        vib.vibrate(c.compose()); return
                    }
                }
                val fx = when (kind) {
                    "tick" -> android.os.VibrationEffect.createOneShot(8, 50)
                    "soft" -> android.os.VibrationEffect.createOneShot(14, 90)
                    "confirm" -> android.os.VibrationEffect.createWaveform(longArrayOf(0, 18, 60, 30), intArrayOf(0, 70, 0, 150), -1)
                    else -> android.os.VibrationEffect.createOneShot(40, 200)
                }
                vib.vibrate(fx)
            } catch (e: Exception) {}
        }

        @JavascriptInterface
        fun setUiLang(l: String) { Prefs.setUiLang(this@MainActivity, l); BubbleService.live?.restyle() }

        @JavascriptInterface
        fun sttStop() {
            sttListener?.stop(); sttListener = null
            sttRealtime?.stop(); sttRealtime = null
            sttJs("idle")
        }

        /** Saves a sign-language pack (JSON text) to the phone's Downloads folder, so it can be sent to others. */
        @JavascriptInterface
        fun saveFile(name: String, text: String): Boolean {
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifEmpty { "nabistan.json" }
            return try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                runOnUiThread { android.widget.Toast.makeText(this@MainActivity, Tr.t(this@MainActivity, "لە Downloads پاشەکەوت کرا: $safe"), android.widget.Toast.LENGTH_LONG).show() }
                true
            } catch (e: Exception) {
                runOnUiThread { android.widget.Toast.makeText(this@MainActivity, Tr.t(this@MainActivity, "پاشەکەوت نەکرا"), android.widget.Toast.LENGTH_SHORT).show() }
                false
            }
        }

        /** Saves a photo from a chat into the phone's gallery (Pictures/Silvo). The page offers it only when the sender allows it. */
        @JavascriptInterface
        fun savePhoto(url: String): Boolean {
            if (!Regex("^https://[A-Za-z0-9.-]+\\.b-cdn\\.net/[A-Za-z0-9_./-]+\\.(jpg|jpeg|png|webp)$").matches(url)) return false
            Thread {
                val ok = try {
                    val con = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    con.connectTimeout = 8000; con.readTimeout = 15000
                    val bytes = con.inputStream.use { it.readBytes() }; con.disconnect()
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "Silvo_" + System.currentTimeMillis() + ".jpg")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Silvo")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri == null) false else { contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; true }
                } catch (_: Exception) { false }
                runOnUiThread { android.widget.Toast.makeText(this@MainActivity, Tr.t(this@MainActivity, if (ok) "لە گەلەری هەڵگیرا" else "پاشەکەوت نەکرا"), android.widget.Toast.LENGTH_SHORT).show() }
            }.start()
            return true
        }
    }

    companion object { @Volatile var live: MainActivity? = null }
    private var visibleNow = false
    fun isVisibleNow() = visibleNow
    /** a sound the linked watch heard: the page shows it */
    fun watchSound(json: String) {
        runOnUiThread { try { web.evaluateJavascript("window.NabWatch&&NabWatch.heard($json)", null) } catch (_: Exception) {} }
    }

    fun watchEval(js: String) {
        runOnUiThread { try { web.evaluateJavascript("window.NabWatch&&($js)", null) } catch (_: Exception) {} }
    }

    fun watchCfg(json: String) {
        runOnUiThread { try { web.evaluateJavascript("window.NabWatch&&NabWatch.cfg(" + org.json.JSONObject.quote(json) + ")", null) } catch (_: Exception) {} }
    }

    fun watchListening(on: Boolean) {
        runOnUiThread { try { web.evaluateJavascript("window.NabWatch&&NabWatch.listening($on)", null) } catch (_: Exception) {} }
    }

    override fun onResume() { super.onResume(); live = this; visibleNow = true }

    // Android 14+: the app is told when someone takes a screenshot; the page decides who is told (a story's owner, a disappearing chat)
    private var shotCb: Activity.ScreenCaptureCallback? = null
    override fun onStart() {
        super.onStart()
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            try {
                val cb = Activity.ScreenCaptureCallback { runOnUiThread { try { web.evaluateJavascript("window.__nabShot&&window.__nabShot()", null) } catch (_: Exception) {} } }
                registerScreenCaptureCallback(mainExecutor, cb); shotCb = cb
            } catch (_: Exception) {}
        }
    }
    override fun onStop() {
        if (android.os.Build.VERSION.SDK_INT >= 34) { shotCb?.let { try { unregisterScreenCaptureCallback(it) } catch (_: Exception) {} }; shotCb = null }
        super.onStop()
    }

    override fun onPause() {
        visibleNow = false
        super.onPause()
        if (sttListener != null) { sttListener?.stop(); sttListener = null; sttRealtime?.stop(); sttRealtime = null; sttJs("idle") }
    }

    override fun onDestroy() {
        if (live === this) live = null
        sttListener?.stop(); sttListener = null
        sttRealtime?.stop(); sttRealtime = null
        sttPool.shutdownNow()
        web.destroy()
        super.onDestroy()
    }
}
