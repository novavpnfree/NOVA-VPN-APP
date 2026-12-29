package com.nova.vpn

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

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
        strokeWidth = dp(2.0f)
        color = tint
    }
    private var iconTint: Int = tint
    private var activeStyle: Boolean = false

    fun setActiveState(value: Boolean) {
        activeStyle = value
        invalidate()
    }

    fun setTint(color: Int) {
        iconTint = color
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val scale = side / dp(32f)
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
        val path = Path().apply {
            moveTo(5f, 14f); lineTo(16f, 5f); lineTo(27f, 14f)
            moveTo(8f, 12f); lineTo(8f, 27f); lineTo(14f, 27f)
            lineTo(14f, 19f); lineTo(18f, 19f); lineTo(18f, 27f)
            lineTo(24f, 27f); lineTo(24f, 12f)
        }
        canvas.drawPath(path, paint)
    }

    private fun drawServers(canvas: Canvas) {
        canvas.drawCircle(16f, 16f, 12f, paint)
        val oval = RectF(10f, 4f, 22f, 28f)
        canvas.drawOval(oval, paint)
        canvas.drawLine(5f, 16f, 27f, 16f, paint)
        val top = Path().apply { moveTo(7f, 10f); quadTo(16f, 15f, 25f, 10f) }
        val bottom = Path().apply { moveTo(7f, 22f); quadTo(16f, 17f, 25f, 22f) }
        canvas.drawPath(top, paint)
        canvas.drawPath(bottom, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(16f, 4f, 1.5f, paint)
        canvas.drawCircle(28f, 16f, 1.5f, paint)
        canvas.drawCircle(16f, 28f, 1.5f, paint)
        canvas.drawCircle(4f, 16f, 1.5f, paint)
        paint.style = Paint.Style.STROKE
    }

    private fun drawSettings(canvas: Canvas) {
        val points = Path()
        val cx = 16f
        val cy = 16f
        for (i in 0 until 24) {
            val angle = Math.toRadians(i * 15.0)
            val radius = if (i % 3 == 0 || i % 3 == 1) 12f else 9f
            val x = cx + kotlin.math.cos(angle).toFloat() * radius
            val y = cy + kotlin.math.sin(angle).toFloat() * radius
            if (i == 0) points.moveTo(x, y) else points.lineTo(x, y)
        }
        points.close()
        canvas.drawPath(points, paint)
        canvas.drawCircle(cx, cy, 4f, paint)
    }

    private fun drawPower(canvas: Canvas) {
        canvas.drawArc(RectF(5.5f, 6f, 26.5f, 27f), 42f, 276f, false, paint)
        canvas.drawLine(16f, 3.5f, 16f, 16f, paint)
    }

    private fun drawSnow(canvas: Canvas) {
        for (angle in 0 until 6) {
            val radians = Math.toRadians(angle * 60.0)
            val x = kotlin.math.cos(radians).toFloat()
            val y = kotlin.math.sin(radians).toFloat()
            canvas.drawLine(16f, 16f, 16f + x * 12f, 16f + y * 12f, paint)
            val bx = 16f + x * 9f
            val by = 16f + y * 9f
            for (side in listOf(-1f, 1f)) {
                val branch = radians + side * Math.toRadians(45.0)
                canvas.drawLine(
                    bx, by,
                    bx - kotlin.math.cos(branch).toFloat() * 4f,
                    by - kotlin.math.sin(branch).toFloat() * 4f,
                    paint
                )
            }
        }
        canvas.drawCircle(16f, 16f, 2f, paint)
    }

    private fun drawPing(canvas: Canvas) {
        canvas.drawCircle(16f, 16f, 10f, paint)
        canvas.drawArc(RectF(7f, 7f, 25f, 25f), 205f, 130f, false, paint)
        canvas.drawCircle(16f, 16f, 2.3f, paint)
        canvas.drawLine(16f, 16f, 23f, 10f, paint)
    }

    private fun drawShield(canvas: Canvas) {
        val path = Path().apply {
            moveTo(16f, 3f); lineTo(26f, 7f); lineTo(25f, 17f)
            quadTo(24f, 24f, 16f, 29f); quadTo(8f, 24f, 7f, 17f)
            lineTo(6f, 7f); close()
        }
        canvas.drawPath(path, paint)
        val check = Path().apply { moveTo(11f, 16f); lineTo(14.5f, 19.5f); lineTo(21f, 12.5f) }
        canvas.drawPath(check, paint)
    }

    private fun drawArrow(canvas: Canvas) {
        canvas.drawLine(5f, 16f, 26f, 16f, paint)
        canvas.drawLine(18f, 8f, 26f, 16f, paint)
        canvas.drawLine(18f, 24f, 26f, 16f, paint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
