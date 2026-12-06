package com.gamebooster
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.*
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : android.app.Activity() {
    private lateinit var p: Prefs
    private lateinit var root: LinearLayout
    private var tab = 0
    private var animateNext = true
    private val iconCache = HashMap<String, android.graphics.drawable.Drawable>()
    private val labelCache = HashMap<String, String>()
    private val RED = Color.parseColor("#E4002B")
    private val BG = Color.parseColor("#0A0A0D")
    private val CARD = Color.parseColor("#16161C")
    private val DIM = Color.parseColor("#9A9AA5")

    private data class Opt(val k: String, val t: String, val s: String, val d: Boolean, val sh: Boolean = false)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); p = Prefs(this); Sh.onPerm { runOnUiThread { render() } }
        window.statusBarColor = Color.parseColor("#111116"); window.navigationBarColor = BG
        root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(BG) }
        setContentView(root)
        if (p.on("opt_autoupd", false)) checkUpdate(true)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }
    private var physDone = false
    override fun onResume() {
        super.onResume(); render()
        if (Sh.ready() && !physDone) { physDone = true; Thread { Booster.refreshRoot(p); Booster.refreshPhys(p); runOnUiThread { render() } }.start() }
    }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); render() }

    // ---------- helpers ----------
    private fun land() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: Int, r: Int = 16, stroke: Int = 0, sw: Int = 2) = GradientDrawable().apply {
        setColor(c); cornerRadius = dp(r).toFloat(); if (stroke != 0) setStroke(dp(sw), stroke) }
    private fun txt(s: String, sz: Float = 14f, c: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sz; setTextColor(c); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun LinearLayout.put(v: View, top: Int = 12) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    private fun card(title: String? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(CARD, 18, Color.parseColor("#26262E"), 1); setPadding(dp(18), dp(16), dp(18), dp(16))
        if (title != null) addView(LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(View(this@MainActivity).apply { setBackgroundColor(RED) }, LinearLayout.LayoutParams(dp(3), dp(16)).apply { rightMargin = dp(8) })
            addView(txt(title, 15f, Color.WHITE, true)) }) }
    private fun btn(label: String, filled: Boolean = true, f: () -> Unit) = txt(label, 14f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(14))
        background = shape(if (filled) RED else Color.parseColor("#2A2A33"), 14); setOnClickListener { f() } }
    private fun divider() = View(this).apply { setBackgroundColor(Color.parseColor("#22222A")); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) }
    private fun label(pkg: String): String = labelCache.getOrPut(pkg) {
        try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg } }
    private fun icon(pkg: String): android.graphics.drawable.Drawable? = try {
        iconCache.getOrPut(pkg) { packageManager.getApplicationIcon(pkg) }.constantState?.newDrawable()?.mutate()
    } catch (e: Exception) { null }
    private fun effMode(pkg: String) = p.int("mode_$pkg", -1).let { if (it < 0) p.int("mode", 1) else it }

    private fun row(o: Opt): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        l.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(txt(o.t, 15f)); addView(txt(o.s + if (o.sh) " · requer Shizuku" else "", 12f, DIM)) }, LinearLayout.LayoutParams(0, -2, 1f))
        l.addView(Switch(this).apply { isChecked = p.on(o.k, o.d); thumbTintList = ColorStateList.valueOf(RED)
            setOnCheckedChangeListener { _, v -> p.set(o.k, v) } })
        return l
    }

    /** Cartão recolhível: toque no título para abrir ou fechar (o estado fica salvo). */
    private fun group(title: String, opts: List<Opt>, extra: (LinearLayout) -> Unit = {}): LinearLayout {
        val c = card(null)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0) }
        opts.forEachIndexed { i, o -> if (i > 0) body.addView(divider()); body.addView(row(o)) }
        extra(body)
        val key = "open_$title"
        var open = p.on(key, title.contains("Desempenho") || title.contains("Janelas") || title.contains("Métricas"))
        val arrow = txt(if (open) "▾" else "▸", 16f, DIM)
        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(View(this@MainActivity).apply { setBackgroundColor(RED) }, LinearLayout.LayoutParams(dp(3), dp(16)).apply { rightMargin = dp(8) })
            addView(txt(title, 15f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(arrow)
            setOnClickListener { open = !open; p.set(key, open); body.visibility = if (open) View.VISIBLE else View.GONE; arrow.text = if (open) "▾" else "▸" }
        }
        body.visibility = if (open) View.VISIBLE else View.GONE
        c.addView(head); c.addView(body)
        return c
    }

    private fun bar(into: LinearLayout, title: String, key: String, max: Int, def: Int, min: Int = 0, unit: String = "") {
        val lab = txt("$title: ${p.int(key, def)}$unit", 13f, DIM); into.put(lab, 10)
        into.put(SeekBar(this).apply { this.max = max - min; progress = p.int(key, def) - min
            progressTintList = ColorStateList.valueOf(RED); thumbTintList = ColorStateList.valueOf(RED)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { p.set(key, v + min); lab.text = "$title: ${v + min}$unit" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {} }) }, 0)
    }

    /** Escala de 0 a 100% com a resolução final calculada ao vivo. */
    private fun resBar(into: LinearLayout) {
        val lab = txt("", 13f, DIM); val info = txt("", 12f, Color.WHITE)
        fun upd() { lab.text = "Escala da resolução: ${p.int("resscale", 85)}%"; info.text = Booster.resInfo(this, p) }
        upd(); into.put(lab, 10)
        into.put(SeekBar(this).apply { max = 100; progress = p.int("resscale", 85)
            progressTintList = ColorStateList.valueOf(RED); thumbTintList = ColorStateList.valueOf(RED)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { p.set("resscale", v); upd() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {} }) }, 0)
        into.put(info, 4)
    }

    /** Em paisagem, distribui os cards em duas colunas. */
    private fun place(b: LinearLayout, cards: List<View>) {
        if (!land()) { cards.forEach { b.put(it, 12) }; return }
        val cols = List(2) { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
        cards.forEachIndexed { i, c -> cols[i % 2].put(c, if (i < 2) 0 else 12) }
        val r = LinearLayout(this)
        cols.forEachIndexed { i, c -> r.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) rightMargin = dp(6) else leftMargin = dp(6) }) }
        b.put(r, 12)
    }

    // ---------- estrutura: trilho lateral + conteúdo ----------
    private fun navItem(i: Int, icon: String, name: String, f: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12))
        val sel = tab == i; if (sel) background = shape(Color.parseColor("#22222A"), 14)
        addView(txt(icon, 22f).apply { gravity = Gravity.CENTER })
        addView(txt(name, 11f, if (sel) RED else DIM, sel).apply { gravity = Gravity.CENTER })
        setOnClickListener { f() } }

    private fun render() {
        root.removeAllViews()
        val rail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#111116")); setPadding(dp(8), dp(24), dp(8), dp(12)) }
        rail.addView(LogoView(this, true, true).apply { setOnClickListener { modesDialog() } }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        listOf(Triple("🎮", "Jogos", 0), Triple("⚡", "Turbo", 1), Triple("🧰", "Sistema", 2), Triple("📊", "Monitor", 3), Triple("⚙", "Mais", 4)).forEach { (ic, n, i) ->
            rail.put(navItem(i, ic, n) { tab = i; animateNext = true; render() }, 10) }
        rail.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        rail.put(navItem(-1, "↺", "Restaurar") {
            Thread { Booster.restore(applicationContext, true) }.start()
            Toast.makeText(this, "Ajustes do sistema restaurados", Toast.LENGTH_SHORT).show() }, 0)
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; setBackgroundColor(Color.parseColor("#111116")); addView(rail) }, LinearLayout.LayoutParams(dp(if (land()) 96 else 78), -1))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(4))
            addView(txt("GAME SPACE", 24f, RED, true)); addView(txt("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE}  ·  Modo ${Booster.MODES[p.int("mode", 1)]}", 12f, DIM)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(20)) }
        when (tab) { 0 -> home(body); 1 -> turbo(body); 2 -> tools(body); 3 -> monitor(body); else -> more(body) }
        if (animateNext) { animateIn(body); animateNext = false }
        content.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun status(text: String, ok: Boolean, f: () -> Unit) = txt(text + if (ok) " ✓" else " ✗", 12f, if (ok) Color.WHITE else DIM, true).apply {
        gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8)); background = shape(if (ok) Color.parseColor("#1F3D2B") else CARD, 20)
        setOnClickListener { f() } }

    // ---------- aba Jogos ----------
    private fun home(b: LinearLayout) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        val chips = LinearLayout(this)
        listOf(
            status("Overlay", Settings.canDrawOverlays(this)) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) },
            status("Shizuku", Sh.ready()) { if (Sh.running()) Sh.request() else Toast.makeText(this, "Abra o app Shizuku e inicie o serviço", Toast.LENGTH_LONG).show() },
            status("Não perturbe", nm.isNotificationPolicyAccessGranted) { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        ).forEach { chips.addView(it, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }) }
        b.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, 4)
        b.put(turboButton(), 16)
        b.put(statusCard(), 14)
        b.put(reportCard(), 14)

        val seg = LinearLayout(this).apply {
            background = shape(CARD, 14)
            Booster.MODES.forEachIndexed { i, n ->
                val sel = p.int("mode", 1) == i
                addView(txt(n, 13f, Color.WHITE, sel).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); if (sel) background = shape(RED, 14)
                    setOnClickListener { p.set("mode", i); Thread { Booster.apply(this@MainActivity, null, i, p) }.start(); render() } },
                    LinearLayout.LayoutParams(0, -2, 1f)) } }
        b.put(seg, 14)

        b.put(txt("Biblioteca de jogos", 16f, Color.WHITE, true), 20)
        b.put(txt("Deslize para o lado · segure um jogo para mais opções", 12f, DIM), 2)
        val strip = LinearLayout(this)
        (p.games.toList().map { gameCard(it) } + addCard()).forEach {
            strip.addView(it, LinearLayout.LayoutParams(dp(150), -2).apply { rightMargin = dp(10) }) }
        b.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, 12)
    }

    private fun gameCard(pkg: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = shape(CARD, 18); setPadding(dp(12), dp(18), dp(12), dp(14))
        addView(ImageView(this@MainActivity).apply { setImageDrawable(icon(pkg)) }, LinearLayout.LayoutParams(dp(72), dp(72)))
        addView(txt(label(pkg), 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val o = p.int("mode_$pkg", -1)
        addView(txt(if (o >= 0) "● ${Booster.MODES[o]}" else Booster.MODES[effMode(pkg)], 11f, if (o >= 0) RED else DIM).apply { gravity = Gravity.CENTER; maxLines = 1 })
        p.int("time_$pkg", 0).takeIf { it > 0 }?.let { addView(txt("⏱ ${it / 60}h ${it % 60}min", 11f, DIM).apply { gravity = Gravity.CENTER }) }
        addView(btn("JOGAR") { launch(pkg) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        setOnLongClickListener { gameMenu(pkg); true }
    }

    private fun addCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = shape(CARD, 18, Color.parseColor("#2A2A33")); setPadding(dp(12), dp(18), dp(12), dp(14))
        addView(txt("+", 40f, RED, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(72), dp(72)))
        addView(txt("Adicionar jogos", 12f, DIM).apply { gravity = Gravity.CENTER })
        setOnClickListener { pick() }
    }

    // ---------- aba Turbo ----------
    private fun turbo(b: LinearLayout) {
        place(b, listOf(
            presetsCard(),
            group("⚡  Desempenho", listOf(
                Opt("opt_ram", "Liberar RAM", "Encerra apps em segundo plano", true),
                Opt("opt_kill", "Encerramento profundo", "Mata processos em cache (am kill-all)", true, true),
                Opt("opt_cache", "Limpar cache do sistema", "Libera armazenamento ao iniciar", false, true),
                Opt("opt_awake", "Tela sempre ligada", "Evita apagar a tela na partida", true),
                Opt("opt_autoclean", "Limpar RAM a cada 5 min", "Só limpa se a RAM livre estiver baixa", false),
                Opt("opt_vol", "Volume de mídia no jogo", "Define ao iniciar e restaura depois", false))) {
                bar(it, "Limpar RAM só se livre abaixo de", "ramthr", 60, 30, 10, "%"); bar(it, "Volume no jogo", "vol", 100, 70, 0, "%") },
            group("🚀  Clock máximo (CPU · GPU · RAM)", listOf(
                Opt("opt_cpu_max", "Forçar clock máximo da CPU", "Fixa a frequência no máximo (modo Desempenho máximo)", false, true),
                Opt("opt_gpu_max", "Forçar clock máximo da GPU", "Mais FPS em jogos pesados, com mais calor", false, true),
                Opt("opt_ram_max", "Forçar clock máximo da memória", "Barramento da RAM na frequência máxima", false, true),
                Opt("opt_thermaloff", "Ignorar limites térmicos do sistema", "Evita reduzir o desempenho por temperatura (o kernel continua protegendo)", false, true))) {
                it.put(txt(clockStatus(), 12f, if (Booster.isRoot(p)) Color.parseColor("#20E070") else DIM), 10)
                it.put(btn("Diagnóstico de clock (o que o aparelho permite)", false) { clockDiag() }, 8) },
            group("🌐  Rede e notificações", listOf(
                Opt("opt_dnd", "Bloquear notificações", "Não perturbe durante o jogo", true),
                Opt("opt_wifi", "Wi-Fi de baixa latência", "Reduz o ping em jogos online", true),
                Opt("opt_data", "Bloquear dados em segundo plano", "Economia de dados durante o jogo", false, true),
                Opt("opt_scan", "Parar varreduras Wi-Fi/Bluetooth", "Menos atividade em segundo plano", false, true),
                Opt("opt_mdata", "Desligar dados móveis", "Joga só no Wi-Fi, sem trocar de rede", false, true),
                Opt("opt_bt", "Desligar Bluetooth", "Atenção: desconecta fones sem fio", false, true))),
            group("🖥  Tela e sistema", listOf(
                Opt("opt_brightness", "Travar brilho automático", "Desliga o brilho adaptativo", false, true),
                Opt("opt_brlimit", "Limitar brilho", "Menos calor e consumo", false, true),
                Opt("opt_res", "Reduzir resolução", "Menos carga na GPU · pode reiniciar apps abertos", false, true),
                Opt("opt_anim", "Zerar animações do sistema", "Interface mais leve", false, true),
                Opt("opt_loc", "Desligar localização", "Menos processos em segundo plano", false, true),
                Opt("opt_blur", "Desativar desfoque de janelas", "Menos carga na GPU (Android 12+)", false, true),
                Opt("opt_touches", "Mostrar toques na tela", "Opção de desenvolvedor", false, true))) {
                bar(it, "Brilho no jogo", "bright", 100, 50, 10, "%"); resBar(it); bar(it, "Escala das animações (quando ativo)", "animscale", 150, 0, 0, "%"); hzSeg(it) },
            group("🌡  Temperatura", listOf(Opt("opt_temp", "Alerta de temperatura", "Monitor fica vermelho ao esquentar", true),
                Opt("opt_thermal", "Proteção térmica", "Volta ao Equilíbrio se esquentar por 30 s no modo máximo", false))) {
                bar(it, "Limite", "tempmax", 50, 42, 36, "°C") }))
    }

    // ---------- aba Monitor ----------
    private fun monitor(b: LinearLayout) {
        val a = card("Aparência")
        bar(a, "Tamanho do texto", "size", 24, 14, 8, "sp"); bar(a, "Opacidade do fundo", "alpha", 100, 60, 0, "%")
        a.addView(row(Opt("mhoriz", "Monitor horizontal", "Uma linha compacta (desligado = uma métrica por linha)", true)))
        rateSeg(a)
        a.put(txt("Cor", 13f, DIM), 14)
        a.put(LinearLayout(this).apply {
            Prefs.COLORS.forEachIndexed { i, col ->
                addView(View(this@MainActivity).apply { background = shape(col, 20, if (p.int("color", 0) == i) Color.WHITE else Color.TRANSPARENT)
                    setOnClickListener { p.set("color", i); render() } }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) }) } }, 6)
        val act = card().apply {
            put(btn("Testar monitor") { startMonitor() }, 0)
            put(btn("Parar e restaurar", false) { startService(Intent(this@MainActivity, OverlayService::class.java).setAction("STOP")) }, 8)
            put(btn("Redefinir posição", false) { p.set("x", 20); p.set("y", 100) }, 8) }
        place(b, listOf(
            group("🧩  Janelas flutuantes", listOf(
                Opt("opt_sides", "Menus laterais (estilo Game Space)", "Triângulos nas bordas: esquerda = desempenho, direita = ferramentas", true),
                Opt("opt_bubble", "Botão circular com a logo", "Painel com modos e atalhos", false),
                Opt("opt_monitor", "Monitor de desempenho", "FPS, CPU, GPU, RAM e temperatura", true))),
            group("🎛  Atalhos do painel", listOf(
                Opt("qa_ram", "Limpar RAM", "Limpeza de memória em um toque", true),
                Opt("qa_cache", "Limpar cache", "Cache do sistema", true, true),
                Opt("qa_ping", "Teste de ping", "Latência até o servidor escolhido", true),
                Opt("qa_shot", "Captura de tela", "Salva em Pictures/GameBooster", true, true),
                Opt("qa_rec", "Gravar tela", "Até 3 minutos", true, true),
                Opt("qa_res", "Resolução rápida", "Alterna 100, 85, 70 e 50%", true, true),
                Opt("qa_bri", "Brilho rápido", "Alterna 30, 60 e 100%", true, true),
                Opt("qa_dnd", "Não perturbe", "Liga e desliga durante o jogo", true),
                Opt("qa_clock", "Clock máximo", "CPU, GPU e RAM (precisa de root)", true, true))),
            group("📊  Métricas", listOf(
                Opt("m_fps", "FPS", "Real do jogo com Shizuku", true),
                Opt("m_cpuload", "Uso da CPU", "Percentual real", true, true),
                Opt("m_gpu", "Uso da GPU", "Depende do aparelho", true, true),
                Opt("m_ping", "Ping", "Latência até o servidor escolhido (aba Rede)", true),
                Opt("m_net", "Velocidade da rede", "Download e upload em tempo real", true),
                Opt("m_time", "Tempo de jogo", "Cronômetro da sessão", false),
                Opt("m_power", "Consumo da bateria", "Watts e mA em tempo real", false),
                Opt("m_cpu", "Frequência da CPU", "Em MHz", true),
                Opt("m_ram", "RAM livre", "Em MB", true),
                Opt("m_temp", "Temperatura", "Da bateria", true),
                Opt("m_bat", "Bateria", "Nível", true))), a, act))
    }

    // ---------- painel, limpeza e rede ----------
    private fun meter(title: String, value: String, pct: Int): View {
        val l = LinearLayout(this); l.orientation = LinearLayout.VERTICAL; l.setPadding(0, dp(8), 0, dp(8))
        val top = LinearLayout(this); top.addView(txt(title, 14f), LinearLayout.LayoutParams(0, -2, 1f)); top.addView(txt(value, 13f, DIM))
        l.addView(top)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100; bar.progress = pct.coerceIn(0, 100)
        bar.progressTintList = ColorStateList.valueOf(if (pct > 85) RED else Color.parseColor("#20E070"))
        l.addView(bar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(6) })
        return l
    }

    private fun statusCard(): View {
        val (fr, tr) = Booster.ramInfo(this); val (fs, ts) = Booster.storageInfo()
        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val tc = (bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val c = card("Status do aparelho")
        c.addView(meter("Memória RAM", "${tr - fr} / $tr MB", (100 * (tr - fr) / tr).toInt()))
        c.addView(meter("Armazenamento", "${(ts - fs) / 1024} / ${ts / 1024} GB", (100 * (ts - fs) / ts).toInt()))
        c.addView(meter("Bateria · $tc°C", "$lvl%", lvl))
        return c
    }

    private fun turboButton(): View {
        val l = LinearLayout(this); l.orientation = LinearLayout.VERTICAL; l.gravity = Gravity.CENTER_HORIZONTAL
        l.addView(LogoView(this, true, true).apply { setOnClickListener { quickOptimize() } }, LinearLayout.LayoutParams(dp(110), dp(110)))
        l.addView(txt("TOQUE PARA OTIMIZAR", 12f, Color.WHITE, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        l.addView(txt("Limpa RAM e cache sem alterar o sistema", 11f, DIM))
        return l
    }

    private fun bgRun(msg: String, f: () -> String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        Thread { val r = f(); runOnUiThread { Toast.makeText(this, r, Toast.LENGTH_LONG).show(); render() } }.start()
    }

    private fun cleaner(b: LinearLayout) {
        val (fr, tr) = Booster.ramInfo(this); val (fs, ts) = Booster.storageInfo()
        val quick = card("Otimização rápida")
        quick.put(txt("Limpa a RAM e o cache do sistema (cache exige Shizuku).", 12f, DIM), 4)
        quick.put(btn("Otimizar agora") { quickOptimize() }, 10)
        val ram = card("Memória")
        ram.put(txt("Encerra só os apps que mais gastam memória (Shizuku) e respeita os protegidos. Sem Shizuku, encerra os apps em segundo plano.", 12f, DIM), 4)
        ram.addView(meter("RAM em uso", "${tr - fr} / $tr MB", (100 * (tr - fr) / tr).toInt()))
        ram.put(btn("Limpar RAM agora") { bgRun("Limpando…") { Booster.kill(this, null, true) } }, 8)
        val sto = card("Armazenamento")
        sto.addView(meter("Espaço usado", "${(ts - fs) / 1024} / ${ts / 1024} GB", (100 * (ts - fs) / ts).toInt()))
        sto.put(btn("Limpar cache do sistema") { bgRun("Limpando…") { Booster.clearCaches() } }, 8)
        sto.put(btn("Compilar jogos da lista (Shizuku)", false) {
            if (!Sh.ready()) Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show()
            else bgRun("Compilando… pode levar alguns minutos") { p.games.forEach { Booster.compile(it) }; "Jogos compilados" } }, 8)
        val prot = card("Apps protegidos")
        prot.put(txt("Nunca são encerrados na limpeza (ex.: WhatsApp, música). Teclado e tela inicial já são protegidos. Protegidos: ${p.protectedApps.size}.", 12f, DIM), 4)
        prot.put(btn("Escolher apps protegidos", false) { pickProtected() }, 10)
        place(b, listOf(quick, ram, prot, sto))
    }

    private var pingRes = ""
    private fun network(b: LinearLayout) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val tipo = when {
            caps == null -> "Sem conexão"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Outra"
        }
        val con = card("Conexão")
        con.put(txt("Tipo: $tipo", 14f), 6)
        if (tipo == "Wi-Fi") try {
            @Suppress("DEPRECATION") val wi = applicationContext.getSystemService(WifiManager::class.java).connectionInfo
            con.put(txt("Sinal: ${wi.rssi} dBm · Link: ${wi.linkSpeed} Mbps", 13f, DIM), 6)
        } catch (_: Exception) {}
        val ping = card("Teste de ping")
        val seg = LinearLayout(this); seg.background = shape(BG, 12)
        arrayOf("Google", "Cloudflare", "Quad9").forEachIndexed { i, n ->
            val sel = p.int("pinghost", 0) == i
            seg.addView(txt(n, 13f, Color.WHITE, sel).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); if (sel) background = shape(RED, 12)
                setOnClickListener { p.set("pinghost", i); render() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        ping.put(seg, 10)
        val out = txt(pingRes, 13f, Color.WHITE)
        ping.put(btn("Testar agora") {
            out.text = "Testando…"
            Thread { val r = Booster.ping(Prefs.HOSTS[p.int("pinghost", 0)], 5); runOnUiThread { pingRes = r; out.text = r } }.start() }, 10)
        ping.put(out, 10)
        place(b, listOf(con, ping))
    }

    // ---------- perfis, taxa de atualização e apps protegidos ----------
    private fun preset(name: String, mode: Int, on: List<String>, off: List<String>, ints: Map<String, Int>) {
        p.set("mode", mode); on.forEach { p.set(it, true) }; off.forEach { p.set(it, false) }; ints.forEach { (k, v) -> p.set(k, v) }
        Toast.makeText(this, "Perfil $name aplicado", Toast.LENGTH_SHORT).show(); render()
    }

    private fun presetsCard(): View {
        val c = card("Perfis prontos")
        c.put(txt("Um toque configura vários ajustes de uma vez. Depois você pode mexer em cada um.", 12f, DIM), 4)
        c.put(btn("🏆  Competitivo") { preset("Competitivo", 1,
            listOf("opt_ram", "opt_kill", "opt_dnd", "opt_wifi", "opt_awake", "opt_brightness", "opt_anim", "opt_blur", "opt_scan", "opt_res", "opt_mdata"),
            listOf("opt_brlimit"), mapOf("resscale" to 85, "animscale" to 0, "hz" to (supportedHz().maxOrNull() ?: 60), "ramthr" to 35)) }, 10)
        c.put(btn("🎮  Casual", false) { preset("Casual", 0,
            listOf("opt_ram", "opt_dnd", "opt_wifi", "opt_awake"),
            listOf("opt_res", "opt_anim", "opt_blur", "opt_scan", "opt_mdata", "opt_brightness", "opt_brlimit"), mapOf("hz" to 0, "ramthr" to 30)) }, 8)
        c.put(btn("🔋  Economia", false) { preset("Economia", 2,
            listOf("opt_dnd", "opt_brlimit", "opt_loc", "opt_scan"),
            listOf("opt_res", "opt_anim", "opt_ram", "opt_kill"), mapOf("bright" to 40, "hz" to (supportedHz().minOrNull() ?: 60))) }, 8)
        return c
    }

    private fun segRow(into: LinearLayout, key: String, opts: List<Pair<Int, String>>, def: Int) {
        val seg = LinearLayout(this); seg.background = shape(BG, 12)
        opts.forEach { (v, n) ->
            val sel = p.int(key, def) == v
            seg.addView(txt(n, 13f, Color.WHITE, sel).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); if (sel) background = shape(RED, 12)
                setOnClickListener { p.set(key, v); render() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        into.put(seg, 6)
    }

    private fun clockDiag() {
        if (!Sh.ready()) { Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show(); return }
        Toast.makeText(this, "Verificando…", Toast.LENGTH_SHORT).show()
        Thread {
            val out = Booster.clockDiag()
            runOnUiThread {
                val t = TextView(this).apply { text = out; textSize = 11f; typeface = Typeface.MONOSPACE; setTextColor(Color.WHITE); setTextIsSelectable(true); setPadding(dp(16), dp(12), dp(16), dp(12)) }
                AlertDialog.Builder(this).setTitle("Diagnóstico de clock").setView(ScrollView(this).apply { addView(t) }).setPositiveButton("OK", null).show()
            }
        }.start()
    }

    private fun clockStatus(): String = when {
        !Sh.ready() -> "Requer Shizuku."
        p.int("isroot", -1) < 0 -> "Verificando permissões…"
        Booster.isRoot(p) -> "Shizuku em modo root ✓ — o clock máximo pode ser aplicado. Mais clock gera mais calor e consome mais bateria."
        else -> "Shizuku sem root: em geral o Android nega a troca de clock, mas alguns aparelhos liberam alguns itens. O app tenta e mostra o resultado; o Diagnóstico mostra o que o seu aparelho aceita."
    }

    @Suppress("DEPRECATION")
    private fun supportedHz(): List<Int> = try {
        windowManager.defaultDisplay.supportedModes.map { Math.round(it.refreshRate) }.distinct().sorted()
    } catch (e: Exception) { listOf(60) }

    private fun hzSeg(into: LinearLayout) {
        into.put(txt("Taxa de atualização da tela", 13f, DIM), 12)
        segRow(into, "hz", listOf(0 to "Auto") + supportedHz().map { it to "$it Hz" }, 0)
        into.put(txt("Em Auto, cada modo define a taxa. Este aparelho suporta: ${supportedHz().joinToString(" / ") { "$it Hz" }}. Exige Shizuku.", 11f, DIM), 4)
    }

    private fun rateSeg(into: LinearLayout) {
        into.put(txt("Atualização do monitor (maior intervalo = mais leve)", 13f, DIM), 12)
        segRow(into, "mrate", listOf(1000 to "1 s", 2000 to "2 s", 5000 to "5 s"), 1000)
    }

    private fun pickProtected() {
        val raw = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.filter { it != packageName }.distinct()
        val names = raw.associateWith { label(it) }
        val apps = raw.sortedBy { names[it]!!.lowercase() }
        val sel = BooleanArray(apps.size) { apps[it] in p.protectedApps }
        AlertDialog.Builder(this).setTitle("Apps protegidos (nunca encerrados)")
            .setMultiChoiceItems(apps.map { names[it]!! }.toTypedArray(), sel) { _, i, v -> sel[i] = v }
            .setPositiveButton("OK") { _, _ -> p.protectedApps = apps.filterIndexed { i, _ -> sel[i] }.toSet(); render() }.show()
    }

    private fun saveReport(title: String, msg: String) {
        val t = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        p.setStr("last_report", "$title — $t\n$msg")
    }

    /** Mostra o que a última otimização aplicou (e o que falhou), para não ficar no escuro. */
    private fun reportCard(): View {
        val c = card("🧾  Última otimização")
        val r = p.str("last_report")
        c.put(txt(if (r.isEmpty()) "Ainda nenhuma. Toque em JOGAR ou em OTIMIZAR para ver aqui o que foi aplicado." else r, 12f,
            if (r.contains("⚠")) Color.parseColor("#FFB74D") else DIM).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }, 8)
        return c
    }

    // ---------- animações ----------
    /** Entrada em cascata dos cartões ao abrir uma aba. */
    private fun animateIn(b: LinearLayout) {
        if (!p.on("opt_ui_anim", true)) return
        for (i in 0 until minOf(b.childCount, 12)) {
            val v = b.getChildAt(i); v.alpha = 0f; v.translationY = dp(14).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(260).start()
        }
    }

    /** Tela cheia animada (logo girando + etapas) enquanto otimiza; ao terminar, some e chama [done]. */
    private fun boostDialog(title: String, pkg: String?, work: ((String) -> Unit) -> String, done: (String) -> Unit) {
        if (!p.on("opt_ui_anim", true)) { Thread { val r = try { work { } } catch (e: Throwable) { "⚠ Erro ao otimizar: ${e.message}" }; runOnUiThread { done(r) } }.start(); return }
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(BG); setPadding(dp(32), dp(32), dp(32), dp(32)) }
        col.addView(LogoView(this, true, true).apply { spinMs = 900 }, LinearLayout.LayoutParams(dp(150), dp(150)))
        if (pkg != null) col.addView(ImageView(this).apply { setImageDrawable(icon(pkg)) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(20) })
        col.addView(txt(title, 20f, Color.WHITE, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        val st = txt("Preparando…", 13f, DIM).apply { gravity = Gravity.CENTER }
        col.addView(st, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; indeterminateTintList = ColorStateList.valueOf(RED) }
        col.addView(bar, LinearLayout.LayoutParams(dp(220), dp(4)).apply { topMargin = dp(20) })
        d.setContentView(col); d.setCancelable(false); d.show()
        col.alpha = 0f; col.scaleX = 0.92f; col.scaleY = 0.92f
        col.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).start()
        Thread {
            val t0 = SystemClock.elapsedRealtime()
            val r = try { work { s -> runOnUiThread { st.text = s } } } catch (e: Throwable) { "⚠ Erro ao otimizar: ${e.message}" }
            val left = 1300 - (SystemClock.elapsedRealtime() - t0); if (left > 0) Thread.sleep(left)
            runOnUiThread {
                runOnUiThread { st.text = "Pronto" }
                col.animate().alpha(0f).setDuration(220).withEndAction { try { d.dismiss() } catch (_: Exception) {}; done(r) }.start()
            }
        }.start()
    }

    private fun quickOptimize() = boostDialog("Otimizando", null, { upd -> upd("Limpando memória e cache…"); Booster.quick(this, p) }) { msg ->
        saveReport("Otimização rápida", msg); Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); render()
    }

    // ---------- sistema (limpeza + rede) e mais ----------
    private fun tools(b: LinearLayout) {
        b.put(txt("LIMPEZA", 12f, DIM, true), 4)
        cleaner(b)
        b.put(txt("REDE", 12f, DIM, true), 20)
        network(b)
    }

    private fun more(b: LinearLayout) {
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        val upd = card("🔄  Atualização")
        upd.put(txt("Versão instalada: $ver (build ${Updater.currentCode(this)})", 13f, Color.WHITE), 6)
        upd.put(txt("Informe o repositório do GitHub (usuario/repositorio). O app procura a última Release e instala por cima, sem desinstalar.", 12f, DIM), 6)
        val et = EditText(this).apply {
            setText(p.str("repo")); hint = "usuario/repositorio"; setHintTextColor(DIM); setTextColor(Color.WHITE); textSize = 14f
            isSingleLine = true; background = shape(BG, 12); setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { p.setStr("repo", s.toString().trim()) }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        upd.put(et, 10)
        upd.put(btn("Verificar atualização") { checkUpdate(false) }, 10)
        upd.addView(row(Opt("opt_autoupd", "Verificar ao abrir o app", "Avisa quando houver versão nova", false)))

        val bkp = card("💾  Backup das configurações")
        bkp.put(txt("Copie suas configurações antes de reinstalar e cole depois para não perder nada.", 12f, DIM), 6)
        bkp.put(btn("Copiar configurações") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("gamebooster", p.exportJson()))
            Toast.makeText(this, "Configurações copiadas", Toast.LENGTH_SHORT).show() }, 10)
        bkp.put(btn("Colar configurações", false) {
            val t = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() ?: ""
            if (p.importJson(t)) { Toast.makeText(this, "Configurações restauradas", Toast.LENGTH_SHORT).show(); render() }
            else Toast.makeText(this, "A área de transferência não tem configurações válidas", Toast.LENGTH_LONG).show() }, 8)

        val ui = card("🎨  Interface")
        ui.addView(row(Opt("opt_ui_anim", "Animações", "Ao abrir abas, otimizar e entrar no jogo", true)))
        val rst = card("↺  Restaurar")
        rst.put(txt("Desfaz resolução, brilho, clock e outros ajustes aplicados no sistema.", 12f, DIM), 6)
        rst.put(btn("Restaurar ajustes do sistema", false) {
            Thread { Booster.restore(applicationContext, true) }.start()
            Toast.makeText(this, "Ajustes do sistema restaurados", Toast.LENGTH_SHORT).show() }, 10)
        place(b, listOf(upd, bkp, ui, rst))
    }

    private fun checkUpdate(silent: Boolean) {
        val repo = p.str("repo").trim()
        if (!Regex("^[\\w.-]+/[\\w.-]+$").matches(repo)) {
            if (!silent) Toast.makeText(this, "Informe o repositório no formato usuario/repositorio", Toast.LENGTH_LONG).show(); return
        }
        if (!silent) Toast.makeText(this, "Verificando…", Toast.LENGTH_SHORT).show()
        Thread {
            val info = Updater.check(repo)
            runOnUiThread {
                if (info == null) { if (!silent) Toast.makeText(this, "Não encontrei uma Release com APK nesse repositório", Toast.LENGTH_LONG).show() }
                else if (info.code > Updater.currentCode(this)) {
                    AlertDialog.Builder(this).setTitle("Nova versão disponível").setMessage("${info.tag}\n\n${info.notes.take(300)}")
                        .setPositiveButton("Atualizar") { _, _ -> Updater.download(this, info.url) { m -> Toast.makeText(this, m, Toast.LENGTH_LONG).show() } }
                        .setNegativeButton("Depois", null).show()
                } else if (!silent) Toast.makeText(this, "Você já está na versão mais recente", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    // ---------- ações ----------
    private fun startMonitor(pkg: String? = null) {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Permita o overlay primeiro", Toast.LENGTH_SHORT).show(); return }
        startForegroundService(Intent(this, OverlayService::class.java).putExtra("pkg", pkg))
    }

    private fun launch(pkg: String) {
        boostDialog(label(pkg), pkg, { upd -> Booster.apply(this, pkg, effMode(pkg), p) { upd(it) } }) { msg ->
            saveReport(label(pkg), msg)
            startMonitor(pkg)
            packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun gameMenu(pkg: String) {
        AlertDialog.Builder(this).setTitle(label(pkg))
            .setItems(arrayOf("Modo deste jogo", "Compilar para desempenho (Shizuku)", "Limpar cache do jogo (Shizuku)", "Forçar parada (Shizuku)", "Informações do app", "Remover da lista")) { _, w ->
                when (w) {
                    0 -> AlertDialog.Builder(this).setTitle("Modo deste jogo")
                        .setSingleChoiceItems(arrayOf("Usar o modo global") + Booster.MODES, p.int("mode_$pkg", -1) + 1) { d, i -> p.set("mode_$pkg", i - 1); d.dismiss(); render() }.show()
                    1 -> if (!Sh.ready()) Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show() else {
                        Toast.makeText(this, "Compilando… pode levar alguns minutos", Toast.LENGTH_LONG).show()
                        Thread { Booster.compile(pkg); runOnUiThread { Toast.makeText(this, "Compilação concluída", Toast.LENGTH_SHORT).show() } }.start() }
                    2 -> if (!Sh.ready()) Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show()
                        else bgRun("Limpando cache do jogo…") { Sh.exec("rm -rf /sdcard/Android/data/$pkg/cache/*"); "Cache do jogo limpo" }
                    3 -> if (!Sh.ready()) Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show()
                        else bgRun("Encerrando…") { Sh.exec("am force-stop $pkg"); "${label(pkg)} encerrado" }
                    4 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                    else -> { p.games = p.games - pkg; render() }
                }
            }.show()
    }

    private fun modesDialog() {
        AlertDialog.Builder(this).setTitle("Modo de otimização")
            .setSingleChoiceItems(Booster.MODES, p.int("mode", 1)) { d, i ->
                p.set("mode", i); Thread { Booster.apply(this, null, i, p) }.start(); d.dismiss(); render() }.show()
    }

    private fun pick() {
        val raw = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.filter { it != packageName }.distinct()
        val names = raw.associateWith { label(it) }
        val apps = raw.sortedBy { names[it]!!.lowercase() }
        val sel = BooleanArray(apps.size) { apps[it] in p.games }
        AlertDialog.Builder(this).setTitle("Escolha seus jogos")
            .setMultiChoiceItems(apps.map { names[it]!! }.toTypedArray(), sel) { _, i, v -> sel[i] = v }
            .setPositiveButton("OK") { _, _ -> p.games = apps.filterIndexed { i, _ -> sel[i] }.toSet(); render() }.show()
    }
}
