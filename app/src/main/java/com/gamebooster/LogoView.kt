package com.gamebooster
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator

/** Logo: hexágono vermelho com anel de LED RGB e bolinha dourada. [disc] desenha um fundo circular (botão); [animated] gira o LED. */
class LogoView(c: Context, private val animated: Boolean = true, private val disc: Boolean = false) : View(c) {
    private val hexP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#E4002B"); strokeJoin = Paint.Join.ROUND }
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hexPath = Path()
    private val mat = Matrix()
    private val hex = floatArrayOf(54f, 28f, 76.5f, 41f, 76.5f, 67f, 54f, 80f, 31.5f, 67f, 31.5f, 41f)
    private val led = listOf("#FF2B2B", "#FFE14A", "#20E070", "#4AF0FF", "#2F6BFF", "#FF5CFF", "#FF2B2B").map { Color.parseColor(it) }.toIntArray()
    private var s1: SweepGradient? = null
    private var s2: SweepGradient? = null
    private var ang = 0f
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3500; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { ang = it.animatedValue as Float; invalidate() } }

    /** Duração de uma volta do LED em ms (menor = mais rápido). */
    var spinMs: Long = 3500
        set(v) { field = v; anim.duration = v }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (animated && windowVisibility == VISIBLE) anim.start() }
    // Só anima enquanto está visível: com o app em segundo plano (jogando) não gasta CPU.
    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        if (animated) { if (v == VISIBLE) { if (!anim.isRunning) anim.start() } else anim.cancel() }
    }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val m = w / 2f
        s1 = SweepGradient(m, m, led, null)
        s2 = SweepGradient(m, m, led.map { (0x5A shl 24) or (it and 0xFFFFFF) }.toIntArray(), null)
    }

    override fun onDraw(cv: Canvas) {
        val k = width / 60f; val m = width / 2f
        fun px(v: Float) = (v - 24) * k
        if (disc) {
            fillP.color = Color.argb(225, 10, 10, 13); cv.drawCircle(m, m, m, fillP)
            hexP.color = Color.parseColor("#E4002B")
        }
        hexP.strokeWidth = 5 * k
        hexPath.reset(); for (i in hex.indices step 2) { if (i == 0) hexPath.moveTo(px(hex[i]), px(hex[i + 1])) else hexPath.lineTo(px(hex[i]), px(hex[i + 1])) }; hexPath.close(); cv.drawPath(hexPath, hexP)
        mat.reset(); mat.postRotate(ang, m, m)
        s1?.setLocalMatrix(mat); s2?.setLocalMatrix(mat)
        glowP.shader = s2; glowP.strokeWidth = 9 * k; cv.drawCircle(m, m, 14 * k, glowP)
        ringP.shader = s1; ringP.strokeWidth = 5 * k; cv.drawCircle(m, m, 14 * k, ringP)
        fillP.color = Color.parseColor("#14141A"); cv.drawCircle(m, m, 10.5f * k, fillP)
        fillP.color = Color.parseColor("#FFD45C"); cv.drawCircle(m, m, 7.5f * k, fillP)
    }
}

/** Triângulo na borda da tela (estilo Game Space). Aponta para dentro da tela quando fechado e para a borda quando o menu está aberto. */
class EdgeHandle(c: Context, private val left: Boolean) : View(c) {
    var open = false
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(240, 228, 0, 43) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD45C"); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val toRight = left != open
        val p = Path()
        if (toRight) { p.moveTo(0f, 0f); p.lineTo(w, h / 2); p.lineTo(0f, h) } else { p.moveTo(w, 0f); p.lineTo(0f, h / 2); p.lineTo(w, h) }
        p.close()
        line.strokeWidth = w / 10f
        cv.drawPath(p, fill); cv.drawPath(p, line)
    }
}
