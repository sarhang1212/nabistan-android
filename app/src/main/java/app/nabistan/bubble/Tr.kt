package app.nabistan.bubble

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.json.JSONObject

/**
 * The app's language: Kurdish (Sorani, the language everything is written in), English or Arabic.
 * The translations are the same file the web part uses (assets/web/i18n.json): Kurdish text → [English, Arabic].
 */
object Tr {
    @Volatile private var dict: Map<String, Array<String>>? = null
    @Volatile private var re: Regex? = null

    fun lang(c: Context): String = Prefs.uiLang(c)

    private fun load(c: Context): Map<String, Array<String>> {
        dict?.let { return it }
        val m = HashMap<String, Array<String>>()
        try {
            val j = JSONObject(c.assets.open("web/i18n.json").bufferedReader().use { it.readText() })
            for (k in j.keys()) { val a = j.getJSONArray(k); m[k] = arrayOf(a.getString(0), a.getString(1)) }
        } catch (_: Exception) {}
        dict = m
        val keys = m.keys.filter { it.length >= 2 }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        // a word ends at a space, a number or punctuation (، ؟ ٪ « »), not only at non-Arabic letters
        val L = "\\u0621-\\u063A\\u0641-\\u064A\\u064B-\\u065F\\u0671-\\u06D3\\u06D5\\u06EE\\u06EF\\u06FA-\\u06FF\\u200c"
        re = if (keys.isEmpty()) null else Regex("(?<![$L])($keys)(?![$L])")
        return m
    }

    /** Kurdish text in the app's language. */
    fun t(c: Context, s: String?): String {
        if (s == null) return ""
        val l = lang(c)
        if (l == "ckb" || !Regex("[\\u0600-\\u06FF]").containsMatchIn(s)) return s
        val d = load(c)
        val i = if (l == "ar") 1 else 0
        var text = s
        if (l == "en") text = text.map { ch -> if (ch in '٠'..'٩') ('0' + (ch - '٠')) else ch }.joinToString("")
        val k = text.trim()
        d[k]?.let { return text.replace(k, it[i]) }
        val r = re ?: return text
        return r.replace(text) { m -> d[m.value]?.get(i) ?: m.value }
    }

    fun ltr(c: Context) = lang(c) == "en"

    @Volatile private var fontR: android.graphics.Typeface? = null
    @Volatile private var fontB: android.graphics.Typeface? = null
    /** The app's font (Bahij Roya) on every text of a view tree. */
    fun font(c: Context, v: View?) {
        if (v == null) return
        try {
            if (fontR == null) { fontR = android.graphics.Typeface.createFromAsset(c.assets, "web/fonts/BahijRoya-Regular.ttf"); fontB = android.graphics.Typeface.createFromAsset(c.assets, "web/fonts/BahijRoya-Bold.ttf") }
        } catch (_: Exception) { return }
        if (v is TextView && !(lang(c) == "en")) {
            val bold = v.typeface?.isBold == true
            v.typeface = if (bold) fontB else fontR
        }
        if (v is ViewGroup) for (k in 0 until v.childCount) font(c, v.getChildAt(k))
    }

    /** Translates every text, hint and description in a view tree, and sets the reading direction. */
    fun apply(c: Context, v: View?) {
        font(c, v)
        if (v == null || lang(c) == "ckb") return
        v.layoutDirection = if (ltr(c)) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        v.contentDescription?.let { v.contentDescription = t(c, it.toString()) }
        if (v is TextView && v !is EditText) {
            val cur = v.text?.toString() ?: ""
            if (cur.isNotEmpty()) { val n = t(c, cur); if (n != cur) v.text = n }
            if (v.textDirection == View.TEXT_DIRECTION_RTL && ltr(c)) v.textDirection = View.TEXT_DIRECTION_LOCALE
        }
        if (v is TextView) v.hint?.let { v.hint = t(c, it.toString()) }
        if (v is ViewGroup) for (k in 0 until v.childCount) apply(c, v.getChildAt(k))
    }
}
