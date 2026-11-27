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
    /** Width of the floating bubble in dp (height follows at 3:4). */
    fun bubbleW(c: Context): Float = p(c).getFloat("bubbleW", 180f)
    fun setBubbleW(c: Context, v: Float) = p(c).edit().putFloat("bubbleW", v).apply()
    fun language(c: Context): String = p(c).getString("language", "ckb") ?: "ckb"
    fun setLanguage(c: Context, v: String) = p(c).edit().putString("language", v).apply()
}
