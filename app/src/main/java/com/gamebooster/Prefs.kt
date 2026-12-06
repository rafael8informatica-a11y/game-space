package com.gamebooster
import android.content.Context
import android.graphics.Color

class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("gb", Context.MODE_PRIVATE)
    var games: Set<String>
        get() = p.getStringSet("games", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("games", v).apply()
    var protectedApps: Set<String>
        get() = p.getStringSet("protected", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("protected", v).apply()
    var clockSaved: Set<String>
        get() = p.getStringSet("clocksaved", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("clocksaved", v).apply()
    fun str(k: String, d: String = ""): String = p.getString(k, d) ?: d
    fun setStr(k: String, v: String) = p.edit().putString(k, v).apply()

    /** Exporta todas as configurações como JSON (para backup ou para reinstalar sem perder nada). */
    fun exportJson(): String {
        val o = org.json.JSONObject()
        for ((k, v) in p.all) {
            if (k == "clocksaved" || v == null) continue
            if (v is Set<*>) o.put(k, org.json.JSONArray(v.map { it.toString() })) else o.put(k, v)
        }
        return o.toString()
    }

    fun importJson(js: String): Boolean = try {
        val o = org.json.JSONObject(js); val e = p.edit()
        for (k in o.keys()) {
            when (val v = o.get(k)) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
                is org.json.JSONArray -> e.putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
            }
        }
        e.apply(); true
    } catch (e: Exception) { false }
    fun add(k: String, v: Int) = p.edit().putInt(k, p.getInt(k, 0) + v).apply()
    fun on(k: String, d: Boolean = true) = p.getBoolean(k, d)
    fun set(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun int(k: String, d: Int) = p.getInt(k, d)
    fun set(k: String, v: Int) = p.edit().putInt(k, v).apply()
    companion object {
        val COLORS = intArrayOf(Color.parseColor("#FF2D55"), Color.GREEN, Color.CYAN, Color.YELLOW, Color.WHITE)
        val CORNERS = arrayOf("Topo esquerdo", "Topo direito", "Base esquerda", "Base direita")
        val HOSTS = arrayOf("8.8.8.8", "1.1.1.1", "9.9.9.9")
    }
}
