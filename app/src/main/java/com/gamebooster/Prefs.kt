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
