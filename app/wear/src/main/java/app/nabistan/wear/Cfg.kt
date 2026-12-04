package app.nabistan.wear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the watch listens for and how it tells you. Changed on the watch itself (⚙️) or from the
 * phone app's watch settings; both stay the same because every change is sent to the other side.
 */
object Cfg {
    private fun p(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
    /** sounds switched off; by default all are on */
    fun off(c: Context): Set<String> = p(c).getString("off", "")!!.split(",").filter { it.isNotEmpty() }.toSet()
    fun isOn(c: Context, id: String) = id !in off(c)
    /** strong | soft | off */
    fun vib(c: Context) = p(c).getString("vib", "strong") ?: "strong"
    /** full-screen card: all | urgent | off */
    fun screen(c: Context) = p(c).getString("screen", "all") ?: "all"
    /** show what the watch hears in the phone app */
    fun toPhone(c: Context) = p(c).getBoolean("toPhone", true)
    /** low | mid | high */
    fun sens(c: Context) = p(c).getString("sens", "mid") ?: "mid"
    /** how much surer the model must be: high sensitivity = warns sooner */
    fun factor(c: Context) = when (sens(c)) { "low" -> 1.3f; "high" -> 0.78f; else -> 1f }

    fun setOn(c: Context, id: String, on: Boolean) {
        val s = off(c).toMutableSet(); if (on) s.remove(id) else s.add(id)
        p(c).edit().putString("off", s.joinToString(",")).apply()
    }
    fun set(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    fun setPhone(c: Context, v: Boolean) = p(c).edit().putBoolean("toPhone", v).apply()

    fun json(c: Context): String = JSONObject()
        .put("off", JSONArray(off(c).toList())).put("vib", vib(c)).put("screen", screen(c))
        .put("phone", toPhone(c)).put("sens", sens(c)).put("mode", ListenService.mode(c))
        .put("listening", ListenService.running).toString()

    fun apply(c: Context, s: String) {
        try {
            val o = JSONObject(s); val e = p(c).edit()
            o.optJSONArray("off")?.let { a -> e.putString("off", (0 until a.length()).joinToString(",") { a.getString(it) }) }
            if (o.has("vib")) e.putString("vib", o.getString("vib"))
            if (o.has("screen")) e.putString("screen", o.getString("screen"))
            if (o.has("sens")) e.putString("sens", o.getString("sens"))
            if (o.has("phone")) e.putBoolean("toPhone", o.getBoolean("phone"))
            if (o.has("mode")) e.putString("mode", o.getString("mode"))
            e.apply()
        } catch (_: Exception) {}
    }
}
