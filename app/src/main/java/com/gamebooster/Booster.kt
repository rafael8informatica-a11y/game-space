package com.gamebooster
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.content.pm.ApplicationInfo

/** Modos: 0 = Equilíbrio, 1 = Desempenho máximo, 2 = Bateria. */
object Booster {
    val MODES = arrayOf("Equilíbrio", "Desempenho máximo", "Bateria")
    private val GAME_MODE = arrayOf("standard", "performance", "battery")
    private val ANIM = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
    private const val MIN_SCALE = 25

    private class Snap(val br: String, val bv: String, val loc: String, val anim: String, val data: Boolean, val bl: String, val ws: String, val bs: String, val bt: String, val md: String, val st: String)
    private var snap: Snap? = null
    private val changed = HashSet<String>()
    private var prevFilter = -1
    private var prevVol = -1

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
    /** Maior taxa de atualização que a tela do aparelho suporta (60, 90, 120...). */
    fun maxHz(c: Context): Int = try {
        c.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).supportedModes.maxOf { Math.round(it.refreshRate) }
    } catch (e: Exception) { 60 }

    fun freeMb(c: Context): Long {
        val mi = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.availMem / 1048576
    }

    /** Apps que nunca são encerrados: os escolhidos pelo usuário, este app, o jogo, a tela inicial, o teclado e o Shizuku. */
    private fun protectedSet(c: Context, p: Prefs, game: String?): MutableSet<String> {
        val s = HashSet<String>(p.protectedApps)
        s += c.packageName; s += "moe.shizuku.privileged.api"
        game?.let { s += it }
        c.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName?.let { s += it }
        Settings.Secure.getString(c.contentResolver, "default_input_method")?.substringBefore('/')?.let { s += it }
        return s
    }

    /** Apps de usuário que mais gastam memória agora (via Shizuku), sem os protegidos e sem o app em primeiro plano. */
    private fun heavyApps(c: Context, prot: MutableSet<String>): List<String> {
        Regex("u\\d+ ([\\w.]+)/").find(Sh.exec("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'"))?.groupValues?.get(1)?.let { prot += it }
        val sec = Sh.exec("dumpsys meminfo").substringAfter("Total PSS by process:", "").substringBefore("Total PSS by OOM adjustment:")
        val rx = Regex("^\\s*([\\d.,]+)K: (\\S+) \\(pid"); val num = Regex("[.,]")
        val out = ArrayList<String>()
        for (line in sec.lines()) {
            val m = rx.find(line) ?: continue
            val kb = m.groupValues[1].replace(num, "").toLongOrNull() ?: continue
            val pkg = m.groupValues[2].substringBefore(':')
            if (kb < 70_000 || pkg in prot || pkg in out) continue
            val ai = try { c.packageManager.getApplicationInfo(pkg, 0) } catch (e: Exception) { continue }
            if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
            out += pkg; if (out.size >= 8) break
        }
        return out
    }

    /**
     * Limpeza de RAM sem efeito rebote: só limpa quando a RAM livre está abaixo do limite (a menos que seja manual),
     * encerra apenas os apps que mais gastam (com "forçar parada", que impede o reinício imediato) e respeita os protegidos.
     * Matar todos os apps de uma vez faz o Android reabri-los e gasta mais RAM e CPU do que antes.
     */
    fun kill(c: Context, gamePkg: String?, manual: Boolean = false): String {
        val p = Prefs(c)
        val (fb, tr) = ramInfo(c); val pct = (fb * 100 / tr).toInt()
        if (!manual && pct >= p.int("ramthr", 30)) return "RAM já está boa ($pct% livre): nada a limpar"
        val prot = protectedSet(c, p, gamePkg)
        val targets: List<String>
        if (Sh.ready()) {
            targets = heavyApps(c, prot)
            if (targets.isNotEmpty()) Sh.exec(targets.joinToString("; ") { "am force-stop $it" })
        } else {
            val am = c.getSystemService(ActivityManager::class.java)
            targets = c.packageManager.getInstalledApplications(0)
                .filter { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_STOPPED) == 0 && it.packageName !in prot }
                .map { it.packageName }
            targets.forEach { am.killBackgroundProcesses(it) }
        }
        Thread.sleep(1500) // dá tempo ao sistema de contabilizar a memória liberada
        val fa = ramInfo(c).first
        return "RAM: ${fb}MB → ${fa}MB livres (${targets.size} apps encerrados)"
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
        log += kill(c, null, true)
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

    // ---------- clock máximo (CPU / GPU / RAM) ----------
    // Os controles de frequência ficam no sysfs do kernel e só root escreve neles. Com Shizuku sem root o sistema nega a escrita.
    private var clockSave: LinkedHashMap<String, String>? = null
    private var mtkGpu = false
    private var mtkCpu = 0
    private val mtkRam = ArrayList<String>()
    private val safe = Regex("^[\\w./-]+$")
    private val sp = Regex("\\s+")

    private val problem = Regex("exception|error|denied|unknown command|not supported|permission", RegexOption.IGNORE_CASE)

    fun isRoot(p: Prefs) = p.int("isroot", -1) == 1
    fun refreshRoot(p: Prefs) { p.set("isroot", if (Sh.exec("id -u").trim() == "0") 1 else 0) }
    fun clocksActive(p: Prefs) = clockSave != null || p.clockSaved.isNotEmpty()

    /** Percorre os nós de frequência (@ vira $ no fim), guarda os valores originais e fixa governor "performance" ou min = max. */
    private fun nodeLoop(tag: String, dirs: String, filter: String, gov: String, min: String, max: String) = """
for d in $dirs; do
$filter
  [ -w @d/$gov ] || [ -w @d/$min ] || continue
  echo "SAVE @d/$gov @(r @d/$gov)"; echo "SAVE @d/$min @(r @d/$min)"
  echo performance 2>/dev/null >@d/$gov
  m=@(r @d/$max); echo @m 2>/dev/null >@d/$min
  echo "RES $tag @(r @d/$gov) @(r @d/$min) @(r @d/$max)"
done
"""

    private fun clockScript(cpu: Boolean, gpu: Boolean, ram: Boolean): String {
        val sb = StringBuilder("r() { cat \"@1\" 2>/dev/null; }\n")
        if (cpu) {
            sb.append("D=/sys/devices/system/cpu/cpufreq/policy[0-9]*; [ -e /sys/devices/system/cpu/cpufreq/policy0 ] || D=\"/sys/devices/system/cpu/cpu[0-9]*/cpufreq\"\n")
            sb.append(nodeLoop("CPU", "@D", "", "scaling_governor", "scaling_min_freq", "scaling_max_freq"))
            sb.append("if [ -w /proc/ppm/policy/hard_userlimit_min_cpu_freq ]; then i=0; for d in @D; do f=@(r @d/scaling_max_freq); echo \"@i @f\" 2>/dev/null >/proc/ppm/policy/hard_userlimit_min_cpu_freq; i=@((i+1)); done; echo \"MTKCPU @i\"; fi\n")
        }
        if (gpu) {
            sb.append(nodeLoop("GPU", "/sys/class/devfreq/*", "case \"@(basename @d)\" in *mali*|*gpu*|*kgsl*|*g3d*) ;; *) continue;; esac", "governor", "min_freq", "max_freq"))
            sb.append("if [ -w /proc/gpufreq/gpufreq_opp_freq ]; then f=@(grep -o 'freq = [0-9]*' /proc/gpufreq/gpufreq_opp_dump 2>/dev/null | head -n1 | grep -o '[0-9]*'); [ -n \"@f\" ] && echo @f 2>/dev/null >/proc/gpufreq/gpufreq_opp_freq && echo \"MTKGPU\"; fi\n")
        }
        if (ram) {
            sb.append(nodeLoop("RAM", "/sys/class/devfreq/*", "case \"@(basename @d)\" in *ddr*|*dmc*|*cpubw*|*llcc*|*mif*|*memlat*|*emi*) ;; *) continue;; esac", "governor", "min_freq", "max_freq"))
            sb.append("for f in /sys/devices/platform/*dvfsrc*/helio-dvfsrc/dvfsrc_force_vcore_dvfs_opp /sys/kernel/helio-dvfsrc/dvfsrc_force_vcore_dvfs_opp; do [ -w @f ] && echo 0 2>/dev/null >@f && echo \"MTKRAM @f\"; done\n")
        }
        return sb.toString().replace('@', '$')
    }

    private fun clockLines(): List<String> =
        (clockSave?.map { "${it.key} ${it.value}" } ?: emptyList()) + (if (mtkGpu) listOf("MTKGPU") else emptyList()) + (if (mtkCpu > 0) listOf("MTKCPU $mtkCpu") else emptyList()) + mtkRam.map { "MTKRAM $it" }

    /** Fixa o clock no máximo e informa quantos nós aceitaram. Os valores originais ficam salvos para restaurar. */
    fun forceClocks(c: Context, p: Prefs, cpu: Boolean, gpu: Boolean, ram: Boolean): String {
        if (!(cpu || gpu || ram)) return ""
        if (!Sh.ready()) return "Clock máximo: requer Shizuku"
        val save = clockSave ?: LinkedHashMap<String, String>().also { clockSave = it }
        val ok = IntArray(3); val tot = IntArray(3)
        for (l in Sh.exec(clockScript(cpu, gpu, ram)).lines()) {
            val t = l.trim().split(sp)
            when {
                t[0] == "SAVE" && t.size >= 3 && safe.matches(t[1]) && safe.matches(t[2]) -> save.putIfAbsent(t[1], t[2])
                t[0] == "RES" && t.size >= 5 -> {
                    val i = when (t[1]) { "CPU" -> 0; "GPU" -> 1; else -> 2 }
                    tot[i]++; if (t[2] == "performance" || t[3] == t[4]) ok[i]++
                }
                t[0] == "MTKCPU" && t.size >= 2 -> { mtkCpu = t[1].toIntOrNull() ?: 0; tot[0]++; ok[0]++ }
                t[0] == "MTKGPU" -> { mtkGpu = true; tot[1]++; ok[1]++ }
                t[0] == "MTKRAM" && t.size >= 2 && safe.matches(t[1]) -> { mtkRam += t[1]; tot[2]++; ok[2]++ }
            }
        }
        p.clockSaved = clockLines().toSet()
        if (clockLines().isEmpty()) clockSave = null
        fun part(n: String, i: Int, want: Boolean) = if (!want) null else if (tot[i] == 0) "$n não suportado" else "$n ${ok[i]}/${tot[i]}"
        val resumo = listOfNotNull(part("CPU", 0, cpu), part("GPU", 1, gpu), part("RAM", 2, ram)).joinToString(" · ")
        val worked = ok.sum() > 0
        return "Clock máximo: $resumo" + if (!worked && !isRoot(p)) " (o sistema negou; veja o Diagnóstico de clock)" else ""
    }

    /** Mostra o que o aparelho expõe e o que o shell consegue gravar (para saber se o clock máximo é possível). */
    fun clockDiag(): String {
        if (!Sh.ready()) return "Requer Shizuku."
        val s = ("r() { cat \"@1\" 2>/dev/null; }\n" + """
echo "uid=@(id -u)"
echo "[CPU]"
D=/sys/devices/system/cpu/cpufreq/policy[0-9]*; [ -e /sys/devices/system/cpu/cpufreq/policy0 ] || D="/sys/devices/system/cpu/cpu[0-9]*/cpufreq"
for d in @D; do echo "@(basename @d) gov=@(r @d/scaling_governor) atual=@(r @d/scaling_cur_freq) min=@(r @d/scaling_min_freq) max=@(r @d/scaling_max_freq) gravavel=@([ -w @d/scaling_governor ] && echo SIM || echo nao)"; done
echo "[GPU / RAM (devfreq)]"
for d in /sys/class/devfreq/*; do [ -e @d/governor ] && echo "@(basename @d) gov=@(r @d/governor) atual=@(r @d/cur_freq) max=@(r @d/max_freq) gravavel=@([ -w @d/min_freq ] && echo SIM || echo nao)"; done
echo "[MediaTek]"
for f in /proc/gpufreq/gpufreq_opp_freq /proc/ppm/policy/hard_userlimit_min_cpu_freq /sys/kernel/helio-dvfsrc/dvfsrc_force_vcore_dvfs_opp /sys/kernel/ged/hal/custom_boost_gpu_freq /sys/devices/platform/*dvfsrc*/helio-dvfsrc/dvfsrc_force_vcore_dvfs_opp; do [ -e @f ] && echo "@f gravavel=@([ -w @f ] && echo SIM || echo nao)"; done
""").replace('@', '$')
        val out = Sh.exec(s).trim()
        return if (out.isEmpty()) "Sem resposta do shell." else out
    }

    /** Liga/desliga o clock máximo (usa as opções marcadas; se nenhuma estiver marcada, CPU + GPU + RAM). */
    fun toggleClocks(c: Context, p: Prefs): String {
        if (clocksActive(p)) { restoreClocks(c); return "Clock restaurado ao padrão" }
        val any = p.on("opt_cpu_max", false) || p.on("opt_gpu_max", false) || p.on("opt_ram_max", false)
        return forceClocks(c, p, !any || p.on("opt_cpu_max", false), !any || p.on("opt_gpu_max", false), !any || p.on("opt_ram_max", false))
    }

    private fun restoreClocks(c: Context) {
        val p = Prefs(c)
        val lines = if (clockSave != null) clockLines() else p.clockSaved.toList()
        if (lines.isNotEmpty() && Sh.ready()) {
            val cmd = ArrayList<String>()
            for (l in lines) {
                val t = l.split(' ')
                when {
                    t[0] == "MTKCPU" && t.size >= 2 -> for (i in 0 until (t[1].toIntOrNull() ?: 0)) cmd += "echo \"$i -1\" 2>/dev/null >/proc/ppm/policy/hard_userlimit_min_cpu_freq"
                    t[0] == "MTKGPU" -> cmd += "echo 0 2>/dev/null >/proc/gpufreq/gpufreq_opp_freq"
                    t[0] == "MTKRAM" && t.size >= 2 && safe.matches(t[1]) -> cmd += "echo -1 2>/dev/null >${t[1]}"
                    t.size >= 2 && safe.matches(t[0]) && safe.matches(t[1]) -> cmd += "echo ${t[1]} 2>/dev/null >${t[0]}"
                }
            }
            if (cmd.isNotEmpty()) Sh.exec(cmd.joinToString("; "))
        }
        clockSave = null; mtkGpu = false; mtkCpu = 0; mtkRam.clear(); p.clockSaved = emptySet()
    }

    // ---------- aplicar modo ----------
    private fun g(t: String, c: String) = "echo $t:\$($c)"
    private fun readSnap(p: Prefs): Snap {
        val o = Sh.exec(listOf(g("BR", "settings get system screen_brightness_mode"), g("BV", "settings get system screen_brightness"),
            g("LO", "settings get secure location_mode"), g("AN", "settings get global ${ANIM[0]}"),
            g("DA", "cmd netpolicy get restrict-background"), g("BL", "settings get global disable_window_blurs"),
            g("WS", "settings get global wifi_scan_always_enabled"), g("BS", "settings get global ble_scan_always_enabled"), g("BT", "settings get global bluetooth_on"),
            g("MD", "settings get global mobile_data"), g("ST", "settings get system show_touches"), "wm size", "wm density").joinToString("; "))
        fun v(t: String) = Regex("^$t:(.*)$", RegexOption.MULTILINE).find(o)?.groupValues?.get(1)?.trim() ?: ""
        savePhys(p, o)
        return Snap(v("BR"), v("BV"), v("LO"), v("AN"), v("DA").contains("enabled", true), v("BL"), v("WS"), v("BS"), v("BT"), v("MD"), v("ST"))
    }

    /** Chamar fora da thread principal. Todos os comandos de sistema vão em uma única chamada de shell. */
    fun apply(c: Context, pkg: String?, mode: Int, p: Prefs, onStep: ((String) -> Unit)? = null): String {
        p.set("active", mode)
        val log = arrayListOf("Modo: ${MODES[mode]}")
        onStep?.invoke("Limpando memória…")
        if (mode != 2 && p.on("opt_ram")) log += kill(c, pkg, Sh.ready()) // com Shizuku, sempre limpa só os apps mais pesados
        val nm = c.getSystemService(NotificationManager::class.java)
        if (mode != 2 && p.on("opt_dnd") && nm.isNotificationPolicyAccessGranted) {
            if (prevFilter == -1) prevFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); log += "Notificações bloqueadas"
        } else if (mode == 2) restoreDnd(c)
        if (mode != 2 && p.on("opt_dnd") && !nm.isNotificationPolicyAccessGranted) log += "⚠ Não perturbe: permita o acesso pela etiqueta na tela inicial"
        if (p.on("opt_vol", false)) {
            val am = c.getSystemService(android.media.AudioManager::class.java)
            if (prevVol == -1) prevVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) * p.int("vol", 70) / 100, 0)
            log += "Volume de mídia em ${p.int("vol", 70)}%"
        }
        if (!Sh.ready()) return (log + "⚠ Shizuku inativo: só a limpeza de RAM e o Não perturbe foram aplicados. Abra o app Shizuku, toque em Iniciar e conceda a permissão aqui.").joinToString("\n")

        onStep?.invoke("Aplicando perfil do sistema…")
        if (snap == null) snap = readSnap(p)
        val cmd = ArrayList<String>()
        if (pkg != null) cmd += "cmd game set --mode ${GAME_MODE[mode]} $pkg"
        cmd += "settings put global low_power ${if (mode == 2) 1 else 0}"
        cmd += "cmd power set-fixed-performance-mode-enabled ${mode == 1}"
        cmd += when (mode) {
            1 -> maxHz(c).let { "settings put system min_refresh_rate $it; settings put system peak_refresh_rate $it" }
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
        if (p.on("opt_anim", false)) {
            val v = "%.2f".format(java.util.Locale.US, p.int("animscale", 0) / 100.0)
            cmd += ANIM.joinToString("; ") { "settings put global $it $v" }; changed += "anim"; log += "Animações em ${p.int("animscale", 0)}%"
        }
        if (p.on("opt_loc", false)) { cmd += "settings put secure location_mode 0"; changed += "loc"; log += "Localização desligada" }
        if (p.on("opt_data", false)) { cmd += "cmd netpolicy set restrict-background true"; changed += "data"; log += "Dados em segundo plano bloqueados" }
        if (p.on("opt_blur", false)) { cmd += "settings put global disable_window_blurs 1"; changed += "blur"; log += "Desfoque de janelas desativado" }
        if (p.on("opt_scan", false)) {
            cmd += "settings put global wifi_scan_always_enabled 0; settings put global ble_scan_always_enabled 0"; changed += "scan"; log += "Varreduras em segundo plano paradas"
        }
        if (p.on("opt_bt", false)) { cmd += "svc bluetooth disable"; changed += "bt"; log += "Bluetooth desligado" }
        if (p.on("opt_mdata", false)) { cmd += "svc data disable"; changed += "md"; log += "Dados móveis desligados" }
        if (p.on("opt_thermaloff", false)) { cmd += "cmd thermalservice override-status 0"; changed += "thermal"; log += "Limites térmicos do sistema ignorados" }
        if (p.on("opt_touches", false)) { cmd += "settings put system show_touches 1"; changed += "st"; log += "Toques na tela visíveis" }
        val hz = p.int("hz", 0)
        if (hz > 0) { cmd += "settings put system min_refresh_rate $hz; settings put system peak_refresh_rate $hz"; log += "Taxa de atualização em $hz Hz" }
        if (p.on("opt_res", false)) {
            val ph = phys(c, p)
            if (ph.exact) {
                val sc = p.int("resscale", 85).coerceIn(MIN_SCALE, 100)
                cmd += "wm size ${size(ph.w, sc)}x${size(ph.h, sc)}; wm density ${(ph.d * sc / 100).coerceAtLeast(120)}"
                changed += "res"; log += "Resolução ${size(ph.w, sc)}×${size(ph.h, sc)} ($sc%)"
            } else log += "Resolução: não foi possível ler a tela física"
        }
        val out = Sh.exec(cmd.joinToString("; "))
        Sh.lastError?.let { log += "⚠ Falha ao falar com o Shizuku: $it" }
        out.lines().map { it.trim() }.filter { problem.containsMatchIn(it) }.take(3).forEach { log += "⚠ $it" }
        if (pkg != null) { // confere o que o sistema realmente ficou usando
            val v = Sh.exec("echo GM:\$(cmd game mode $pkg 2>&1 | head -n 1); echo LP:\$(settings get global low_power); echo PK:\$(settings get system peak_refresh_rate)")
            fun f(k: String) = Regex("$k:(.*)").find(v)?.groupValues?.get(1)?.trim().orEmpty()
            log += "Verificação → modo de jogo: ${f("GM")} · economia de bateria: ${f("LP")} · taxa máx: ${f("PK")}"
        }
        onStep?.invoke("Ajustando desempenho…")
        if (mode == 1) { // clock máximo só no modo Desempenho máximo; nos outros modos o clock volta ao normal
            val clk = forceClocks(c, p, p.on("opt_cpu_max", false), p.on("opt_gpu_max", false), p.on("opt_ram_max", false))
            if (clk.isNotEmpty()) log += clk
        } else restoreClocks(c)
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
        if (prevVol != -1) { try { c.getSystemService(android.media.AudioManager::class.java).setStreamVolume(android.media.AudioManager.STREAM_MUSIC, prevVol, 0) } catch (_: Exception) {}; prevVol = -1 }
        if (!Sh.ready()) return
        restoreClocks(c)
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
            if ("bt" in changed && s.bt == "1") cmd += "svc bluetooth enable"
            if ("md" in changed && s.md == "1") cmd += "svc data enable"
            if ("st" in changed) cmd += "settings put system show_touches ${if (s.st.matches(d)) s.st else "0"}"
        }
        if ("res" in changed || force) cmd += "wm size reset; wm density reset"
        if ("thermal" in changed || force) cmd += "cmd thermalservice reset"
        Sh.exec(cmd.joinToString("; ")); changed.clear(); snap = null
    }
}
