package app.nabistan.bubble

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class SetupActivity : Activity() {
    private val reqProjection = 41
    private val reqPerms = 42
    private lateinit var overlayState: TextView
    private lateinit var micState: TextView
    private lateinit var keyState: TextView
    private lateinit var startBtn: Button
    private var dp = 1f

    override fun onPause() {
        super.onPause()
        try { android.app.backup.BackupManager(this).dataChanged() } catch (_: Exception) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dp = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(px(18), px(22), px(18), px(30))
        }
        col.addView(text("نابیستان", 28f, bold = true, color = String.format("#%06X", 0xFFFFFF and Prefs.accent(this))))
        col.addView(text("بڵقی ئاماژە: قسەی ناو ڤیدیۆ و ئەپەکان، ئەڤاتارەکە بە زمانی ئاماژە لە بڵقێکی سەر شاشەکە پیشانی دەدات.", 15f, color = "#6A6885").apply { setPadding(0, px(4), 0, px(14)) })

        // 1. overlay
        val c1 = card(col, "١. دەرکەوتن لە سەرووی ئەپەکان", "بۆ ئەوەی بڵقەکە لەسەر هەموو ئەپەکان دەربکەوێت.")
        overlayState = text("", 14f, bold = true); c1.addView(overlayState)
        c1.addView(button("ڕێگەپێدان", false) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        // 2. microphone + notifications
        val c2 = card(col, "٢. مایکرۆفۆن و ئاگادارکردنەوە", "ئەندرۆید بۆ گرتنی دەنگی ئەپەکانیش ئەم مۆڵەتە دەپرسێت.")
        micState = text("", 14f, bold = true); c2.addView(micState)
        c2.addView(button("ڕێگەپێدان", false) {
            val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(list.toTypedArray(), reqPerms)
        })

        // 3. key
        val c3 = card(col, "٣. کلیلی ElevenLabs", "بۆ کردنی قسەی کوردی بە نووسین. لە elevenlabs.io هەژمار دروست بکە، پاشان لە Developers ← API Keys کلیلێک دروست بکە و لێرە دایبنێ.")
        keyState = text("", 14f, bold = true); c3.addView(keyState)
        val keyIn = EditText(this).apply {
            hint = "کلیلەکە لێرە دابنێ"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Prefs.key(this@SetupActivity))
            textDirection = View.TEXT_DIRECTION_LTR
        }
        c3.addView(keyIn)
        c3.addView(button("پاشەکەوتکردن", false) {
            Prefs.setKey(this, keyIn.text.toString().trim()); refresh()
            Toast.makeText(this, Tr.t(this, "پاشەکەوت کرا"), Toast.LENGTH_SHORT).show()
        })

        // AI correction (optional)
        val cAi = card(col, "زیرەکی دەستکرد (Claude)", "قسەکان دوای ناسینەوە ڕاست دەکاتەوە: وشەی هەڵە یان پچڕاو دەکاتە ڕستەیەکی دروست. لە console.anthropic.com هەژمار دروست بکە، لە API Keys کلیلێک دروست بکە و لێرە دایبنێ.")
        val aiIn = EditText(this).apply {
            hint = "کلیلی Claude لێرە دابنێ"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Prefs.aiKey(this@SetupActivity))
            textDirection = View.TEXT_DIRECTION_LTR
        }
        cAi.addView(aiIn)
        cAi.addView(button("پاشەکەوتکردن", false) {
            Prefs.setAiKey(this, aiIn.text.toString().trim())
            Toast.makeText(this, Tr.t(this, "پاشەکەوت کرا"), Toast.LENGTH_SHORT).show()
        })
        cAi.addView(radios(listOf("on" to "قسەکان ڕاست بکەرەوە", "off" to "وەک خۆی پیشانی بدە"), if (Prefs.aiFix(this)) "on" else "off") { Prefs.setAiFix(this, it == "on") })

        // 4. options
        val c4 = card(col, "٤. ڕێکخستن", null)
        c4.addView(text("گوێ لە چی بگرێت؟", 15f, bold = true))
        c4.addView(radios(listOf("apps" to "دەنگی ڤیدیۆ و ئەپەکان", "mic" to "مایکرۆفۆن (کەسێک لە نزیکت)"), Prefs.source(this)) { Prefs.setSource(this, it) })
        c4.addView(text("ئەڤاتار", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(radios(listOf("f" to "کچ", "m" to "کوڕ"), Prefs.character(this)) { Prefs.setCharacter(this, it) })
        c4.addView(text("ئەڤاتار بە پێی دەنگ", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("ئەگەر چەند کەسێک قسە بکەن، هەر دەنگێک ئەڤاتاری خۆی دەبێت.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("on" to "بەڵێ، هەر دەنگێک ئەڤاتاری خۆی", "off" to "نەخێر، هەمیشە هەمان ئەڤاتار"), if (Prefs.voices(this)) "on" else "off") { Prefs.setVoices(this, it == "on") })
        c4.addView(text("دەنگەکانی دەوروبەر", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("لە ڕێگەی مایکرۆفۆنەوە: سایرێن، تەقە، هۆڕن، سەگ، پشیلە، مۆسیقا...", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("on" to "بەڵێ، ئاگادارم بکەرەوە", "off" to "نەخێر"), if (Prefs.sounds(this)) "on" else "off") { Prefs.setSounds(this, it == "on") })
        c4.addView(text("خێرایی ئاماژەکردن", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("ئەگەر قسەکان زۆر بن، ئەڤاتارەکە خۆی لەمەش خێراتر دەکات تا دوا نەکەوێت.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("1" to "ئاسایی", "1.6" to "خێرا", "2.3" to "زۆر خێرا", "3" to "خێراترین"), Prefs.signSpeed(this)) { Prefs.setSignSpeed(this, it) })
        c4.addView(text("قەبارەی ئاگادارکردنەوەکان", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(radios(listOf("tiny" to "زۆر بچووک", "small" to "بچووک", "normal" to "گەورە"), Prefs.alertSize(this)) { Prefs.setAlertSize(this, it) })
        c4.addView(text("کام دەنگانە پیشان بدرێن؟", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        // the same groups as the app's sound settings; each type inside a group is chosen there
        for (g in SoundCat.cats) c4.addView(CheckBox(this).apply {
            val ids = SoundCat.types.filter { it.cat == g.id }.map { it.id }
            text = g.em + "  " + Tr.t(this@SetupActivity, g.ku)
            textSize = 14f
            isChecked = ids.any { SoundPrefs.isOn(this@SetupActivity, it) }
            setOnCheckedChangeListener { _, on -> SoundPrefs.setMany(this@SetupActivity, ids, on) }
        })
        c4.addView(button(Tr.t(this, "هەموو دەنگەکان و شێوازی ئاگادارکردنەوە"), false) {
            startActivity(android.content.Intent(this, MainActivity::class.java).putExtra("hash", "set-sound").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        // Wear OS watch with the Nabistan watch app: link with the code it shows
        c4.addView(text("کاتژمێری Wear OS ـی نابیستان", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        val wState = text("", 13f, color = "#6A6885")
        c4.addView(wState)
        val wBtn = button("", false) {}
        fun paintW() {
            if (WatchLink.linked(this)) { wState.text = Tr.t(this, "بەستراوە بە") + " " + WatchLink.name(this) + " ✓"; wBtn.text = Tr.t(this, "پچڕاندن") }
            else { wState.text = Tr.t(this, "لە ئەپی کاتژمێرەکە «بەستنەوە بە مۆبایل» دابگرە، کۆدێکی ٤ ژمارەیی دەردەکەوێت. لێرە بینووسە."); wBtn.text = Tr.t(this, "بەستنەوە بە کۆد") }
        }
        wBtn.setOnClickListener {
            if (WatchLink.linked(this)) { WatchLink.unlink(this); paintW(); return@setOnClickListener }
            val input = android.widget.EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; hint = "0000"; textSize = 26f; gravity = android.view.Gravity.CENTER
                filters = arrayOf(android.text.InputFilter.LengthFilter(4)) }
            android.app.AlertDialog.Builder(this).setTitle(Tr.t(this, "کۆدی سەر کاتژمێرەکە"))
                .setView(input).setPositiveButton(Tr.t(this, "بەستنەوە")) { _, _ ->
                    WatchLink.onPair = { ok, msg -> runOnUiThread { android.widget.Toast.makeText(this, if (ok) "⌚ " + Tr.t(this, "بەسترا!") + " " + msg else Tr.t(this, msg), android.widget.Toast.LENGTH_LONG).show(); paintW() } }
                    WatchLink.pair(this, input.text.toString().trim())
                }.setNegativeButton(Tr.t(this, "پاشگەزبوونەوە"), null).show()
        }
        paintW(); c4.addView(wBtn)
        c4.addView(text("باند و کاتژمێری زیرەک ⌚", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("دەنگە گرنگەکان وەک ئاگادارکردنەوە دەنێردرێن، بۆیە لەسەر باند یان کاتژمێرەکەت دەردەکەون و دەلەرزێت. لە ئەپی باندەکەت (Mi Fitness، Zepp، Galaxy Wearable، Huawei Health...) ئاگادارکردنەوەی «نابیستان» چالاک بکە.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("urgent" to "تەنها مەترسییەکان (سایرێن، ئاگر، تەقە، هاوار، منداڵ...)", "all" to "مەترسی + ماڵ (زەنگی دەرگا، لێدان، تەلەفۆن، کەتڵی...)", "off" to "نەخێر"), Prefs.watch(this)) { Prefs.setWatch(this, it) })
        c4.addView(text("قسەکەری دەوروبەر", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("نیشانەیەکی بچووک لە تەنیشت بڵقەکە کە چەند کەس قسە دەکەن (تا ٤).", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("auto" to "خۆکار: کە کەسێک لە نزیکت قسە بکات، ئەڤاتار گوێی لێ دەگرێت", "ask" to "یەکجار بپرسە + نیشانەی بچووک", "chip" to "تەنها نیشانەی بچووک", "off" to "هیچ"), Prefs.people(this)) { Prefs.setPeople(this, it) })
        c4.addView(text("بڵندگۆی مۆبایل", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("ڤیدیۆکان هەر دەکرێنە ئاماژە، بەڵام دەنگیان لە بڵندگۆوە نایەت، بۆیە مایکرۆفۆن تەنها دەنگی دەرەوە دەبیستێت.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("on" to "کپی بکە کاتێک بڵقەکە کار دەکات", "off" to "کپی مەکە"), if (Prefs.silentSpeaker(this)) "on" else "off") { Prefs.setSilentSpeaker(this, it == "on") })
        c4.addView(text("ڤیدیۆ لە کاتی گوێگرتن لە چواردەور", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("بۆ ئەوەی دەنگی کەسی نزیکت ڕوون بگیرێت.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("duck" to "دەنگی ڤیدیۆکە نزم بکەرەوە", "pause" to "ڤیدیۆکە ڕابگرە", "none" to "دەستی لێ مەدە"), Prefs.videoAround(this)) { Prefs.setVideoAround(this, it) })
        c4.addView(text("ڕوونیی بڵق", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        val glassVal = text("", 13f, color = "#6A6885")
        fun glassLabel(v: Int) { glassVal.text = Tr.t(this, if (v >= 100) "تەواو ڕەنگدار" else "%d٪ ڕەنگدار، شاشەکە لە پشتییەوە دیارە").replace("%d", v.toString()) }
        glassLabel(Prefs.glass(this))
        c4.addView(glassVal)
        c4.addView(SeekBar(this).apply {
            max = 85
            progress = Prefs.glass(this@SetupActivity) - 15
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { glassLabel(p + 15); if (fromUser) { Prefs.setGlass(this@SetupActivity, p + 15); BubbleService.live?.restyle() } }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        })
        c4.addView(text("ڕەنگی بڵق", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("ڕەنگێک هەڵبژێرە، یان خۆت ڕەنگێک دروست بکە. (پەنجە ڕاگرتن لەسەر دوگمەی ◐ لە بڵقەکەدا ڕەنگ دەگۆڕێت.)", 13f, color = "#6A6885"))
        val sw = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6), 0, px(4)) }
        val swRow = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sw) }
        c4.addView(swRow)
        val dots = mutableListOf<Pair<View, String>>()
        fun paintDots() {
            val cur = Prefs.bubbleColor(this)
            for ((v, h) in dots) v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.parseColor(h))
                setStroke(px(if (h.equals(cur, true)) 3 else 1), Color.parseColor(if (h.equals(cur, true)) "#FF8A5B" else "#33000000"))
            }
        }
        // custom colour: colour wheel position (hue) and lightness
        val hsv = FloatArray(3).also { Color.colorToHSV(Color.parseColor(Prefs.bubbleColor(this)), it) }
        val preview = View(this)
        val hueBar = SeekBar(this).apply { max = 360; progress = hsv[0].toInt() }
        val litBar = SeekBar(this).apply { max = 100; progress = (hsv[2] * 100).toInt() }
        fun custom() {
            val col = Color.HSVToColor(floatArrayOf(hueBar.progress.toFloat(), 0.72f, (litBar.progress / 100f).coerceIn(0.08f, 1f)))
            val h = String.format("#%06X", 0xFFFFFF and col)
            Prefs.setBubbleColor(this, h)
            preview.background = GradientDrawable().apply { cornerRadius = px(10).toFloat(); setColor(col) }
            paintDots(); BubbleService.live?.restyle()
        }
        for (h in Prefs.BUBBLE_COLORS) {
            val v = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(px(34), px(34)).apply { marginEnd = px(8) }
                contentDescription = h
                setOnClickListener {
                    Prefs.setBubbleColor(this@SetupActivity, h)
                    val t = FloatArray(3); Color.colorToHSV(Color.parseColor(h), t)
                    hueBar.progress = t[0].toInt(); litBar.progress = (t[2] * 100).toInt()
                    preview.background = GradientDrawable().apply { cornerRadius = px(10).toFloat(); setColor(Color.parseColor(h)) }
                    paintDots(); BubbleService.live?.restyle()
                }
            }
            dots.add(v to h); sw.addView(v)
        }
        paintDots()
        c4.addView(text("ڕەنگی خۆت", 13f, bold = true).apply { setPadding(0, px(6), 0, 0) })
        preview.background = GradientDrawable().apply { cornerRadius = px(10).toFloat(); setColor(Color.parseColor(Prefs.bubbleColor(this@SetupActivity))) }
        c4.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(22)).apply { topMargin = px(4) })
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) custom() }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        }
        hueBar.setOnSeekBarChangeListener(listener); litBar.setOnSeekBarChangeListener(listener)
        hueBar.progressDrawable = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF00FFFF.toInt(), 0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFFFF0000.toInt())).apply { cornerRadius = px(6).toFloat(); setSize(1, px(10)) }
        c4.addView(text("ڕەنگ", 12f, color = "#6A6885")); c4.addView(hueBar)
        c4.addView(text("تاریک ← ← ڕووناک", 12f, color = "#6A6885")); c4.addView(litBar)
        c4.addView(text("قەبارەی بڵق", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        val sizeVal = text("", 13f, color = "#6A6885")
        fun sizeLabel(w: Float) { sizeVal.text = Tr.t(this, if (w <= 110f) "زۆر بچووک" else if (w <= 150f) "بچووک" else if (w <= 220f) "مامناوەند" else "گەورە") }
        sizeLabel(Prefs.bubbleW(this)); c4.addView(sizeVal)
        c4.addView(SeekBar(this).apply {
            max = 224; progress = (Prefs.bubbleW(this@SetupActivity) - 96f).toInt().coerceIn(0, 224)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    sizeLabel(96f + p)
                    if (fromUser) { Prefs.setBubbleW(this@SetupActivity, 96f + p); BubbleService.live?.restyle() }
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        })
        c4.addView(text("خێرایی وەرگێڕان", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(text("خێرا: وشەکان لە کاتی قسەکردندا دەنێردرێن و ڕستە یەکسەر دەگەڕێتەوە. ورد: هەر دەنگێک ئەڤاتاری خۆی هەیە، بەڵام خاوترە.", 13f, color = "#6A6885"))
        c4.addView(radios(listOf("fast" to "خێرا (ڕاستەوخۆ)", "careful" to "ورد (ئەڤاتار بە پێی دەنگ)"), if (Prefs.fast(this)) "fast" else "careful") { Prefs.setFast(this, it == "fast") })
        c4.addView(text("زمانی قسەکان", 15f, bold = true).apply { setPadding(0, px(10), 0, 0) })
        c4.addView(radios(listOf("ckb" to "کوردی (سۆرانی)", "auto" to "خۆکار (هەر زمانێک)"), Prefs.language(this)) { Prefs.setLanguage(this, it) })

        startBtn = button("دەستپێکردنی بڵق", true) { if (BubbleService.running) stopBubble() else startBubble() }
        col.addView(startBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(56)).apply { topMargin = px(18) })
        col.addView(button("تاقیکردنەوەی بڵق (بەبێ دەنگ)", false) { startTest() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(48)).apply { topMargin = px(8) })
        col.addView(text("تێبینی: هەندێک ئەپ ڕێگە بە گرتنی دەنگەکەیان نادەن. ئەگەر بڵقەکە هیچ نەبیست، «مایکرۆفۆن» هەڵبژێرە. ElevenLabs بەپێی کاتی دەنگەکە پارە وەردەگرێت.", 13f, color = "#6A6885").apply { setPadding(0, px(14), 0, 0) })

        setContentView(ScrollView(this).apply { addView(col) })
        Tr.apply(this, window.decorView)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val ok = "#137A4B"; val no = "#D2452A"
        val ov = Settings.canDrawOverlays(this)
        overlayState.text = if (ov) "✓ ڕێگە دراوە" else "✗ هێشتا ڕێگە نەدراوە"
        overlayState.setTextColor(Color.parseColor(if (ov) ok else no))
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        micState.text = if (mic) "✓ ڕێگە دراوە" else "✗ هێشتا ڕێگە نەدراوە"
        micState.setTextColor(Color.parseColor(if (mic) ok else no))
        val key = Prefs.key(this).isNotBlank()
        keyState.text = if (key) "✓ کلیل دانراوە" else "✗ کلیل دانەنراوە"
        keyState.setTextColor(Color.parseColor(if (key) ok else no))
        startBtn.text = if (BubbleService.running) "ڕاگرتنی بڵق" else "دەستپێکردنی بڵق"
        Tr.apply(this, window.decorView)
    }

    private fun startBubble() {
        if (!Settings.canDrawOverlays(this)) { toast("سەرەتا هەنگاوی ١ تەواو بکە"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { toast("سەرەتا هەنگاوی ٢ تەواو بکە"); return }
        if (Prefs.key(this).isBlank()) { toast("سەرەتا کلیلی ElevenLabs دابنێ"); return }
        if (Prefs.source(this) == "apps") {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), reqProjection)
        } else {
            startForegroundService(Intent(this, BubbleService::class.java).putExtra(BubbleService.EXTRA_SOURCE, "mic"))
            afterStart()
        }
    }

    private fun startTest() {
        if (!Settings.canDrawOverlays(this)) { toast("سەرەتا هەنگاوی ١ تەواو بکە"); return }
        startService(Intent(this, BubbleService::class.java).putExtra(BubbleService.EXTRA_SOURCE, "test"))
        afterStart()
    }

    private fun stopBubble() {
        stopService(Intent(this, BubbleService::class.java))
        startBtn.postDelayed({ refresh() }, 300)
    }

    private fun afterStart() {
        startBtn.postDelayed({ refresh() }, 600)
        moveTaskToBack(true)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqProjection) return
        if (resultCode != RESULT_OK || data == null) { toast("بێ ئەم ڕێگەیە دەنگی ئەپەکان ناگیرێت"); return }
        startForegroundService(Intent(this, BubbleService::class.java)
            .putExtra(BubbleService.EXTRA_SOURCE, "apps")
            .putExtra(BubbleService.EXTRA_CODE, resultCode)
            .putExtra(BubbleService.EXTRA_DATA, data))
        afterStart()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    /* ---------- small UI helpers ---------- */
    private fun px(v: Int) = (v * dp).toInt()
    private fun toast(m: String) = Toast.makeText(this, Tr.t(this, m), Toast.LENGTH_LONG).show()

    private fun text(s: String, size: Float, bold: Boolean = false, color: String = "#17153A") = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        textDirection = View.TEXT_DIRECTION_RTL
        setLineSpacing(0f, 1.15f)
    }

    private fun card(parent: LinearLayout, title: String, sub: String?): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(14), px(16), px(14))
            background = GradientDrawable().apply { cornerRadius = 18 * dp; setColor(Color.WHITE); setStroke(px(1), Color.parseColor("#E3E0F5")) }
        }
        c.addView(text(title, 17f, bold = true))
        if (sub != null) c.addView(text(sub, 13.5f, color = "#6A6885").apply { setPadding(0, px(2), 0, px(8)) })
        parent.addView(c, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12) })
        return c
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = if (primary) 17f else 15f
        setTextColor(if (primary) Color.WHITE else Prefs.accent(context))
        background = GradientDrawable().apply {
            cornerRadius = 99 * dp
            setColor(if (primary) Prefs.accent(context) else Prefs.tint(Prefs.accent(context), 0.88f))
        }
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun radios(items: List<Pair<String, String>>, current: String, onPick: (String) -> Unit): RadioGroup {
        val g = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        for ((v, label) in items) {
            val rb = RadioButton(this).apply { text = label; textSize = 15f; id = View.generateViewId(); isChecked = v == current }
            rb.setOnCheckedChangeListener { _, checked -> if (checked) onPick(v) }
            g.addView(rb)
        }
        return g
    }
}
