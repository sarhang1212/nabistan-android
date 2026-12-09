package app.nabistan.wear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Every sound the watch warned about, with its time: the watch dashboard reads this. Keeps 30 days, at most 1500. */
object WLog {
    class E(val t: Long, val id: String, val lv: Float = -1f)
    private fun p(c: Context) = c.getSharedPreferences("wlog", Context.MODE_PRIVATE)
    @Synchronized fun add(c: Context, id: String, t: Long, lv: Float = -1f) {
        val a = try { JSONArray(p(c).getString("log", "[]")) } catch (_: Exception) { JSONArray() }
        a.put(JSONObject().put("t", t).put("id", id).put("lv", lv.toDouble()))
        val cut = System.currentTimeMillis() - 30L * 86_400_000
        val out = JSONArray()
        val start = maxOf(0, a.length() - 1500)
        for (i in start until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optLong("t") >= cut) out.put(o) }
        p(c).edit().putString("log", out.toString()).apply()
    }
    fun all(c: Context): List<E> {
        val a = try { JSONArray(p(c).getString("log", "[]")) } catch (_: Exception) { return emptyList() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { E(it.optLong("t"), it.optString("id"), it.optDouble("lv", -1.0).toFloat()) }.sortedByDescending { it.t }
    }
    /** loud = probably near; quiet = probably far */
    fun distance(lv: Float) = when { lv < 0f -> ""; lv >= 0.55f -> Sounds.t("نزیک", "near", "قريب"); lv >= 0.3f -> Sounds.t("ناوەند", "mid", "متوسط"); else -> Sounds.t("دوور", "far", "بعيد") }
    fun clear(c: Context) = p(c).edit().remove("log").apply()
}
