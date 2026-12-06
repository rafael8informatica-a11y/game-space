package com.gamebooster
import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** Duas janelas flutuantes independentes: o monitor de desempenho (texto) e o botão circular com a logo (modos e atalhos). */
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var pf: Prefs
    private lateinit var pm: PowerManager
    private var tv: TextView? = null
    private var mLp: WindowManager.LayoutParams? = null
    private var bubble: LinearLayout? = null
    private lateinit var bLp: WindowManager.LayoutParams
    private var logo: LogoView? = null
    private var panel: LinearLayout? = null
    private class Side(val left: Boolean, val handle: EdgeHandle, val col: LinearLayout, val scroll: ScrollView, val root: LinearLayout, val lp: WindowManager.LayoutParams) {
        var open = false
        var offY = 0
    }
    private var sideL: Side? = null
    private var sideR: Side? = null
    private val resSteps = intArrayOf(100, 85, 70, 50)
    private var resIdx = 0
    private val briSteps = intArrayOf(30, 60, 100)
    private var briIdx = 2
    private var offX = 0
    private var offY = 0
    private var wl: WifiManager.WifiLock? = null
    private var pkg: String? = null
    private var layer: String? = null
    private var baseColor = Color.WHITE
    private var last = ""
    private var job: ScheduledFuture<*>? = null
    private var lastProbe = 0L
    private var lastClean = SystemClock.elapsedRealtime()
    private var hotSince = 0L
    @Volatile private var realFps = -1
    @Volatile private var pingMs = -1
    @Volatile private var rxKb = 0L
    @Volatile private var txKb = 0L
    private var netTick = 0
    @Volatile private var batLevel = 0
    @Volatile private var batTemp = 0.0
    @Volatile private var batMv = 0
    private var batReg = false
    private var minFps = Int.MAX_VALUE
    private var sessionStart = SystemClock.elapsedRealtime()
    private var startMs = SystemClock.elapsedRealtime()
    private val ws = Regex("\\s+")
    private val digits = Regex("\\d+")
    private val bm by lazy { getSystemService(BatteryManager::class.java) }
    private val batRx = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { readBat(i) } }
    private var lastRx = -1L
    private var lastTx = 0L
    private var lastT = 0L
    @Volatile private var cpuPct = -1
    @Volatile private var gpuPct = -1
    @Volatile private var hot = false
    @Volatile private var observing = false
    private val frames = AtomicInteger()
    private var pTotal = 0L
    private var pIdle = 0L
    private val h = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadScheduledExecutor()
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            if (realFps >= 0 || !pf.on("m_fps") || tv == null) { observing = false; return }
            frames.incrementAndGet(); Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onBind(i: Intent?) = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = h.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        flushTime(); pkg = i?.getStringExtra("pkg"); sessionStart = SystemClock.elapsedRealtime()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("gb", "Game Booster", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "gb").setContentTitle("Game Turbo ativo")
            .setSmallIcon(android.R.drawable.ic_menu_info_details).build())
        teardown(); show(); return START_NOT_STICKY
    }

    // ---------- janelas ----------
    private fun params(x: Int, y: Int, bubbleWin: Boolean = false): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (bubbleWin) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (pf.on("opt_awake")) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        return WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }
    }

    /** Arrasta a janela [target] ao mexer em [v]; um toque sem arrastar chama [onTap]. */
    private fun drag(v: View, target: View, p: WindowManager.LayoutParams, kx: String, ky: String, canDrag: () -> Boolean = { true }, lockX: Boolean = false, onTap: () -> Unit) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = p.x; oy = p.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if ((abs(dx) > 10 || abs(dy) > 10) && canDrag()) moved = true
                    if (moved) { if (!lockX) p.x = ox + dx; p.y = oy + dy; wm.updateViewLayout(target, p) }
                }
                MotionEvent.ACTION_UP -> if (moved) { if (!lockX) pf.set(kx, p.x); pf.set(ky, p.y) } else onTap()
            }
            true
        }
    }

    private fun show() {
        if (tv != null || bubble != null) return
        wm = getSystemService(WindowManager::class.java); pf = Prefs(this); pm = getSystemService(PowerManager::class.java)
        baseColor = Prefs.COLORS[pf.int("color", 0)]
        registerReceiver(batRx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { readBat(it) }; batReg = true
        if (pf.on("opt_monitor")) showMonitor()
        if (pf.on("opt_bubble", false)) showBubble()
        if (pf.on("opt_sides")) { sideL = showSide(true); sideR = showSide(false) }
        clampAll(); clampSides()
        if (pf.on("opt_wifi")) try {
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wl = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(mode, "gb").also { it.acquire() }
        } catch (_: Exception) {}
        job = bg.scheduleWithFixedDelay({ work() }, 0, pf.int("mrate", 1000).toLong(), TimeUnit.MILLISECONDS)
    }

    private fun showMonitor() {
        val t = TextView(this).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = pf.int("size", 14).toFloat(); setTextColor(baseColor)
            background = GradientDrawable().apply { setColor(Color.argb(pf.int("alpha", 60) * 255 / 100, 0, 0, 0)); cornerRadius = dp(10).toFloat() }
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val p = params(pf.int("x", 20), pf.int("y", 100)); mLp = p; tv = t
        wm.addView(t, p); drag(t, t, p, "x", "y") {}
    }

    private fun showBubble() {
        val l = LogoView(this, false, true); logo = l
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; minimumWidth = dp(320)
            background = GradientDrawable().apply { setColor(Color.argb(238, 13, 13, 18)); cornerRadius = dp(14).toFloat() }
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(l, LinearLayout.LayoutParams(dp(56), dp(56))); addView(panel, LinearLayout.LayoutParams(dp(320), -2)) }
        bubble = b; bLp = params(pf.int("bx", 20), pf.int("by", 320), true)
        // Toque fora do painel aberto fecha o painel.
        b.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE && panel?.visibility == View.VISIBLE) togglePanel(); false }
        wm.addView(b, bLp); drag(l, b, bLp, "bx", "by", { panel?.visibility != View.VISIBLE }) { togglePanel() }
    }

    /** Abre/fecha o painel mantendo-o sempre dentro da tela (desloca para a esquerda ou abre para cima quando falta espaço). */
    private fun togglePanel() {
        val pn = panel ?: return; val b = bubble ?: return; val l = logo ?: return
        val open = pn.visibility != View.VISIBLE
        fun size() = LinearLayout.LayoutParams(dp(56), dp(56))
        b.removeAllViews()
        if (open) {
            fillPanel(); pn.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val pw = pn.measuredWidth; val ph = pn.measuredHeight
            val w = resources.displayMetrics.widthPixels; val hh = resources.displayMetrics.heightPixels
            val up = bLp.y + dp(56) + ph > hh
            val nx = bLp.x.coerceIn(0, maxOf(0, w - maxOf(pw, dp(56))))
            val ny = if (up) (bLp.y - ph).coerceAtLeast(0) else bLp.y
            offX = nx - bLp.x; offY = ny - bLp.y; bLp.x = nx; bLp.y = ny
            if (up) { b.addView(pn, LinearLayout.LayoutParams(dp(320), -2)); b.addView(l, size()) } else { b.addView(l, size()); b.addView(pn, LinearLayout.LayoutParams(dp(320), -2)) }
            pn.visibility = View.VISIBLE
        } else {
            bLp.x -= offX; bLp.y -= offY; offX = 0; offY = 0
            b.addView(l, size()); b.addView(pn, LinearLayout.LayoutParams(dp(320), -2)); pn.visibility = View.GONE
        }
        wm.updateViewLayout(b, bLp)
    }

    private fun chip(label: String, sel: Boolean, f: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 14f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; maxLines = 1
        setPadding(dp(12), dp(15), dp(12), dp(15))
        background = GradientDrawable().apply { setColor(Color.parseColor(if (sel) "#E4002B" else "#2A2A33")); cornerRadius = dp(10).toFloat() }
        setOnClickListener { f() }
    }

    private fun rowOf(vararg v: View) = LinearLayout(this).apply {
        v.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) } }

    /** Atalhos disponíveis (respeitam as escolhas feitas na aba Monitor). */
    private fun action(key: String): View? {
        if (!pf.on(key)) return null
        return when (key) {
            "qa_ping" -> chip("Ping", false) { Thread { toast("Ping: " + Booster.ping(Prefs.HOSTS[pf.int("pinghost", 0)], 3)) }.start() }
            "qa_cache" -> chip("Cache", false) { Thread { toast(Booster.clearCaches()) }.start() }
            "qa_ram" -> chip("RAM", false) { Thread { toast(Booster.kill(this, pkg, true)) }.start() }
            "qa_shot" -> chip("Captura", false) { shell(false) }
            "qa_rec" -> chip("Gravar", false) { shell(true) }
            "qa_res" -> chip("Res ${resSteps[resIdx]}%", resIdx != 0) {
                resIdx = (resIdx + 1) % resSteps.size; val v = resSteps[resIdx]
                Thread { toast(Booster.setResolution(this, pf, v)); h.post { refresh() } }.start() }
            "qa_bri" -> chip("Brilho ${briSteps[briIdx]}%", false) {
                briIdx = (briIdx + 1) % briSteps.size; val v = briSteps[briIdx]
                Thread { toast(Booster.setBrightness(pf, v)); h.post { refresh() } }.start() }
            "qa_clock" -> chip(if (Booster.clocksActive(pf)) "Clock MÁX ✓" else "Clock máx", Booster.clocksActive(pf)) {
                Thread { toast(Booster.toggleClocks(this, pf)); h.post { refresh() } }.start() }
            "qa_dnd" -> chip("Não perturbe", false) { Thread { toast(Booster.toggleDnd(this)) }.start() }
            else -> null
        }
    }

    private fun refresh() {
        fillPanel(); sideL?.let { if (it.open) fillSide(it) }; sideR?.let { if (it.open) fillSide(it) }
    }

    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 12f; setTextColor(Color.parseColor("#9A9AA5")); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(4), 0, 0, dp(4)) }

    private fun modeChip(i: Int, act: Int) = chip(Booster.MODES[i].replace("Desempenho máximo", "Máximo"), act == i) {
        Thread { val m = Booster.apply(this, pkg, i, pf); toast(m); h.post { refresh() } }.start() }

    /** Painel do botão circular (opcional). */
    private fun fillPanel() {
        val pn = panel ?: return; pn.removeAllViews()
        val act = pf.int("active", pf.int("mode", 1))
        pn.addView(title("MODOS DE OTIMIZAÇÃO"))
        pn.addView(rowOf(*Booster.MODES.indices.map { modeChip(it, act) }.toTypedArray()))
        val chips = ArrayList<View>()
        listOf("qa_ping", "qa_cache", "qa_ram", "qa_shot", "qa_rec", "qa_res", "qa_bri", "qa_clock", "qa_dnd").forEach { action(it)?.let { c -> chips += c } }
        chips += chip("Fechar", false) { stopSelf() }
        chips.chunked(3).forEach { r -> pn.addView(rowOf(*r.toTypedArray())) }
    }

    // ---------- menus laterais com triângulo na borda ----------
    private fun showSide(left: Boolean): Side {
        val handle = EdgeHandle(this, left)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(12)) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; visibility = View.GONE
            background = GradientDrawable().apply { setColor(Color.argb(242, 13, 13, 18)); cornerRadius = dp(14).toFloat() }
            addView(col) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val hp = LinearLayout.LayoutParams(dp(28), dp(80))
        val sp = LinearLayout.LayoutParams(dp(220), -2)
        if (left) { root.addView(scroll, sp); root.addView(handle, hp) } else { root.addView(handle, hp); root.addView(scroll, sp) }
        val key = if (left) "ly" else "ry"
        val lp = params(0, pf.int(key, resources.displayMetrics.heightPixels / 3), true).apply { gravity = (if (left) Gravity.START else Gravity.END) or Gravity.TOP }
        val s = Side(left, handle, col, scroll, root, lp)
        root.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE && s.open) toggleSide(s); false }
        wm.addView(root, lp)
        drag(handle, root, lp, key, key, { !s.open }, true) { toggleSide(s) }
        return s
    }

    private fun toggleSide(s: Side) {
        val hh = resources.displayMetrics.heightPixels
        if (!s.open) {
            fillSide(s); s.scroll.visibility = View.VISIBLE
            s.scroll.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val ph = minOf(s.scroll.measuredHeight, hh - dp(24)).coerceAtLeast(dp(80))
            val ny = s.lp.y.coerceIn(0, maxOf(0, hh - ph))
            s.offY = ny - s.lp.y; s.lp.y = ny; s.open = true; s.handle.open = true
        } else {
            s.lp.y -= s.offY; s.offY = 0; s.scroll.visibility = View.GONE; s.open = false; s.handle.open = false
        }
        wm.updateViewLayout(s.root, s.lp)
    }

    /** Esquerda: modos de desempenho (+ resolução e brilho). Direita: ferramentas. */
    private fun fillSide(s: Side) {
        val col = s.col; col.removeAllViews()
        val act = pf.int("active", pf.int("mode", 1))
        fun full(v: View) = col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        if (s.left) {
            col.addView(title("DESEMPENHO"))
            Booster.MODES.indices.forEach { full(modeChip(it, act)) }
            listOf("qa_res", "qa_bri", "qa_clock").forEach { k -> action(k)?.let { full(it) } }
        } else {
            col.addView(title("FERRAMENTAS"))
            listOf("qa_ram", "qa_cache", "qa_ping", "qa_shot", "qa_rec", "qa_dnd").mapNotNull { action(it) }.chunked(2).forEach { r -> full(rowOf(*r.toTypedArray())) }
            full(chip("Fechar", false) { stopSelf() })
        }
    }

    private fun clampSides() {
        val hh = resources.displayMetrics.heightPixels
        for ((s, k) in listOf(sideL to "ly", sideR to "ry")) if (s != null && !s.open) {
            s.lp.y = pf.int(k, hh / 3).coerceIn(0, maxOf(0, hh - dp(80))); wm.updateViewLayout(s.root, s.lp)
        }
    }

    private fun shell(rec: Boolean) {
        if (!Sh.ready()) { toast("Requer Shizuku"); return }
        if (rec) toast("Gravando por até 3 minutos…")
        Thread { toast(Booster.capture(rec)) }.start()
    }

    // ---------- monitor ----------
    private fun work() {
        try {
            if (!pm.isInteractive) return
            if (tv != null) {
                pollShell(); pollNet()
                if (realFps < 0 && pf.on("m_fps") && !observing) h.post { observing = true; Choreographer.getInstance().postFrameCallback(frameCb) }
            }
            extras()
            val t = build()
            if (tv != null && t != last) {
                last = t; val col = if (hot) Color.parseColor("#FF3B30") else baseColor
                h.post { tv?.text = t; tv?.setTextColor(col) }
            }
        } catch (_: Exception) {}
    }

    private fun pollShell() {
        val fps = pf.on("m_fps"); val cpu = pf.on("m_cpuload"); val gpu = pf.on("m_gpu")
        if (!Sh.ready() || !(fps || cpu || gpu)) { realFps = -1; cpuPct = -1; gpuPct = -1; return }
        val pk = pkg
        if (fps && pk != null && layer == null) findLayer(pk)
        val l = layer.takeIf { fps }
        val cmd = (if (cpu) "head -n1 /proc/stat" else "echo") + "; " +
            (if (gpu) "echo GPU:\$(cat /sys/kernel/ged/hal/gpu_utilization /sys/devices/platform/*mali*/utilisation 2>/dev/null | head -n1)" else "echo") +
            (if (l != null) "; dumpsys SurfaceFlinger --latency '$l'" else "")
        val lines = Sh.exec(cmd).lines()
        if (cpu) {
            val c = lines.getOrNull(0)?.takeIf { it.startsWith("cpu") }?.trim()?.split(ws)?.drop(1)?.mapNotNull { it.toLongOrNull() }
            if (c != null && c.size >= 5) {
                val total = c.take(8).sum(); val idle = c[3] + c[4]
                if (pTotal > 0 && total > pTotal) cpuPct = (100 * ((total - pTotal) - (idle - pIdle)) / (total - pTotal)).toInt().coerceIn(0, 100)
                pTotal = total; pIdle = idle
            }
        } else cpuPct = -1
        gpuPct = if (gpu) digits.find(lines.getOrNull(1)?.removePrefix("GPU:") ?: "")?.value?.toIntOrNull()?.takeIf { it in 0..100 } ?: -1 else -1
        if (l == null) { realFps = -1; return }
        val ts = lines.drop(3).mapNotNull { it.trim().split(ws).getOrNull(1)?.toLongOrNull() }.filter { it > 0 && it != Long.MAX_VALUE }
        if (ts.isEmpty()) { layer = null; realFps = -1; return }
        val newest = ts.max(); realFps = ts.count { it > newest - 1_000_000_000L }; if (realFps in 1 until minFps) minFps = realFps
    }

    /** Velocidade da rede e ping (só o que está ligado no monitor). */
    private fun pollNet() {
        if (pf.on("m_net")) {
            val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes(); val t = SystemClock.elapsedRealtime()
            if (lastRx >= 0 && t > lastT) { rxKb = (rx - lastRx) * 1000 / (t - lastT) / 1024; txKb = (tx - lastTx) * 1000 / (t - lastT) / 1024 }
            lastRx = rx; lastTx = tx; lastT = t
        }
        if (pf.on("m_ping") && (pf.int("mrate", 1000) >= 2000 || netTick++ % 3 == 0)) pingMs = Booster.pingOnce(Prefs.HOSTS[pf.int("pinghost", 0)])
    }

    private fun rate(k: Long) = if (k >= 1024) "%.1f MB/s".format(k / 1024.0) else "$k KB/s"

    private fun findLayer(pk: String) {
        val now = SystemClock.elapsedRealtime(); if (now - lastProbe < 4000) return; lastProbe = now
        val ls = Sh.exec("dumpsys SurfaceFlinger --list").lines().map { it.trim() }.filter { it.contains(pk) }
        val cands = ls.sortedBy { if (it.startsWith("SurfaceView")) 0 else 1 }.flatMap { listOf(it, it.replace(" (BLAST)", "")) }.distinct().take(4)
        for (c in cands) {
            val o = Sh.exec("dumpsys SurfaceFlinger --latency '$c'").lines().drop(1)
            if (o.any { (it.trim().split(ws).getOrNull(1)?.toLongOrNull() ?: 0L).let { v -> v > 0 && v != Long.MAX_VALUE } }) { layer = c; return }
        }
    }

    private fun extras() {
        val now = SystemClock.elapsedRealtime()
        // Segurança: se esquentar demais com o clock forçado, o clock volta ao normal.
        if (Booster.clocksActive(pf) && batTemp >= pf.int("tempmax", 42) + 4) { toast("Muito quente: clock restaurado ao padrão"); Booster.toggleClocks(this, pf) }
        if (pf.on("opt_autoclean", false) && now - lastClean >= 300_000) { lastClean = now; Booster.kill(this, pkg) }
        if (pf.on("opt_thermal", false) && hot && pf.int("active", 0) == 1) {
            if (hotSince == 0L) hotSince = now
            else if (now - hotSince >= 30_000) { hotSince = 0; toast("Temperatura alta: voltando ao modo Equilíbrio"); Booster.apply(this, pkg, 0, pf) }
        } else hotSince = 0
    }

    /** Monta o texto do monitor. Horizontal (padrão): uma linha compacta; vertical: uma métrica por linha. */
    private fun build(): String {
        val hz = pf.on("mhoriz", true)
        val screenFps = frames.getAndSet(0) * 1000 / pf.int("mrate", 1000)
        val l = ArrayList<String>(10)
        fun add(short: String, long: String) { l += if (hz) short else long }
        val mi = pf.int("active", pf.int("mode", 1))
        if (!hz) l += "▸ ${Booster.MODES[mi]}"
        if (pf.on("m_time", false)) { val t = fmtTime(SystemClock.elapsedRealtime() - sessionStart); add("⏱ $t", "TEMPO $t") }
        if (pf.on("m_fps")) {
            if (realFps >= 0) { val mn = if (minFps == Int.MAX_VALUE) realFps else minFps; add("FPS $realFps (mín $mn)", "FPS  $realFps · mín $mn") }
            else add("FPS* $screenFps", "FPS* $screenFps (tela)")
        }
        if (pf.on("m_cpu")) { val f = cpuMhz(); add("${f}MHz", "CPU  $f MHz") }
        if (pf.on("m_cpuload") && cpuPct >= 0) add("CPU $cpuPct%", "CPU  $cpuPct%")
        if (pf.on("m_gpu") && gpuPct >= 0) add("GPU $gpuPct%", "GPU  $gpuPct%")
        if (pf.on("m_ping")) { val ps = if (pingMs >= 0) "$pingMs ms" else "--"; add("PING $ps", "PING $ps") }
        if (pf.on("m_net")) add("↓${rate(rxKb)} ↑${rate(txKb)}", "NET  ↓${rate(rxKb)} ↑${rate(txKb)}")
        if (pf.on("m_ram")) { val mb = Booster.freeMb(this); add("RAM ${"%.1f".format(mb / 1024.0)}G", "RAM  $mb MB livres") }
        val tc = batTemp
        hot = pf.on("opt_temp") && tc >= pf.int("tempmax", 42)
        if (pf.on("m_temp")) add("$tc°C${if (hot) "⚠" else ""}", "TEMP $tc°C${if (hot) " ⚠" else ""}")
        if (pf.on("m_bat")) add("🔋$batLevel%", "BAT  $batLevel%")
        if (pf.on("m_power", false)) {
            val ma = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000
            val w = "%.1f".format(Math.abs(ma) * batMv / 1_000_000.0)
            add("${w}W", "POT  $w W ($ma mA)")
        }
        if (hz) l += "▸ ${arrayOf("EQ", "MAX", "BAT")[mi]}"
        return if (hz) l.joinToString("  ·  ") else l.joinToString("\n")
    }

    private fun readBat(i: Intent) {
        batLevel = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        batTemp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        batMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
    }

    private fun fmtTime(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    }

    /** Soma o tempo jogado (em minutos) ao jogo atual. */
    private fun flushTime() {
        val now = SystemClock.elapsedRealtime(); val m = ((now - startMs) / 60000).toInt()
        if (m > 0) { pkg?.let { Prefs(applicationContext).add("time_$it", m) }; startMs += m * 60000L }
    }

    private fun cpuMhz(): Long = try {
        (0 until Runtime.getRuntime().availableProcessors()).maxOf {
            java.io.File("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq").readText().trim().toLong() / 1000 }
    } catch (e: Exception) { 0 }

    /** Recoloca as janelas dentro da tela (ex.: depois de girar o aparelho), sempre a partir da posição salva. */
    private fun clampAll() {
        val w = resources.displayMetrics.widthPixels; val hh = resources.displayMetrics.heightPixels
        val p = mLp; val t = tv
        if (p != null && t != null) {
            p.x = pf.int("x", 20).coerceIn(0, maxOf(0, w - t.width)); p.y = pf.int("y", 100).coerceIn(0, maxOf(0, hh - t.height))
            wm.updateViewLayout(t, p)
        }
        val b = bubble
        if (b != null && panel?.visibility != View.VISIBLE) {
            bLp.x = pf.int("bx", 20).coerceIn(0, maxOf(0, w - dp(56))); bLp.y = pf.int("by", 320).coerceIn(0, maxOf(0, hh - dp(56)))
            wm.updateViewLayout(b, bLp)
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        h.postDelayed({ if (panel?.visibility == View.VISIBLE) togglePanel(); sideL?.let { if (it.open) toggleSide(it) }; sideR?.let { if (it.open) toggleSide(it) }; clampAll(); clampSides() }, 300)
    }

    private fun teardown() {
        job?.cancel(false); job = null
        Choreographer.getInstance().removeFrameCallback(frameCb); observing = false
        tv?.let { wm.removeView(it) }; tv = null
        sideL?.let { wm.removeView(it.root) }; sideL = null; sideR?.let { wm.removeView(it.root) }; sideR = null
        bubble?.let { wm.removeView(it) }; bubble = null; panel = null; logo = null; offX = 0; offY = 0
        try { wl?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}; wl = null
        if (batReg) { try { unregisterReceiver(batRx) } catch (_: Exception) {}; batReg = false }
        layer = null; last = ""; realFps = -1; minFps = Int.MAX_VALUE
    }

    override fun onDestroy() {
        flushTime(); teardown(); bg.shutdownNow(); h.removeCallbacksAndMessages(null)
        val c = applicationContext; Thread { Booster.restore(c) }.start(); super.onDestroy()
    }
}
