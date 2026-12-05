package com.gamebooster
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*

class MainActivity : android.app.Activity() {
    private lateinit var p: Prefs
    private lateinit var root: LinearLayout

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); p = Prefs(this); Sh.onPerm { runOnUiThread { render() } }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 60, 40, 40); setBackgroundColor(Color.parseColor("#0D0D12")) }
        setContentView(ScrollView(this).apply { addView(root) })
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }
    override fun onResume() { super.onResume(); render() }

    private fun t(txt: String, sz: Float = 14f, c: Int = Color.WHITE) = TextView(this).apply { text = txt; textSize = sz; setTextColor(c); setPadding(0, 20, 0, 8) }
    private fun b(txt: String, f: () -> Unit) = Button(this).apply { text = txt; setOnClickListener { f() } }
    private fun sw(label: String, key: String, def: Boolean = true) = Switch(this).apply {
        text = label; setTextColor(Color.WHITE); isChecked = p.on(key, def); setOnCheckedChangeListener { _, v -> p.set(key, v) } }
    private fun bar(label: String, key: String, max: Int, def: Int, min: Int = 0) {
        root.addView(t(label, 13f, Color.LTGRAY))
        root.addView(SeekBar(this).apply { this.max = max - min; progress = p.int(key, def) - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { p.set(key, v + min) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {} }) })
    }
    private fun label(pkg: String) = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }

    private fun render() {
        root.removeAllViews()
        root.addView(t("GAME SPACE", 26f, Prefs.COLORS[0]))
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (!Settings.canDrawOverlays(this)) root.addView(b("Permitir overlay (obrigatório)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) })
        if (!nm.isNotificationPolicyAccessGranted) root.addView(b("Permitir Não Perturbe") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })

        root.addView(t("Shizuku: " + when { !Sh.running() -> "não está rodando (abra o app Shizuku e inicie)"; !Sh.ready() -> "sem permissão"; else -> "ativo ✓ (FPS real e modos do sistema)" }, 14f, Color.LTGRAY))
        if (Sh.running() && !Sh.ready()) root.addView(b("Conceder permissão Shizuku") { Sh.request() })
        root.addView(t("Modo de desempenho", 18f))
        Booster.MODES.forEachIndexed { i, n -> root.addView(b((if (p.int("mode", 0) == i) "●  " else "○  ") + n) {
            p.set("mode", i); Thread { Booster.apply(this, null, i, p) }.start(); render() }) }

        root.addView(t("Meus jogos", 18f))
        p.games.forEach { pkg -> root.addView(b("▶  ${label(pkg)}  (otimizar e abrir)") { launch(pkg) }) }
        root.addView(b("+ Adicionar jogos") { pick() })

        root.addView(t("Otimizações", 18f))
        root.addView(sw("Liberar RAM (encerra apps em segundo plano)", "opt_ram"))
        root.addView(sw("Não perturbar durante o jogo", "opt_dnd"))
        root.addView(sw("Tela sempre ligada (via overlay)", "opt_awake"))

        root.addView(t("Monitor de desempenho", 18f))
        root.addView(sw("FPS (taxa de quadros da tela)", "m_fps")); root.addView(sw("Frequência da CPU", "m_cpu"))
        root.addView(sw("RAM livre", "m_ram")); root.addView(sw("Temperatura", "m_temp")); root.addView(sw("Bateria", "m_bat"))
        bar("Tamanho do texto", "size", 24, 12, 8); bar("Opacidade do fundo (%)", "alpha", 100, 60)
        root.addView(b("Cor: ${p.int("color", 0) + 1}/${Prefs.COLORS.size}") { p.set("color", (p.int("color", 0) + 1) % Prefs.COLORS.size); render() })
        root.addView(b("Redefinir posição do monitor (arraste-o na tela)") { p.set("x", 20); p.set("y", 100) })
        root.addView(b("Testar monitor") { startMonitor() })
        root.addView(b("Parar monitor e restaurar") { startService(Intent(this, OverlayService::class.java).setAction("STOP")) })
    }

    private fun startMonitor(pkg: String? = null) {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Permita o overlay primeiro", Toast.LENGTH_SHORT).show(); return }
        stopService(Intent(this, OverlayService::class.java)) // aplica personalização nova
        startForegroundService(Intent(this, OverlayService::class.java).putExtra("pkg", pkg))
    }

    private fun launch(pkg: String) {
        Thread {
            val msg = Booster.apply(this, pkg, p.int("mode", 0), p)
            runOnUiThread {
                startMonitor(pkg)
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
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
