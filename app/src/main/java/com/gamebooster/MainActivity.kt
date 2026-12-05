package com.gamebooster
import android.app.AlertDialog
import android.content.Intent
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
import android.net.Uri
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
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }
    private var physDone = false
    override fun onResume() {
        super.onResume(); render()
        if (Sh.ready() && !physDone) { physDone = true; Thread { if (Booster.refreshPhys(p)) runOnUiThread { render() } }.start() }
    }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); render() }

    /** Logo em código: hexágono com anel de LED RGB girando, como a ventoinha da RedMagic. */
    private inner class Logo(c: android.content.Context) : View(c) {
        private val hexP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = RED; strokeJoin = Paint.Join.ROUND }
        private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        private val led = intArrayOf("#FF2B2B", "#FFE14A", "#20E070", "#4AF0FF", "#2F6BFF", "#FF5CFF", "#FF2B2B").map { Color.parseColor(it) }.toIntArray()
        private var s1: SweepGradient? = null
        private var s2: SweepGradient? = null
        private var ang = 0f
        private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3500; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { ang = it.animatedValue as Float; invalidate() } }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val m = w / 2f
            s1 = SweepGradient(m, m, led, null)
            s2 = SweepGradient(m, m, led.map { (0x5A shl 24) or (it and 0xFFFFFF) }.toIntArray(), null)
        }
        override fun onDraw(cv: Canvas) {
            val k = width / 60f; val m = width / 2f
            fun px(v: Float) = (v - 24) * k
            hexP.strokeWidth = 5 * k
            val hex = floatArrayOf(54f, 28f, 76.5f, 41f, 76.5f, 67f, 54f, 80f, 31.5f, 67f, 31.5f, 41f)
            cv.drawPath(Path().apply { for (i in hex.indices step 2) { if (i == 0) moveTo(px(hex[i]), px(hex[i + 1])) else lineTo(px(hex[i]), px(hex[i + 1])) }; close() }, hexP)
            val mat = Matrix().apply { postRotate(ang, m, m) }
            s1?.setLocalMatrix(mat); s2?.setLocalMatrix(mat)
            glowP.shader = s2; glowP.strokeWidth = 9 * k; cv.drawCircle(m, m, 14 * k, glowP)
            ringP.shader = s1; ringP.strokeWidth = 5 * k; cv.drawCircle(m, m, 14 * k, ringP)
            fillP.color = Color.parseColor("#14141A"); cv.drawCircle(m, m, 10.5f * k, fillP)
            fillP.color = Color.parseColor("#FFD45C"); cv.drawCircle(m, m, 7.5f * k, fillP)
        }
    }

    // ---------- helpers ----------
    private fun land() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: Int, r: Int = 16, stroke: Int = 0) = GradientDrawable().apply {
        setColor(c); cornerRadius = dp(r).toFloat(); if (stroke != 0) setStroke(dp(2), stroke) }
    private fun txt(s: String, sz: Float = 14f, c: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sz; setTextColor(c); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun LinearLayout.put(v: View, top: Int = 12) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    private fun card(title: String? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(CARD); setPadding(dp(16), dp(14), dp(16), dp(14))
        if (title != null) addView(txt(title, 15f, Color.WHITE, true)) }
    private fun btn(label: String, filled: Boolean = true, f: () -> Unit) = txt(label, 14f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(13), 0, dp(13))
        background = shape(if (filled) RED else Color.parseColor("#2A2A33"), 12); setOnClickListener { f() } }
    private fun divider() = View(this).apply { setBackgroundColor(Color.parseColor("#22222A")); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) }
    private fun label(pkg: String) = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
    private fun effMode(pkg: String) = p.int("mode_$pkg", -1).let { if (it < 0) p.int("mode", 0) else it }

    private fun row(o: Opt): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        l.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(txt(o.t, 15f)); addView(txt(o.s + if (o.sh) " · requer Shizuku" else "", 12f, DIM)) }, LinearLayout.LayoutParams(0, -2, 1f))
        l.addView(Switch(this).apply { isChecked = p.on(o.k, o.d); thumbTintList = ColorStateList.valueOf(RED)
            setOnCheckedChangeListener { _, v -> p.set(o.k, v) } })
        return l
    }

    private fun group(title: String, opts: List<Opt>, extra: (LinearLayout) -> Unit = {}): LinearLayout {
        val c = card(title)
        opts.forEachIndexed { i, o -> if (i > 0) c.addView(divider()); c.addView(row(o)) }
        extra(c); return c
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
        rail.addView(Logo(this), LinearLayout.LayoutParams(dp(52), dp(52)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        listOf(Triple("🎮", "Jogos", 0), Triple("⚡", "Turbo", 1), Triple("📊", "Monitor", 2)).forEach { (ic, n, i) ->
            rail.put(navItem(i, ic, n) { tab = i; render() }, 10) }
        rail.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        rail.put(navItem(-1, "↺", "Restaurar") {
            Thread { Booster.restore(applicationContext, true) }.start()
            Toast.makeText(this, "Ajustes do sistema restaurados", Toast.LENGTH_SHORT).show() }, 0)
        root.addView(rail, LinearLayout.LayoutParams(dp(if (land()) 96 else 78), -1))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(4))
            addView(txt("GAME SPACE", 24f, RED, true)); addView(txt("Game Turbo  ·  ${Booster.MODES[p.int("mode", 0)]}", 12f, DIM)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(20)) }
        when (tab) { 0 -> home(body); 1 -> turbo(body); else -> monitor(body) }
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

        val seg = LinearLayout(this).apply {
            background = shape(CARD, 14)
            Booster.MODES.forEachIndexed { i, n ->
                val sel = p.int("mode", 0) == i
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
        addView(ImageView(this@MainActivity).apply { try { setImageDrawable(packageManager.getApplicationIcon(pkg)) } catch (e: Exception) {} }, LinearLayout.LayoutParams(dp(72), dp(72)))
        addView(txt(label(pkg), 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val o = p.int("mode_$pkg", -1)
        addView(txt(if (o >= 0) "● ${Booster.MODES[o]}" else Booster.MODES[effMode(pkg)], 11f, if (o >= 0) RED else DIM).apply { gravity = Gravity.CENTER; maxLines = 1 })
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
            group("Desempenho", listOf(
                Opt("opt_ram", "Liberar RAM", "Encerra apps em segundo plano", true),
                Opt("opt_kill", "Encerramento profundo", "Mata processos em cache (am kill-all)", true, true),
                Opt("opt_cache", "Limpar cache do sistema", "Libera armazenamento ao iniciar", false, true),
                Opt("opt_awake", "Tela sempre ligada", "Evita apagar a tela na partida", true),
                Opt("opt_autoclean", "Limpar RAM a cada 5 min", "Mantém a memória livre durante a partida", false))),
            group("Rede e notificações", listOf(
                Opt("opt_dnd", "Bloquear notificações", "Não perturbe durante o jogo", true),
                Opt("opt_wifi", "Wi-Fi de baixa latência", "Reduz o ping em jogos online", true),
                Opt("opt_data", "Bloquear dados em segundo plano", "Economia de dados durante o jogo", false, true),
                Opt("opt_scan", "Parar varreduras Wi-Fi/Bluetooth", "Menos atividade em segundo plano", false, true))),
            group("Tela e sistema", listOf(
                Opt("opt_brightness", "Travar brilho automático", "Desliga o brilho adaptativo", false, true),
                Opt("opt_brlimit", "Limitar brilho", "Menos calor e consumo", false, true),
                Opt("opt_res", "Reduzir resolução", "Menos carga na GPU · pode reiniciar apps abertos", false, true),
                Opt("opt_anim", "Zerar animações do sistema", "Interface mais leve", false, true),
                Opt("opt_loc", "Desligar localização", "Menos processos em segundo plano", false, true),
                Opt("opt_blur", "Desativar desfoque de janelas", "Menos carga na GPU (Android 12+)", false, true))) {
                bar(it, "Brilho no jogo", "bright", 100, 50, 10, "%"); resBar(it) },
            group("Temperatura", listOf(Opt("opt_temp", "Alerta de temperatura", "Monitor fica vermelho ao esquentar", true),
                Opt("opt_thermal", "Proteção térmica", "Volta ao Equilíbrio se esquentar por 30 s no modo máximo", false))) {
                bar(it, "Limite", "tempmax", 50, 42, 36, "°C") }))
    }

    // ---------- aba Monitor ----------
    private fun monitor(b: LinearLayout) {
        val a = card("Aparência")
        bar(a, "Tamanho do texto", "size", 24, 12, 8, "sp"); bar(a, "Opacidade do fundo", "alpha", 100, 60, 0, "%")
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
            group("Métricas", listOf(
                Opt("m_fps", "FPS", "Real do jogo com Shizuku", true),
                Opt("m_cpuload", "Uso da CPU", "Percentual real", true, true),
                Opt("m_gpu", "Uso da GPU", "Depende do aparelho", true, true),
                Opt("m_cpu", "Frequência da CPU", "Em MHz", true),
                Opt("m_ram", "RAM livre", "Em MB", true),
                Opt("m_temp", "Temperatura", "Da bateria", true),
                Opt("m_bat", "Bateria", "Nível", true))), a, act))
    }

    // ---------- ações ----------
    private fun startMonitor(pkg: String? = null) {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Permita o overlay primeiro", Toast.LENGTH_SHORT).show(); return }
        startForegroundService(Intent(this, OverlayService::class.java).putExtra("pkg", pkg))
    }

    private fun launch(pkg: String) {
        Toast.makeText(this, "Otimizando…", Toast.LENGTH_SHORT).show()
        Thread {
            val msg = Booster.apply(this, pkg, effMode(pkg), p)
            runOnUiThread {
                startMonitor(pkg)
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun gameMenu(pkg: String) {
        AlertDialog.Builder(this).setTitle(label(pkg))
            .setItems(arrayOf("Modo deste jogo", "Compilar para desempenho (Shizuku)", "Remover da lista")) { _, w ->
                when (w) {
                    0 -> AlertDialog.Builder(this).setTitle("Modo deste jogo")
                        .setSingleChoiceItems(arrayOf("Usar o modo global") + Booster.MODES, p.int("mode_$pkg", -1) + 1) { d, i -> p.set("mode_$pkg", i - 1); d.dismiss(); render() }.show()
                    1 -> if (!Sh.ready()) Toast.makeText(this, "Requer Shizuku", Toast.LENGTH_SHORT).show() else {
                        Toast.makeText(this, "Compilando… pode levar alguns minutos", Toast.LENGTH_LONG).show()
                        Thread { Booster.compile(pkg); runOnUiThread { Toast.makeText(this, "Compilação concluída", Toast.LENGTH_SHORT).show() } }.start() }
                    else -> { p.games = p.games - pkg; render() }
                }
            }.show()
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
