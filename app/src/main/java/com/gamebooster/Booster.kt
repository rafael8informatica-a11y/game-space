package com.gamebooster
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo

/** Modos: 0 = Equilíbrio, 1 = Desempenho máximo, 2 = Bateria. */
object Booster {
    val MODES = arrayOf("Equilíbrio", "Desempenho máximo", "Bateria")
    private val GAME_MODE = arrayOf("standard", "performance", "battery")
    private val ANIM = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
    private var prevFilter = -1
    private var prevBr: String? = null
    private var prevAnim: String? = null

    fun freeMb(c: Context): Long {
        val mi = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.availMem / 1048576
    }

    fun kill(c: Context, gamePkg: String?): String {
        val before = freeMb(c)
        val am = c.getSystemService(ActivityManager::class.java)
        c.packageManager.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != gamePkg && it.packageName != c.packageName }
            .forEach { am.killBackgroundProcesses(it.packageName) }
        return "RAM: ${before}MB → ${freeMb(c)}MB livres"
    }

    /** Chamar fora da thread principal (usa shell). */
    fun apply(c: Context, pkg: String?, mode: Int, p: Prefs): String {
        p.set("active", mode)
        val log = arrayListOf("Modo: ${MODES[mode]}")
        if (mode != 2 && p.on("opt_ram")) log += kill(c, pkg)
        val nm = c.getSystemService(NotificationManager::class.java)
        if (mode != 2 && p.on("opt_dnd") && nm.isNotificationPolicyAccessGranted) {
            if (prevFilter == -1) prevFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); log += "Notificações bloqueadas"
        } else if (mode == 2) restoreDnd(c)
        if (!Sh.ready()) return (log + "Shizuku inativo: só otimizações básicas").joinToString("\n")

        if (pkg != null) Sh.exec("cmd game set --mode ${GAME_MODE[mode]} $pkg")
        Sh.exec("settings put global low_power ${if (mode == 2) 1 else 0}")
        Sh.exec("cmd power set-fixed-performance-mode-enabled ${mode == 1}")
        when (mode) {
            1 -> Sh.exec("settings put system min_refresh_rate 90; settings put system peak_refresh_rate 90")
            2 -> Sh.exec("settings delete system min_refresh_rate; settings put system peak_refresh_rate 60")
            else -> Sh.exec("settings delete system min_refresh_rate; settings delete system peak_refresh_rate")
        }
        if (p.on("opt_brightness", false)) {
            if (prevBr == null) prevBr = Sh.exec("settings get system screen_brightness_mode").trim()
            Sh.exec("settings put system screen_brightness_mode 0"); log += "Brilho automático travado"
        }
        if (p.on("opt_anim", false)) {
            if (prevAnim == null) prevAnim = Sh.exec("settings get global ${ANIM[0]}").trim()
            Sh.exec(ANIM.joinToString("; ") { "settings put global $it 0" }); log += "Animações zeradas"
        }
        if (p.on("opt_cache", false)) { Sh.exec("pm trim-caches 2G"); log += "Cache do sistema limpo" }
        return (log + "Perfil do sistema aplicado").joinToString("\n")
    }

    fun compile(pkg: String) = Sh.exec("cmd package compile -m speed -f $pkg")

    fun capture(record: Boolean): String {
        val dir = "/sdcard/Pictures/GameBooster"; val t = System.currentTimeMillis()
        Sh.exec("mkdir -p $dir")
        if (record) Sh.exec("screenrecord --time-limit 180 $dir/rec_$t.mp4") else Sh.exec("screencap -p $dir/shot_$t.png")
        return if (record) "Gravação salva em Pictures/GameBooster" else "Captura salva em Pictures/GameBooster"
    }

    private fun restoreDnd(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (prevFilter != -1 && nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(prevFilter)
        prevFilter = -1
    }

    fun restore(c: Context) {
        restoreDnd(c)
        if (!Sh.ready()) return
        Sh.exec("cmd power set-fixed-performance-mode-enabled false; settings put global low_power 0; settings delete system min_refresh_rate; settings delete system peak_refresh_rate")
        prevBr?.takeIf { it.matches(Regex("\\d+")) }?.let { Sh.exec("settings put system screen_brightness_mode $it") }
        prevAnim?.let {
            val v = if (it.matches(Regex("[0-9.]+")) && it != "0" && it != "0.0") it else "1.0"
            Sh.exec(ANIM.joinToString("; ") { k -> "settings put global $k $v" })
        }
        prevBr = null; prevAnim = null
    }
}
