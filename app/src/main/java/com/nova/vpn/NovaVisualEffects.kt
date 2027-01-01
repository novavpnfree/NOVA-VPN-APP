package com.nova.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator

/** Lightweight animated data-flow visual, not a cryptographic-state indicator. */
class NovaEncryptionView(context: Context, private val accent: Int) : View(context) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(1.05f)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(7f)
        typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }
    private var phase = 0f
    private var connected = false
    private var connecting = false
    private var animator: ValueAnimator? = null
    private val packets = arrayOf("A7", "0F", "C4", "91", "D2", "6B", "E8", "3A")

    fun setConnectionState(isConnected: Boolean, isConnecting: Boolean) {
        if (connected == isConnected && connecting == isConnecting) return
        connected = isConnected
        connecting = isConnecting
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= dp(40f) || h <= dp(40f)) return
        val level = when { connected -> 0xB0; connecting -> 0xA0; else -> 0x48 }
        val base = if (connected) 0xFF64E6C2.toInt() else accent
        linePaint.color = (base and 0x00FFFFFF) or (((level * 0.42f).toInt()) shl 24)
        glowPaint.color = (base and 0x00FFFFFF) or (((level * 0.24f).toInt()) shl 24)
        dotPaint.color = (base and 0x00FFFFFF) or (level shl 24)
        textPaint.color = (base and 0x00FFFFFF) or (((level * 0.72f).toInt()) shl 24)

        floatArrayOf(0.18f, 0.36f, 0.64f, 0.82f).forEachIndexed { lane, offset ->
            val y = h * offset
            val wave = dp(9f + lane * 1.6f)
            val path = Path().apply {
                moveTo(-dp(12f), y + wave * 0.35f)
                cubicTo(w * 0.24f, y - wave, w * 0.68f, y + wave, w + dp(12f), y - wave * 0.2f)
            }
            canvas.drawPath(path, linePaint)
            val measure = PathMeasure(path, false)
            val point = FloatArray(2)
            for (packet in 0 until 3) {
                val p = (phase + lane * 0.13f + packet * 0.31f) % 1f
                if (!measure.getPosTan(measure.length * p, point, null)) continue
                val radius = dp(if (connecting || connected) 3.2f else 2.2f)
                canvas.drawCircle(point[0], point[1], radius * 2.5f, glowPaint)
                canvas.drawCircle(point[0], point[1], radius, dotPaint)
                if (connecting || connected) {
                    canvas.drawText(packets[(lane * 2 + packet) % packets.size],
                        point[0] + dp(5f), point[1] - dp(5f), textPaint)
                }
            }
        }
        val cx = w - dp(25f)
        val cy = dp(24f)
        val lockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (base and 0x00FFFFFF) or (((level * 0.78f).toInt()) shl 24)
            style = Paint.Style.STROKE
            strokeWidth = dp(1.35f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawArc(RectF(cx - dp(6f), cy - dp(10f), cx + dp(6f), cy + dp(5f)),
            180f, 180f, false, lockPaint)
        canvas.drawRoundRect(RectF(cx - dp(8f), cy - dp(3f), cx + dp(8f), cy + dp(10f)),
            dp(3f), dp(3f), lockPaint)
        canvas.drawCircle(cx, cy + dp(3f), dp(1.5f), lockPaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

/** Crisp NOVA shield emblem for the first-run overlay. */
class NovaLaunchMarkView(context: Context, private val accent: Int) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val monogram = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val save = canvas.save()
        val scale = side / 96f
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(scale, scale)
        fill.color = 0x332D1D58
        canvas.drawCircle(48f, 48f, 45f, fill)
        fill.color = 0xFF17132B.toInt()
        canvas.drawCircle(48f, 48f, 39f, fill)
        outline.color = accent
        outline.strokeWidth = 1.7f
        canvas.drawCircle(48f, 48f, 38f, outline)
        val shield = Path().apply {
            moveTo(48f, 15f)
            lineTo(72f, 24f)
            lineTo(70f, 48f)
            cubicTo(68f, 64f, 58f, 75f, 48f, 81f)
            cubicTo(38f, 75f, 28f, 64f, 26f, 48f)
            lineTo(24f, 24f)
            close()
        }
        fill.color = 0xFF2B2050.toInt()
        canvas.drawPath(shield, fill)
        outline.color = 0xFFD0BEFF.toInt()
        outline.strokeWidth = 2.2f
        canvas.drawPath(shield, outline)
        monogram.color = 0xFFFFFFFF.toInt()
        monogram.strokeWidth = 6.4f
        val n = Path().apply {
            moveTo(36f, 58f)
            lineTo(36f, 37f)
            lineTo(60f, 60f)
            lineTo(60f, 37f)
        }
        canvas.drawPath(n, monogram)
        fill.color = 0xFF77E7D1.toInt()
        canvas.drawCircle(73f, 23f, 4f, fill)
        fill.color = 0xFFBDA7FF.toInt()
        canvas.drawCircle(22f, 52f, 2.4f, fill)
        canvas.restoreToCount(save)
    }
}
