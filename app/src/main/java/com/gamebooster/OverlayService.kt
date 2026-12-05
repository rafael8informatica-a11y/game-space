package com.gamebooster
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.Typeface
import android.os.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var box: LinearLayout? = null
    private var tv: TextView? = null
    private var pkg: String? = null
    private var layer: String? = null
    @Volatile private var realFps = -1
    private var frames = 0
    private var screenFps = 0
    private val h = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadScheduledExecutor()
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) { frames++; Choreographer.getInstance().postFrameCallback(this) }
    }
    private val tick = object : Runnable {
        override fun run() { screenFps = frames; frames = 0; tv?.text = build(); h.postDelayed(this, 1000) }
    }

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        pkg = i?.getStringExtra("pkg")
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("gb", "Game Booster", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "gb").setContentTitle("Monitor ativo")
            .setSmallIcon(android.R.drawable.ic_menu_info_details).build())
        show(); return START_NOT_STICKY
    }

    private fun show() {
        if (tv != null) return
        wm = getSystemService(WindowManager::class.java)
        val p = Prefs(this); val ctx = this
        tv = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = p.int("size", 12).toFloat()
            setTextColor(Prefs.COLORS[p.int("color", 0)])
            setBackgroundColor(Color.argb(p.int("alpha", 60) * 255 / 100, 0, 0, 0)); setPadding(16, 8, 16, 8)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setBackgroundColor(Color.argb(230, 13, 13, 18)); setPadding(16, 16, 16, 16)
            Booster.MODES.forEachIndexed { i, n ->
                addView(Button(ctx).apply { text = n; setOnClickListener {
                    p.set("mode", i)
                    Thread { val m = Booster.apply(ctx, pkg, i, p); h.post { Toast.makeText(ctx, m, Toast.LENGTH_LONG).show() } }.start()
                } })
            }
            addView(Button(ctx).apply { text = "Limpar RAM"; setOnClickListener {
                Thread { val m = Booster.kill(ctx, pkg); h.post { Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show() } }.start() } })
            addView(Button(ctx).apply { text = "Fechar monitor"; setOnClickListener { stopSelf() } })
        }
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(tv); addView(panel) }
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (p.on("opt_awake")) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags,
            android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = p.int("x", 20); y = p.int("y", 100) }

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
                    if (moved) { p.set("x", lp.x); p.set("y", lp.y) }
                    else { panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE; wm.updateViewLayout(box, lp) }
                }
            }
            true
        }
        wm.addView(box, lp)
        Choreographer.getInstance().postFrameCallback(frameCb)
        h.post(tick)
        bg.scheduleWithFixedDelay({ pollFps() }, 1, 1, TimeUnit.SECONDS)
    }

    /** FPS real do jogo: timestamps de apresentação da camada no SurfaceFlinger (via Shizuku). */
    private fun pollFps() {
        val pk = pkg ?: return
        if (!Sh.ready()) { realFps = -1; return }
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
        val p = Prefs(this); val l = ArrayList<String>()
        l += "▸ ${Booster.MODES[p.int("mode", 0)]}"
        if (p.on("m_fps")) l += if (realFps >= 0) "FPS  $realFps" else "FPS* $screenFps (tela)"
        if (p.on("m_cpu")) l += "CPU  ${cpuMhz()} MHz"
        if (p.on("m_ram")) l += "RAM  ${Booster.freeMb(this)} MB livres"
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (p.on("m_temp")) l += "TEMP ${(b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0}°C"
        if (p.on("m_bat")) l += "BAT  ${b?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)}%"
        return l.joinToString("\n")
    }

    private fun cpuMhz(): Long = try {
        (0 until Runtime.getRuntime().availableProcessors()).maxOf {
            java.io.File("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq").readText().trim().toLong() / 1000 }
    } catch (e: Exception) { 0 }

    override fun onDestroy() {
        h.removeCallbacks(tick); bg.shutdownNow(); Choreographer.getInstance().removeFrameCallback(frameCb)
        box?.let { wm.removeView(it) }; box = null; tv = null
        val c = applicationContext; Thread { Booster.restore(c) }.start(); super.onDestroy()
    }
}
