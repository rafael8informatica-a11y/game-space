package com.gamebooster
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : android.app.Activity() {
    private lateinit var p: Prefs
    private lateinit var root: LinearLayout
    private var tab = 0
    private val RED = Color.parseColor("#E4002B")
    private val BG = Color.parseColor("#0A0A0D")
    private val CARD = Color.parseColor("#16161C")
    private val DIM = Color.parseColor("#9A9AA5")

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); p = Prefs(this); Sh.onPerm { runOnUiThread { render() } }
        window.statusBarColor = BG; window.navigationBarColor = Color.parseColor("#111116")
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }
    override fun onResume() { super.onResume(); render() }

    // ---------- helpers de UI ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(c: Int, r: Int = 16, stroke: Int = 0) = GradientDrawable().apply {
        setColor(c); cornerRadius = dp(r).toFloat(); if (stroke != 0) setStroke(dp(2), stroke) }
    private fun txt(s: String, sz: Float = 14f, c: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sz; setTextColor(c); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun LinearLayout.put(v: View, top: Int = 12) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    private fun card(title: String? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(CARD); setPadding(dp(16), dp(14), dp(16), dp(14))
        if (title != null) addView(txt(title, 15f, Color.WHITE, true))
    }
    private fun btn(label: String, filled: Boolean = true, f: () -> Unit) = txt(label, 14f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(0, dp(13), 0, dp(13))
        background = shape(if (filled) RED else Color.parseColor("#2A2A33"), 12); setOnClickListener { f() } }
    private fun divider() = View(this).apply { setBackgroundColor(Color.parseColor("#22222A")); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) }
    private fun label(pkg: String) = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
    private fun effMode(pkg: String): Int = p.int("mode_$pkg", -1).let { if (it < 0) p.int("mode", 0) else it }

    private fun row(title: String, sub: String, key: String, def: Boolean, needSh: Boolean = false): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        l.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(txt(title, 15f)); addView(txt(sub + if (needSh) " · requer Shizuku" else "", 12f, DIM)) }, LinearLayout.LayoutParams(0, -2, 1f))
        l.addView(Switch(this).apply { isChecked = p.on(key, def); thumbTintList = ColorStateList.valueOf(RED)
            setOnCheckedChangeListener { _, v -> p.set(key, v) } })
        return l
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

    // ---------- estrutura ----------
    private fun render() {
        root.removeAllViews()
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(36), dp(20), dp(8))
            addView(txt("GAME SPACE", 28f, RED, true)); addView(txt("Game Turbo  ·  ${Booster.MODES[p.int("mode", 0)]}", 13f, DIM)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(20)) }
        when (tab) { 0 -> home(body); 1 -> turbo(body); else -> monitor(body) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(LinearLayout(this).apply {
            setBackgroundColor(Color.parseColor("#111116"))
            listOf("🎮  Jogos", "⚡  Turbo", "📊  Monitor").forEachIndexed { i, n ->
                addView(txt(n, 13f, if (tab == i) RED else DIM, tab == i).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(16))
                    setOnClickListener { tab = i; render() } }, LinearLayout.LayoutParams(0, -2, 1f)) } })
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
        b.put(chips, 4)

        val c = card("Modo de desempenho")
        c.put(LinearLayout(this).apply {
            background = shape(BG, 12)
            Booster.MODES.forEachIndexed { i, n ->
                val sel = p.int("mode", 0) == i
                addView(txt(n.replace("Desempenho máximo", "Máximo"), 13f, Color.WHITE, sel).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); if (sel) background = shape(RED, 12)
                    setOnClickListener { p.set("mode", i); Thread { Booster.apply(this@MainActivity, null, i, p) }.start(); render() } },
                    LinearLayout.LayoutParams(0, -2, 1f)) } }, 10)
        b.put(c, 14)

        b.put(txt("Meus jogos", 16f, Color.WHITE, true), 20)
        b.put(txt("Toque para otimizar e abrir · segure para opções", 12f, DIM), 2)
        val tiles = p.games.toList().map { gameTile(it) } + addTile()
        tiles.chunked(3).forEach { r ->
            val row = LinearLayout(this)
            r.forEach { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
            repeat(3 - r.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            b.put(row, 6)
        }
    }

    private fun gameTile(pkg: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = shape(CARD); setPadding(dp(6), dp(14), dp(6), dp(12))
        addView(ImageView(this@MainActivity).apply { try { setImageDrawable(packageManager.getApplicationIcon(pkg)) } catch (e: Exception) {} },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(txt(label(pkg), 11f).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val o = p.int("mode_$pkg", -1)
        if (o >= 0) addView(txt("● ${Booster.MODES[o]}", 10f, RED, true).apply { gravity = Gravity.CENTER; maxLines = 1 })
        setOnClickListener { launch(pkg) }
        setOnLongClickListener { gameMenu(pkg); true }
    }

    private fun addTile() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = shape(CARD, 16, Color.parseColor("#2A2A33")); setPadding(dp(6), dp(14), dp(6), dp(12))
        addView(txt("+", 34f, RED, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(txt("Adicionar", 11f, DIM).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        setOnClickListener { pick() }
    }

    // ---------- aba Turbo ----------
    private fun turbo(b: LinearLayout) {
        val c = card("Game Turbo")
        val items = listOf(
            arrayOf("opt_ram", "Liberar RAM", "Encerra apps em segundo plano ao iniciar", "1", "0"),
            arrayOf("opt_dnd", "Bloquear notificações", "Não perturbe durante o jogo", "1", "0"),
            arrayOf("opt_awake", "Tela sempre ligada", "Evita apagar a tela na partida", "1", "0"),
            arrayOf("opt_wifi", "Wi-Fi de baixa latência", "Reduz o ping em jogos online", "1", "0"),
            arrayOf("opt_temp", "Alerta de temperatura", "Monitor fica vermelho ao esquentar", "1", "0"),
            arrayOf("opt_brightness", "Travar brilho automático", "Desliga o brilho adaptativo", "0", "1"),
            arrayOf("opt_anim", "Zerar animações do sistema", "Interface mais leve durante o jogo", "0", "1"),
            arrayOf("opt_cache", "Limpar cache do sistema", "Libera armazenamento ao iniciar", "0", "1"))
        items.forEachIndexed { i, a -> if (i > 0) c.addView(divider()); c.addView(row(a[1], a[2], a[0], a[3] == "1", a[4] == "1")) }
        bar(c, "Limite de temperatura", "tempmax", 50, 42, 36, "°C")
        b.put(c, 10)
        val a = card("Atalhos do painel flutuante")
        a.addView(txt("Toque no monitor durante o jogo para trocar de modo, limpar a RAM, capturar ou gravar a tela (captura e gravação exigem Shizuku).", 12f, DIM))
        b.put(a, 12)
    }

    // ---------- aba Monitor ----------
    private fun monitor(b: LinearLayout) {
        val m = card("Métricas")
        listOf("m_fps" to "FPS", "m_cpu" to "Frequência da CPU", "m_ram" to "RAM livre", "m_temp" to "Temperatura", "m_bat" to "Bateria")
            .forEachIndexed { i, (k, n) -> if (i > 0) m.addView(divider()); m.addView(row(n, "Mostrar no monitor", k, true)) }
        b.put(m, 10)
        val a = card("Aparência")
        bar(a, "Tamanho do texto", "size", 24, 12, 8, "sp"); bar(a, "Opacidade do fundo", "alpha", 100, 60, 0, "%")
        a.put(txt("Cor", 13f, DIM), 14)
        a.put(LinearLayout(this).apply {
            Prefs.COLORS.forEachIndexed { i, col ->
                addView(View(this@MainActivity).apply { background = shape(col, 20, if (p.int("color", 0) == i) Color.WHITE else Color.TRANSPARENT)
                    setOnClickListener { p.set("color", i); render() } }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) }) } }, 6)
        b.put(a, 12)
        b.put(btn("Testar monitor") { startMonitor() }, 14)
        b.put(btn("Parar e restaurar", false) { startService(Intent(this, OverlayService::class.java).setAction("STOP")) }, 8)
        b.put(btn("Redefinir posição", false) { p.set("x", 20); p.set("y", 100) }, 8)
    }

    // ---------- ações ----------
    private fun startMonitor(pkg: String? = null) {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Permita o overlay primeiro", Toast.LENGTH_SHORT).show(); return }
        stopService(Intent(this, OverlayService::class.java))
        startForegroundService(Intent(this, OverlayService::class.java).putExtra("pkg", pkg))
    }

    private fun launch(pkg: String) {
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
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.filter { it != packageName }.distinct().sortedBy { label(it).lowercase() }
        val sel = BooleanArray(apps.size) { apps[it] in p.games }
        AlertDialog.Builder(this).setTitle("Escolha seus jogos")
            .setMultiChoiceItems(apps.map { label(it) }.toTypedArray(), sel) { _, i, v -> sel[i] = v }
            .setPositiveButton("OK") { _, _ -> p.games = apps.filterIndexed { i, _ -> sel[i] }.toSet(); render() }.show()
    }
}
