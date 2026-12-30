package com.nova.vpn

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

enum class NovaIconKind { HOME, SERVERS, SETTINGS, POWER, SNOW, PING, SHIELD, ARROW }

class NovaIconView(
    context: Context,
    private val kind: NovaIconKind,
    tint: Int
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f
        color = tint
    }
    private var iconTint: Int = tint
    private var activeStyle = false

    fun setActiveState(value: Boolean) {
        if (activeStyle == value) return
        activeStyle = value
        invalidate()
    }

    fun setTint(color: Int) {
        if (iconTint == color) return
        iconTint = color
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return

        // Icon paths use a 32-unit grid. The View dimensions are already pixels.
        // Dividing by dp(32) shrank every icon on high-density phones.
        val scale = side / 32f
        val save = canvas.save()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(scale, scale)
        paint.color = iconTint
        paint.strokeWidth = if (activeStyle) 2.15f else 1.9f
        paint.style = Paint.Style.STROKE

        when (kind) {
            NovaIconKind.HOME -> drawHome(canvas)
            NovaIconKind.SERVERS -> drawServers(canvas)
            NovaIconKind.SETTINGS -> drawSettings(canvas)
            NovaIconKind.POWER -> drawPower(canvas)
            NovaIconKind.SNOW -> drawSnow(canvas)
            NovaIconKind.PING -> drawPing(canvas)
            NovaIconKind.SHIELD -> drawShield(canvas)
            NovaIconKind.ARROW -> drawArrow(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun drawHome(canvas: Canvas) {
        val roof = Path().apply {
            moveTo(4.5f, 14.5f)
            lineTo(16f, 5f)
            lineTo(27.5f, 14.5f)
        }
        val body = Path().apply {
            moveTo(8f, 13f)
            lineTo(8f, 27f)
            lineTo(14f, 27f)
            lineTo(14f, 19f)
            lineTo(18f, 19f)
            lineTo(18f, 27f)
            lineTo(24f, 27f)
            lineTo(24f, 13f)
        }
        canvas.drawPath(roof, paint)
        canvas.drawPath(body, paint)
    }

    private fun drawServers(canvas: Canvas) {
        canvas.drawRoundRect(RectF(5f, 5.5f, 27f, 14f), 2.5f, 2.5f, paint)
        canvas.drawRoundRect(RectF(5f, 18f, 27f, 26.5f), 2.5f, 2.5f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(9f, 9.75f, 1.15f, paint)
        canvas.drawCircle(9f, 22.25f, 1.15f, paint)
        paint.style = Paint.Style.STROKE
        canvas.drawLine(13f, 9.75f, 23.5f, 9.75f, paint)
        canvas.drawLine(13f, 22.25f, 23.5f, 22.25f, paint)
    }

    private fun drawSettings(canvas: Canvas) {
        canvas.drawCircle(16f, 16f, 9f, paint)
        for (angle in 0 until 360 step 45) {
            val radians = Math.toRadians(angle.toDouble())
            val x1 = 16f + cos(radians).toFloat() * 10.5f
            val y1 = 16f + sin(radians).toFloat() * 10.5f
            val x2 = 16f + cos(radians).toFloat() * 13f
            val y2 = 16f + sin(radians).toFloat() * 13f
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
        canvas.drawCircle(16f, 16f, 3.3f, paint)
    }

    private fun drawPower(canvas: Canvas) {
        canvas.drawArc(RectF(5.5f, 6f, 26.5f, 27f), 42f, 276f, false, paint)
        canvas.drawLine(16f, 3.5f, 16f, 16f, paint)
    }

    private fun drawSnow(canvas: Canvas) {
        for (arm in 0 until 6) {
            val angle = Math.toRadians(arm * 60.0)
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            canvas.drawLine(16f, 16f, 16f + dx * 12f, 16f + dy * 12f, paint)
            val branchX = 16f + dx * 8.5f
            val branchY = 16f + dy * 8.5f
            for (side in listOf(-1f, 1f)) {
                val branch = angle + side * Math.toRadians(45.0)
                canvas.drawLine(
                    branchX, branchY,
                    branchX - cos(branch).toFloat() * 3.4f,
                    branchY - sin(branch).toFloat() * 3.4f,
                    paint
                )
            }
        }
        paint.style = Paint.Style.FILL
        canvas.drawCircle(16f, 16f, 1.8f, paint)
        paint.style = Paint.Style.STROKE
    }

    private fun drawPing(canvas: Canvas) {
        canvas.drawCircle(16f, 16f, 2f, paint)
        canvas.drawArc(RectF(8f, 8f, 24f, 24f), 220f, 280f, false, paint)
        canvas.drawArc(RectF(4f, 4f, 28f, 28f), 220f, 280f, false, paint)
        canvas.drawLine(16f, 16f, 24f, 8.5f, paint)
    }

    private fun drawShield(canvas: Canvas) {
        val path = Path().apply {
            moveTo(16f, 3f)
            lineTo(26f, 7f)
            lineTo(25f, 17f)
            quadTo(24f, 24f, 16f, 29f)
            quadTo(8f, 24f, 7f, 17f)
            lineTo(6f, 7f)
            close()
        }
        canvas.drawPath(path, paint)
        val check = Path().apply {
            moveTo(11f, 16f)
            lineTo(14.5f, 19.5f)
            lineTo(21f, 12.5f)
        }
        canvas.drawPath(check, paint)
    }

    private fun drawArrow(canvas: Canvas) {
        canvas.drawLine(5f, 16f, 26f, 16f, paint)
        canvas.drawLine(18f, 8f, 26f, 16f, paint)
        canvas.drawLine(18f, 24f, 26f, 16f, paint)
    }
}
