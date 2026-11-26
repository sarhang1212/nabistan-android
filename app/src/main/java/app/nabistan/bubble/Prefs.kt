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
    fun language(c: Context): String = p(c).getString("language", "ckb") ?: "ckb"
    fun setLanguage(c: Context, v: String) = p(c).edit().putString("language", v).apply()
}
