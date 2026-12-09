package app.nabistan.wear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the watch listens for and how it tells you. Changed on the watch itself (⚙️) or from the
 * phone app's watch page; both stay the same because every change is sent to the other side.
 */
object Cfg {
    private fun p(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
    /** sounds switched off; until the person chooses, the quieter everyday sounds start off */
    fun off(c: Context): Set<String> {
        val s = p(c).getString("off", null) ?: return Sounds.kinds.filter { !it.on }.map { it.id }.toSet()
        return s.split(",").filter { it.isNotEmpty() }.toSet()
    }
    fun isOn(c: Context, id: String) = id !in off(c)
    fun get(c: Context, k: String, def: String): String = p(c).getString(k, null) ?: def
    fun set(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    /** full-screen card: all | urgent | off */
    fun screen(c: Context) = get(c, "screen", "all")
    fun toPhone(c: Context) = p(c).getBoolean("toPhone", true)
    fun sens(c: Context) = get(c, "sens", "mid")
    /** how much surer the model must be: high sensitivity = warns sooner */
    fun factor(c: Context) = when (sens(c)) { "low" -> 1.3f; "high" -> 0.78f; else -> 1f }

    fun setMany(c: Context, ids: Collection<String>, on: Boolean) {
        val s = off(c).toMutableSet(); if (on) s.removeAll(ids.toSet()) else s.addAll(ids)
        p(c).edit().putString("off", s.joinToString(",")).apply()
    }
    fun setOn(c: Context, id: String, on: Boolean) = setMany(c, listOf(id), on)
    fun setPhone(c: Context, v: Boolean) = p(c).edit().putBoolean("toPhone", v).apply()

    private val styleKeys = listOf("vibU", "vibN", "toneU", "toneN", "str", "vol", "screen", "sens", "mode")
    fun json(c: Context): String {
        val o = JSONObject().put("off", JSONArray(off(c).toList())).put("phone", toPhone(c)).put("listening", ListenService.running)
            .put("model", android.os.Build.MODEL ?: "Watch").put("ver", try { c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (_: Exception) { "" })
            .put("bat", try { (c.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (_: Exception) { -1 })
            .put("last", ListenService.last?.id ?: "").put("lastAt", ListenService.lastAt)
        for (k in styleKeys) p(c).getString(k, null)?.let { o.put(k, it) }
        return o.toString()
    }
    fun apply(c: Context, s: String) {
        try {
            val o = JSONObject(s); val e = p(c).edit()
            o.optJSONArray("off")?.let { a -> e.putString("off", (0 until a.length()).joinToString(",") { a.getString(it) }) }
            for (k in styleKeys) if (o.has(k)) e.putString(k, o.get(k).toString())
            if (o.has("phone")) e.putBoolean("toPhone", o.getBoolean("phone"))
            e.apply()
        } catch (_: Exception) {}
    }
}
