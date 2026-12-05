package com.gamebooster
import android.content.Context
import android.graphics.Color

class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("gb", Context.MODE_PRIVATE)
    var games: Set<String>
        get() = p.getStringSet("games", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("games", v).apply()
    fun on(k: String, d: Boolean = true) = p.getBoolean(k, d)
    fun set(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun int(k: String, d: Int) = p.getInt(k, d)
    fun set(k: String, v: Int) = p.edit().putInt(k, v).apply()
    companion object {
        val COLORS = intArrayOf(Color.parseColor("#FF2D55"), Color.GREEN, Color.CYAN, Color.YELLOW, Color.WHITE)
        val CORNERS = arrayOf("Topo esquerdo", "Topo direito", "Base esquerda", "Base direita")
    }
}
