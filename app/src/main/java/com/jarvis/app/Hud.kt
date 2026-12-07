package com.jarvis.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Animated JARVIS HUD: rotating rings + audio-style ticks that react to the microphone level. */
class HudView(ctx: Context) : View(ctx) {

    /** 0 = idle, 1 = listening, 2 = thinking, 3 = speaking */
    var state = 0
    var level = 0f
    var label = "READY"

    private var t = 0f
    private var last = 0L
    private var smooth = 0f

    private val cyan = Color.parseColor("#22D3EE")
    private val amber = Color.parseColor("#FBBF24")
    private val deep = Color.parseColor("#0E7490")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val dash = DashPathEffect(floatArrayOf(6f, 14f), 0f)

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        tp.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        tp.textAlign = Paint.Align.CENTER
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = min(w, h) / 2f
        glow.style = Paint.Style.FILL
        glow.shader = RadialGradient(
            w / 2f, h / 2f, r,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#2222D3EE"), Color.TRANSPARENT),
            floatArrayOf(0.35f, 0.78f, 1f), Shader.TileMode.CLAMP
        )
    }

    private fun stroke(width: Float, alpha: Int, color: Int = cyan) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.strokeCap = Paint.Cap.BUTT
        p.pathEffect = null
        p.color = color
        p.alpha = alpha
        p.setShadowLayer(dp(6f), 0f, 0f, color)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
        last = now
        val speed = when (state) {
            1 -> 2.0f
            2 -> 3.2f
            3 -> 1.5f
            else -> 1f
        }
        t += dt * speed
        val target = when (state) {
            1 -> level
            2 -> 0.35f
            3 -> 0.35f + 0.3f * (0.5f + 0.5f * sin(t * 5f))
            else -> 0.05f
        }
        smooth += (target - smooth) * 0.18f

        val cx = width / 2f
        val cy = height / 2f
        val big = min(width, height) / 2f - dp(6f)

        c.drawCircle(cx, cy, min(width, height) / 2f, glow)

        // 1. thin outer ring
        stroke(dp(1.5f), 150)
        c.drawCircle(cx, cy, big, p)

        // 2. thick outer arcs
        var r = big * 0.92f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        val a1 = t * 22f
        stroke(dp(7f), 235)
        c.drawArc(rect, a1, 70f, false, p)
        c.drawArc(rect, a1 + 100f, 35f, false, p)
        c.drawArc(rect, a1 + 190f, 95f, false, p)
        stroke(dp(4f), 255, amber)
        c.drawArc(rect, a1 + 305f, 10f, false, p)

        // 3. audio ticks
        r = big * 0.80f
        stroke(dp(1.6f), 225)
        val rad = PI.toFloat() / 180f
        for (i in 0 until 72) {
            val ang = (i * 5f + t * 6f) * rad
            val wob = abs(sin(i * 0.7f + t * 4f))
            val len = dp(3f) + dp(13f) * smooth * (0.3f + 0.7f * wob)
            c.drawLine(
                cx + cos(ang) * r, cy + sin(ang) * r,
                cx + cos(ang) * (r - len), cy + sin(ang) * (r - len), p
            )
        }

        // 4. dashed ring (counter rotating)
        r = big * 0.66f
        stroke(dp(2f), 170)
        p.pathEffect = dash
        c.save()
        c.rotate(-t * 14f, cx, cy)
        c.drawCircle(cx, cy, r, p)
        c.restore()
        p.pathEffect = null

        // 5. inner thick arcs
        r = big * 0.56f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        val a2 = -t * 30f
        stroke(dp(5f), 230)
        for (k in 0..2) c.drawArc(rect, a2 + k * 120f, 80f, false, p)

        // 6. core
        r = big * 0.40f + big * 0.04f * smooth
        p.pathEffect = null
        p.style = Paint.Style.FILL
        p.color = deep
        p.alpha = 70
        p.clearShadowLayer()
        c.drawCircle(cx, cy, r, p)
        stroke(dp(2f), 210)
        c.drawCircle(cx, cy, r, p)

        // 7. text
        tp.color = Color.WHITE
        tp.textSize = dp(15f)
        tp.letterSpacing = 0.12f
        tp.setShadowLayer(dp(6f), 0f, 0f, cyan)
        c.drawText("J.A.R.V.I.S", cx, cy + dp(2f), tp)
        tp.color = cyan
        tp.textSize = dp(9f)
        tp.letterSpacing = 0.25f
        c.drawText(label, cx, cy + dp(19f), tp)

        postInvalidateOnAnimation()
    }
}
