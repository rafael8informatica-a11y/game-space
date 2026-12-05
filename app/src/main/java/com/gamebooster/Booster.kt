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
    private const val MIN_SCALE = 25

    private class Snap(val br: String, val bv: String, val loc: String, val anim: String, val data: Boolean, val bl: String, val ws: String, val bs: String)
    private var snap: Snap? = null
    private val changed = HashSet<String>()
    private var prevFilter = -1

    class Phys(val w: Int, val h: Int, val d: Int, val exact: Boolean)

    // ---------- resolução ----------
    fun phys(c: Context, p: Prefs): Phys {
        if (p.int("pw", 0) > 0) return Phys(p.int("pw", 0), p.int("ph", 0), p.int("pd", 0), true)
        val m = c.resources.displayMetrics
        return Phys(minOf(m.widthPixels, m.heightPixels), maxOf(m.widthPixels, m.heightPixels), m.densityDpi, false)
    }
    private fun size(v: Int, sc: Int) = v * sc / 200 * 2
    fun resInfo(c: Context, p: Prefs): String {
        val ph = phys(c, p); val raw = p.int("resscale", 85); val sc = raw.coerceIn(MIN_SCALE, 100)
        val nd = (ph.d * sc / 100).coerceAtLeast(120)
        return "Será aplicada: ${size(ph.w, sc)}×${size(ph.h, sc)} · $nd dpi  (original ${ph.w}×${ph.h})" +
            (if (raw < MIN_SCALE) "\nMínimo seguro de $MIN_SCALE% aplicado" else "") +
            (if (!ph.exact) "\nValor estimado; conceda o Shizuku para o exato" else "")
    }
    private fun savePhys(p: Prefs, o: String) {
        val s = Regex("Physical size: (\\d+)x(\\d+)").find(o) ?: return
        val a = s.groupValues[1].toInt(); val b = s.groupValues[2].toInt()
        p.set("pw", minOf(a, b)); p.set("ph", maxOf(a, b))
        Regex("Physical density: (\\d+)").find(o)?.let { p.set("pd", it.groupValues[1].toInt()) }
    }
    /** Lê a resolução física real via Shizuku (fora da thread principal). */
    fun refreshPhys(p: Prefs): Boolean { val o = Sh.exec("wm size; wm density"); savePhys(p, o); return o.contains("Physical size") }

    // ---------- RAM ----------
    fun freeMb(c: Context): Long {
        val mi = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.availMem / 1048576
    }

    fun kill(c: Context, gamePkg: String?): String {
        val before = freeMb(c)
        val am = c.getSystemService(ActivityManager::class.java)
        c.packageManager.getInstalledApplications(0)
            .filter { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_STOPPED) == 0 && it.packageName != gamePkg && it.packageName != c.packageName }
            .forEach { am.killBackgroundProcesses(it.packageName) }
        Thread.sleep(600) // o sistema leva um instante para liberar
        return "RAM: ${before}MB → ${freeMb(c)}MB livres"
    }

    // ---------- informações e ferramentas ----------
    fun ramInfo(c: Context): Pair<Long, Long> {
        val mi = ActivityManager.MemoryInfo(); c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return Pair(mi.availMem / 1048576, mi.totalMem / 1048576)
    }
    fun storageInfo(): Pair<Long, Long> {
        val s = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        return Pair(s.availableBytes / 1048576, s.totalBytes / 1048576)
    }
    fun clearCaches(): String = if (!Sh.ready()) "Requer Shizuku" else { Sh.exec("pm trim-caches 8G"); "Cache do sistema limpo" }

    /** Otimização rápida: só limpeza (não altera resolução, brilho nem outros ajustes do sistema). */
    fun quick(c: Context, p: Prefs): String {
        val log = ArrayList<String>()
        if (Sh.ready()) {
            Sh.exec((if (p.on("opt_kill")) "am kill-all; " else "") + "pm trim-caches 8G"); log += "Cache do sistema limpo"
        }
        log += kill(c, null)
        return log.joinToString("\n")
    }

    /** Ping completo (n pacotes) usando o comando ping do sistema. */
    fun ping(host: String, n: Int): String = try {
        val pr = ProcessBuilder("ping", "-c", "$n", "-W", "2", host).redirectErrorStream(true).start()
        val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
        val rtt = Regex("= ([\\d.]+)/([\\d.]+)/([\\d.]+)").find(out)
        val loss = Regex("(\\d+)% packet loss").find(out)?.groupValues?.get(1) ?: "?"
        if (rtt != null) "Mín ${rtt.groupValues[1]} · Média ${rtt.groupValues[2]} · Máx ${rtt.groupValues[3]} ms · perda $loss%" else "Sem resposta (perda $loss%)"
    } catch (e: Exception) { "Não foi possível executar o ping" }

    /** Ping de um pacote, em ms (-1 se falhar). */
    fun pingOnce(host: String): Int = try {
        val pr = ProcessBuilder("ping", "-c", "1", "-W", "1", host).redirectErrorStream(true).start()
        val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
        Regex("time=([\\d.]+)").find(out)?.groupValues?.get(1)?.toDouble()?.toInt() ?: -1
    } catch (e: Exception) { -1 }

    /** Troca a resolução na hora (100 = original). Exige Shizuku; é desfeita ao fechar o monitor ou em Restaurar. */
    fun setResolution(c: Context, p: Prefs, pct: Int): String {
        if (!Sh.ready()) return "Requer Shizuku"
        if (pct >= 100) { Sh.exec("wm size reset; wm density reset"); changed -= "res"; return "Resolução original" }
        if (!phys(c, p).exact && !refreshPhys(p)) return "Não foi possível ler a tela física"
        val ph = phys(c, p); val sc = pct.coerceIn(MIN_SCALE, 100)
        Sh.exec("wm size ${size(ph.w, sc)}x${size(ph.h, sc)}; wm density ${(ph.d * sc / 100).coerceAtLeast(120)}"); changed += "res"
        return "Resolução ${size(ph.w, sc)}×${size(ph.h, sc)} ($sc%)"
    }

    /** Brilho fixo em %, com o valor anterior guardado para restaurar. Exige Shizuku. */
    fun setBrightness(p: Prefs, pct: Int): String {
        if (!Sh.ready()) return "Requer Shizuku"
        if (snap == null) snap = readSnap(p)
        Sh.exec("settings put system screen_brightness_mode 0; settings put system screen_brightness ${pct * 255 / 100}")
        changed += "br"; changed += "bv"
        return "Brilho em $pct%"
    }

    /** Liga/desliga o Não perturbe durante o jogo. */
    fun toggleDnd(c: Context): String {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return "Permita o acesso ao Não perturbe no app"
        return if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            if (prevFilter == -1) prevFilter = NotificationManager.INTERRUPTION_FILTER_ALL
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); "Não perturbe ligado"
        } else { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL); "Não perturbe desligado" }
    }

    // ---------- aplicar modo ----------
    private fun g(t: String, c: String) = "echo $t:\$($c)"
    private fun readSnap(p: Prefs): Snap {
        val o = Sh.exec(listOf(g("BR", "settings get system screen_brightness_mode"), g("BV", "settings get system screen_brightness"),
            g("LO", "settings get secure location_mode"), g("AN", "settings get global ${ANIM[0]}"),
            g("DA", "cmd netpolicy get restrict-background"), g("BL", "settings get global disable_window_blurs"),
            g("WS", "settings get global wifi_scan_always_enabled"), g("BS", "settings get global ble_scan_always_enabled"), "wm size", "wm density").joinToString("; "))
        fun v(t: String) = Regex("^$t:(.*)$", RegexOption.MULTILINE).find(o)?.groupValues?.get(1)?.trim() ?: ""
        savePhys(p, o)
        return Snap(v("BR"), v("BV"), v("LO"), v("AN"), v("DA").contains("enabled", true), v("BL"), v("WS"), v("BS"))
    }

    /** Chamar fora da thread principal. Todos os comandos de sistema vão em uma única chamada de shell. */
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

        if (snap == null) snap = readSnap(p)
        val cmd = ArrayList<String>()
        if (pkg != null) cmd += "cmd game set --mode ${GAME_MODE[mode]} $pkg"
        cmd += "settings put global low_power ${if (mode == 2) 1 else 0}"
        cmd += "cmd power set-fixed-performance-mode-enabled ${mode == 1}"
        cmd += when (mode) {
            1 -> "settings put system min_refresh_rate 90; settings put system peak_refresh_rate 90"
            2 -> "settings delete system min_refresh_rate; settings put system peak_refresh_rate 60"
            else -> "settings delete system min_refresh_rate; settings delete system peak_refresh_rate"
        }
        if (p.on("opt_kill")) { cmd += "am kill-all"; log += "Processos em cache encerrados" }
        if (p.on("opt_cache", false)) { cmd += "pm trim-caches 2G"; log += "Cache do sistema limpo" }
        if (p.on("opt_brightness", false) || p.on("opt_brlimit", false)) {
            cmd += "settings put system screen_brightness_mode 0"; changed += "br"; log += "Brilho automático travado"
        }
        if (p.on("opt_brlimit", false)) {
            cmd += "settings put system screen_brightness ${p.int("bright", 50) * 255 / 100}"; changed += "bv"; log += "Brilho limitado a ${p.int("bright", 50)}%"
        }
        if (p.on("opt_anim", false)) { cmd += ANIM.joinToString("; ") { "settings put global $it 0" }; changed += "anim"; log += "Animações zeradas" }
        if (p.on("opt_loc", false)) { cmd += "settings put secure location_mode 0"; changed += "loc"; log += "Localização desligada" }
        if (p.on("opt_data", false)) { cmd += "cmd netpolicy set restrict-background true"; changed += "data"; log += "Dados em segundo plano bloqueados" }
        if (p.on("opt_blur", false)) { cmd += "settings put global disable_window_blurs 1"; changed += "blur"; log += "Desfoque de janelas desativado" }
        if (p.on("opt_scan", false)) {
            cmd += "settings put global wifi_scan_always_enabled 0; settings put global ble_scan_always_enabled 0"; changed += "scan"; log += "Varreduras em segundo plano paradas"
        }
        if (p.on("opt_res", false)) {
            val ph = phys(c, p)
            if (ph.exact) {
                val sc = p.int("resscale", 85).coerceIn(MIN_SCALE, 100)
                cmd += "wm size ${size(ph.w, sc)}x${size(ph.h, sc)}; wm density ${(ph.d * sc / 100).coerceAtLeast(120)}"
                changed += "res"; log += "Resolução ${size(ph.w, sc)}×${size(ph.h, sc)} ($sc%)"
            } else log += "Resolução: não foi possível ler a tela física"
        }
        Sh.exec(cmd.joinToString("; "))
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

    /** Desfaz tudo o que foi alterado, em uma única chamada de shell. */
    fun restore(c: Context, force: Boolean = false) {
        restoreDnd(c)
        if (!Sh.ready()) return
        val s = snap; val d = Regex("\\d+")
        val cmd = arrayListOf("cmd power set-fixed-performance-mode-enabled false", "settings put global low_power 0",
            "settings delete system min_refresh_rate", "settings delete system peak_refresh_rate")
        if (s != null) {
            if ("bv" in changed && s.bv.matches(d)) cmd += "settings put system screen_brightness ${s.bv}"
            if ("br" in changed && s.br.matches(d)) cmd += "settings put system screen_brightness_mode ${s.br}"
            if ("loc" in changed && s.loc.matches(d)) cmd += "settings put secure location_mode ${s.loc}"
            if ("data" in changed && !s.data) cmd += "cmd netpolicy set restrict-background false"
            if ("anim" in changed) {
                val v = if (s.anim.matches(Regex("[0-9.]+")) && s.anim != "0" && s.anim != "0.0") s.anim else "1.0"
                cmd += ANIM.joinToString("; ") { "settings put global $it $v" }
            }
        }
        if (s != null) {
            fun back(k: String, prev: String) = if (prev.matches(d)) "settings put global $k $prev" else "settings delete global $k"
            if ("blur" in changed) cmd += back("disable_window_blurs", s.bl)
            if ("scan" in changed) { cmd += back("wifi_scan_always_enabled", s.ws); cmd += back("ble_scan_always_enabled", s.bs) }
        }
        if ("res" in changed || force) cmd += "wm size reset; wm density reset"
        Sh.exec(cmd.joinToString("; ")); changed.clear(); snap = null
    }
}
