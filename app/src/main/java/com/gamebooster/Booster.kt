package com.gamebooster
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo

/** Modos: 0 = Equilíbrio, 1 = Desempenho máximo, 2 = Bateria. */
object Booster {
    val MODES = arrayOf("Equilíbrio", "Desempenho máximo", "Bateria")
    private val GAME_MODE = arrayOf("standard", "performance", "battery")
    private var prevFilter = -1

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
        val log = ArrayList<String>("Modo: ${MODES[mode]}".let { listOf(it) })
        if (mode != 2 && p.on("opt_ram")) log += kill(c, pkg)
        val nm = c.getSystemService(NotificationManager::class.java)
        if (mode != 2 && p.on("opt_dnd") && nm.isNotificationPolicyAccessGranted) {
            if (prevFilter == -1) prevFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); log += "Não perturbe ativo"
        } else if (mode == 2) restoreDnd(c)
        if (Sh.ready()) {
            if (pkg != null) Sh.exec("cmd game set --mode ${GAME_MODE[mode]} $pkg")
            Sh.exec("settings put global low_power ${if (mode == 2) 1 else 0}")
            Sh.exec("cmd power set-fixed-performance-mode-enabled ${mode == 1}")
            when (mode) {
                1 -> Sh.exec("settings put system min_refresh_rate 90; settings put system peak_refresh_rate 90")
                2 -> Sh.exec("settings delete system min_refresh_rate; settings put system peak_refresh_rate 60")
                else -> Sh.exec("settings delete system min_refresh_rate; settings delete system peak_refresh_rate")
            }
            log += "Perfil do sistema aplicado (Shizuku)"
        } else log += "Shizuku inativo: só otimizações básicas"
        return log.joinToString("\n")
    }

    private fun restoreDnd(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (prevFilter != -1 && nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(prevFilter)
        prevFilter = -1
    }

    fun restore(c: Context) {
        restoreDnd(c)
        if (Sh.ready()) Sh.exec("cmd power set-fixed-performance-mode-enabled false; settings put global low_power 0; settings delete system min_refresh_rate; settings delete system peak_refresh_rate")
    }
}
