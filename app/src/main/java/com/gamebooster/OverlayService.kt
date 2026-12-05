package com.gamebooster
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.os.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var pf: Prefs
    private var box: LinearLayout? = null
    private var tv: TextView? = null
    private var panel: LinearLayout? = null
    private var wl: WifiManager.WifiLock? = null
    private var pkg: String? = null
    private var layer: String? = null
    private var baseColor = Color.WHITE
    @Volatile private var realFps = -1
    private var hot = false
    private var frames = 0
    private var screenFps = 0
    private val h = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadScheduledExecutor()
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) { frames++; Choreographer.getInstance().postFrameCallback(this) }
    }
    private val tick = object : Runnable {
        override fun run() {
            screenFps = frames; frames = 0
            tv?.text = build(); tv?.setTextColor(if (hot) Color.parseColor("#FF3B30") else baseColor)
            h.postDelayed(this, 1000)
        }
    }

    override fun onBind(i: Intent?) = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = h.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        pkg = i?.getStringExtra("pkg")
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("gb", "Game Booster", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "gb").setContentTitle("Game Turbo ativo")
            .setSmallIcon(android.R.drawable.ic_menu_info_details).build())
        show(); return START_NOT_STICKY
    }

    private fun chip(label: String, sel: Boolean, f: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = GradientDrawable().apply { setColor(Color.parseColor(if (sel) "#E4002B" else "#2A2A33")); cornerRadius = dp(10).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        setOnClickListener { f() }
    }

    private fun fillPanel() {
        val pn = panel ?: return; pn.removeAllViews()
        val act = pf.int("active", pf.int("mode", 0))
        Booster.MODES.forEachIndexed { i, n ->
            pn.addView(chip(n, act == i) { Thread { val m = Booster.apply(this, pkg, i, pf); toast(m); h.post { fillPanel() } }.start() })
        }
        pn.addView(chip("Limpar RAM", false) { Thread { toast(Booster.kill(this, pkg)) }.start() })
        pn.addView(chip("Captura de tela", false) { shell(false) })
        pn.addView(chip("Gravar tela (3 min)", false) { shell(true) })
        pn.addView(chip("Fechar", false) { stopSelf() })
    }

    private fun shell(rec: Boolean) {
        if (!Sh.ready()) { toast("Requer Shizuku"); return }
        if (rec) toast("Gravando por até 3 minutos…")
        Thread { toast(Booster.capture(rec)) }.start()
    }

    private fun show() {
        if (tv != null) return
        wm = getSystemService(WindowManager::class.java); pf = Prefs(this)
        baseColor = Prefs.COLORS[pf.int("color", 0)]
        tv = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = pf.int("size", 12).toFloat(); setTextColor(baseColor)
            background = GradientDrawable().apply { setColor(Color.argb(pf.int("alpha", 60) * 255 / 100, 0, 0, 0)); cornerRadius = dp(10).toFloat() }
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; minimumWidth = dp(190)
            background = GradientDrawable().apply { setColor(Color.argb(238, 13, 13, 18)); cornerRadius = dp(14).toFloat() }
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(tv); addView(panel) }
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (pf.on("opt_awake")) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags,
            android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = pf.int("x", 20); y = pf.int("y", 100) }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        tv!!.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) { lp.x = ox + dx; lp.y = oy + dy; wm.updateViewLayout(box, lp) }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) { pf.set("x", lp.x); pf.set("y", lp.y) }
                    else {
                        val open = panel!!.visibility != View.VISIBLE
                        if (open) fillPanel()
                        panel!!.visibility = if (open) View.VISIBLE else View.GONE; wm.updateViewLayout(box, lp)
                    }
                }
            }
            true
        }
        wm.addView(box, lp)
        if (pf.on("opt_wifi")) try {
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wl = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(mode, "gb").also { it.acquire() }
        } catch (_: Exception) {}
        Choreographer.getInstance().postFrameCallback(frameCb)
        h.post(tick)
        bg.scheduleWithFixedDelay({ pollFps() }, 1, 1, TimeUnit.SECONDS)
    }

    /** FPS real do jogo: timestamps de apresentação da camada no SurfaceFlinger (via Shizuku). */
    private fun pollFps() {
        val pk = pkg ?: return
        if (!pf.on("m_fps") || !Sh.ready()) { realFps = -1; return }
        if (layer == null) {
            val ls = Sh.exec("dumpsys SurfaceFlinger --list").lines().filter { it.contains(pk) }
            layer = ls.firstOrNull { it.startsWith("SurfaceView") } ?: ls.firstOrNull()
        }
        val l = layer ?: run { realFps = -1; return }
        val ts = Sh.exec("dumpsys SurfaceFlinger --latency '$l'").lines().drop(1).mapNotNull {
            it.trim().split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() }.filter { it > 0 && it != Long.MAX_VALUE }
        if (ts.isEmpty()) { layer = null; realFps = -1; return }
        val last = ts.max(); realFps = ts.count { it > last - 1_000_000_000L }
    }

    private fun build(): String {
        val l = ArrayList<String>()
        l += "▸ ${Booster.MODES[pf.int("active", pf.int("mode", 0))]}"
        if (pf.on("m_fps")) l += if (realFps >= 0) "FPS  $realFps" else "FPS* $screenFps (tela)"
        if (pf.on("m_cpu")) l += "CPU  ${cpuMhz()} MHz"
        if (pf.on("m_ram")) l += "RAM  ${Booster.freeMb(this)} MB livres"
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tc = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        hot = pf.on("opt_temp") && tc >= pf.int("tempmax", 42)
        if (pf.on("m_temp")) l += "TEMP $tc°C${if (hot) " ⚠" else ""}"
        if (pf.on("m_bat")) l += "BAT  ${b?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)}%"
        return l.joinToString("\n")
    }

    private fun cpuMhz(): Long = try {
        (0 until Runtime.getRuntime().availableProcessors()).maxOf {
            java.io.File("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq").readText().trim().toLong() / 1000 }
    } catch (e: Exception) { 0 }

    override fun onDestroy() {
        h.removeCallbacks(tick); bg.shutdownNow(); Choreographer.getInstance().removeFrameCallback(frameCb)
        box?.let { wm.removeView(it) }; box = null; tv = null; panel = null
        try { wl?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        val c = applicationContext; Thread { Booster.restore(c) }.start(); super.onDestroy()
    }
}
