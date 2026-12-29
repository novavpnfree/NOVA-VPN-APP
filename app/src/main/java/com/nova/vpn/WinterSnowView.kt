package com.nova.vpn

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.sin

class WinterSnowView(context: Context) : View(context) {
    private data class Flake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speed: Float,
        val drift: Float,
        val phase: Float
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flakes = (0 until 52).map { index ->
        Flake(
            x = ((index * 37) % 101) / 100f,
            y = ((index * 61) % 101) / 100f,
            radius = 1.2f + (index % 5) * 0.65f,
            speed = 0.0018f + (index % 7) * 0.00055f,
            drift = 0.0004f + (index % 4) * 0.0002f,
            phase = index * 0.73f
        )
    }
    private val handler = Handler(Looper.getMainLooper())
    private val frame = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            flakes.forEach { flake ->
                flake.y += flake.speed
                flake.x += sin(flake.phase + flake.y * 8f) * flake.drift
                if (flake.y > 1.02f) {
                    flake.y = -0.03f
                    flake.x = ((flake.phase * 23f).toInt() % 100) / 100f
                }
                if (flake.x < -0.02f) flake.x = 1.02f
                if (flake.x > 1.02f) flake.x = -0.02f
            }
            invalidate()
            handler.postDelayed(this, 32L)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        flakes.forEachIndexed { index, flake ->
            paint.color = 0xFFFFFFFF.toInt()
            paint.alpha = 90 + (index % 6) * 24
            canvas.drawCircle(flake.x * width, flake.y * height, flake.radius, paint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(frame)
        handler.post(frame)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(frame)
        super.onDetachedFromWindow()
    }
}
