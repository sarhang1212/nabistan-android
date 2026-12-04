package app.nabistan.bubble

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("nabistan", Context.MODE_PRIVATE)
    fun key(c: Context): String = p(c).getString("apiKey", "") ?: ""
    fun setKey(c: Context, v: String) = p(c).edit().putString("apiKey", v.trim()).apply()
    fun source(c: Context): String = p(c).getString("source", "apps") ?: "apps"
    fun setSource(c: Context, v: String) = p(c).edit().putString("source", v).apply()
    fun character(c: Context): String = p(c).getString("character", "f") ?: "f"
    fun setCharacter(c: Context, v: String) = p(c).edit().putString("character", v).apply()
    fun voices(c: Context): Boolean = p(c).getBoolean("voices", true)
    fun setVoices(c: Context, v: Boolean) = p(c).edit().putBoolean("voices", v).apply()
    fun sounds(c: Context): Boolean = p(c).getBoolean("sounds", true)
    fun setSounds(c: Context, v: Boolean) = p(c).edit().putBoolean("sounds", v).apply()
    /** How solid the bubble's background is, 15..100 (lower = more see-through, like glass). */
    fun glass(c: Context): Int = p(c).getInt("glass", 100)
    fun setGlass(c: Context, v: Int) = p(c).edit().putInt("glass", v.coerceIn(15, 100)).apply()
    /** Nabistan browser: when the avatar falls behind the video: pause (slow, then pause), slow, off. */
    fun browserSync(c: Context): String = p(c).getString("browserSync", "pause") ?: "pause"
    fun setBrowserSync(c: Context, v: String) = p(c).edit().putString("browserSync", v).apply()
    /** Nabistan browser: block ads from known ad companies. */
    fun adBlock(c: Context): Boolean = p(c).getBoolean("adBlock", true)
    fun setAdBlock(c: Context, v: Boolean) = p(c).edit().putBoolean("adBlock", v).apply()
    /** The app's language: ckb (Kurdish), en, ar. */
    fun uiLang(c: Context): String = p(c).getString("uiLang", "ckb") ?: "ckb"
    fun setUiLang(c: Context, v: String) = p(c).edit().putString("uiLang", v).apply()
    /** Background colour of the bubble (#RRGGBB). */
    /** The app colour picked in the app (default violet), and shades of it. */
    fun accent(c: Context): Int = c.getSharedPreferences("nabistan_ui", Context.MODE_PRIVATE).getInt("accent", 0xFF4B3BD6.toInt())
    fun shade(col: Int, f: Float): Int {
        val r = ((col shr 16) and 255) * f; val g = ((col shr 8) and 255) * f; val b = (col and 255) * f
        fun cl(x: Float) = x.coerceIn(0f, 255f).toInt()
        return (0xFF shl 24) or (cl(r) shl 16) or (cl(g) shl 8) or cl(b)
    }
    fun tint(col: Int, f: Float): Int {   // towards white
        fun m(x: Int) = (x + (255 - x) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (m((col shr 16) and 255) shl 16) or (m((col shr 8) and 255) shl 8) or m(col and 255)
    }
    val BUBBLE_COLORS = listOf("#4B3BD6", "#14706F", "#1F4E8C", "#5B3A9E", "#A23A6E", "#B8452E", "#C98A1A", "#2E7D3A", "#2B2F36", "#000000", "#7A8A99")
    fun bubbleColor(c: Context): String = p(c).getString("bubbleColor", "#4B3BD6") ?: "#4B3BD6"
    fun setBubbleColor(c: Context, v: String) = p(c).edit().putString("bubbleColor", v).apply()
    /** Width of the floating bubble in dp (height follows at 3:4). */
    fun bubbleW(c: Context): Float = p(c).getFloat("bubbleW", 180f)
    fun setBubbleW(c: Context, v: Float) = p(c).edit().putFloat("bubbleW", v).apply()
    /** "tiny" = slim pill, "small" = pill, "normal" = full card */
    fun alertSize(c: Context): String = p(c).getString("alertSize2", "tiny") ?: "tiny"
    fun setAlertSize(c: Context, v: String) = p(c).edit().putString("alertSize2", v).apply()
    /** which groups of outside sounds are shown */
    val GROUPS = listOf("weapons", "emergency", "house", "home", "animals", "nature", "music")
    /** important sounds also sent as a notification, so a band or smartwatch shows and vibrates it: "all", "urgent", "off" */
    fun watch(c: Context): String = p(c).getString("watch", "urgent") ?: "urgent"
    fun setWatch(c: Context, v: String) = p(c).edit().putString("watch", v).apply()
    fun groupOn(c: Context, g: String): Boolean = p(c).getBoolean("grp_$g", true)
    fun setGroup(c: Context, g: String, on: Boolean) = p(c).edit().putBoolean("grp_$g", on).apply()
    /** people talking around: "auto" = follow them by itself, "ask" = ask once + small sign, "chip" = small sign only, "off" */
    fun people(c: Context): String = p(c).getString("people2", "auto") ?: "auto"
    fun setPeople(c: Context, v: String) = p(c).edit().putString("people2", v).apply()
    /** what happens to the phone's own video while the avatar listens around: "duck" (quieter), "pause", "none" */
    fun videoAround(c: Context): String = p(c).getString("videoAround", "duck") ?: "duck"
    fun setVideoAround(c: Context, v: String) = p(c).edit().putString("videoAround", v).apply()
    /** mute the phone's speaker while the bubble shows the videos as signs (the sound is still captured) */
    fun silentSpeaker(c: Context): Boolean = p(c).getBoolean("silentSpeaker", true)
    fun setSilentSpeaker(c: Context, v: Boolean) = p(c).edit().putBoolean("silentSpeaker", v).apply()
    /** Claude (Anthropic) key, used to correct what speech recognition heard */
    fun aiKey(c: Context): String = p(c).getString("aiKey", "") ?: ""
    fun setAiKey(c: Context, v: String) = p(c).edit().putString("aiKey", v.trim()).apply()
    fun aiFix(c: Context): Boolean = p(c).getBoolean("aiFix", true)
    fun setAiFix(c: Context, v: Boolean) = p(c).edit().putBoolean("aiFix", v).apply()
    /** how fast the avatar signs in the bubble: 1, 1.6, 2.3 or 3 */
    fun signSpeed(c: Context): String = p(c).getString("signSpeed", "1.6") ?: "1.6"
    fun setSignSpeed(c: Context, v: String) = p(c).edit().putString("signSpeed", v).apply()
    /** any spoken or written language is turned into Kurdish (and then into signs) by the AI */
    fun translate(c: Context): Boolean = p(c).getBoolean("translate", true)
    fun setTranslate(c: Context, v: Boolean) = p(c).edit().putBoolean("translate", v).apply()
    /** fast mode: words are streamed while spoken (Scribe Realtime); off = careful mode with an avatar per voice */
    fun fast(c: Context): Boolean = p(c).getBoolean("fast", true)
    fun setFast(c: Context, v: Boolean) = p(c).edit().putBoolean("fast", v).apply()
    fun language(c: Context): String = p(c).getString("language", "ckb") ?: "ckb"
    fun setLanguage(c: Context, v: String) = p(c).edit().putString("language", v).apply()
}
