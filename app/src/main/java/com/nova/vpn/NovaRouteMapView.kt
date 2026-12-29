package com.nova.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min

data class ServerGeoLocation(
    val country: String,
    val countryCode: String,
    val latitude: Double,
    val longitude: Double
)

class NovaRouteMapView(context: Context) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x243C4560
        style = Paint.Style.STROKE
        strokeWidth = dp(0.7f)
    }
    private val landPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1E7883A0
        style = Paint.Style.FILL
    }
    private val coastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x425C6A88
        style = Paint.Style.STROKE
        strokeWidth = dp(0.8f)
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB58E7CFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(2.1f)
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(5f)), 0f)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x557D6BFF }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE3DFFF.toInt() }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB5DDE2F0.toInt()
        textSize = dp(8.5f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private var connected = false
    private var connecting = false
    private var destination: ServerGeoLocation? = null
    private var destinationPending = false
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val sourceLat = 55.7558
    private val sourceLon = 37.6173

    fun setConnectionState(isConnected: Boolean, isConnecting: Boolean) {
        val changed = connected != isConnected || connecting != isConnecting
        connected = isConnected
        connecting = isConnecting
        if (!connected) {
            destination = null
            destinationPending = false
        }
        if (changed) updateAnimator()
        invalidate()
    }

    fun setDestination(location: ServerGeoLocation?) {
        destination = location
        destinationPending = false
        invalidate()
    }

    fun setDestinationPending() {
        destinationPending = true
        invalidate()
    }

    private fun updateAnimator() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (connected) 2_500L else 4_200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val save = canvas.save()
        val mapTop = height * 0.05f
        val mapBottom = height * 0.94f
        val mapHeight = mapBottom - mapTop
        val left = width * 0.035f
        val right = width * 0.965f
        val mapWidth = right - left
        canvas.translate(left, mapTop)

        // Soft latitude and longitude guides.
        for (i in 0..6) {
            val y = mapHeight * i / 6f
            canvas.drawLine(0f, y, mapWidth, y, gridPaint)
        }
        for (i in 0..8) {
            val x = mapWidth * i / 8f
            canvas.drawLine(x, 0f, x, mapHeight, gridPaint)
        }

        drawLand(canvas, mapWidth, mapHeight)

        val source = project(sourceLat, sourceLon, mapWidth, mapHeight)
        if (connected) {
            val destinationLocation = destination
            if (destinationLocation != null) {
                val target = project(
                    destinationLocation.latitude,
                    destinationLocation.longitude,
                    mapWidth,
                    mapHeight
                )
                drawRoute(canvas, source.first, source.second, target.first, target.second)
                drawPoint(canvas, source.first, source.second, 1f - phase)
                drawPoint(canvas, target.first, target.second, phase)
                labelPaint.color = 0xE4DAD5FF.toInt()
                canvas.drawText("МОСКВА · RU", source.first - dp(18f), source.second + dp(22f), labelPaint)
                val countryLabel = destinationLocation.country.uppercase().take(19)
                canvas.drawText(countryLabel, target.first - dp(4f), target.second + dp(22f), labelPaint)
            } else {
                drawIdleNetwork(canvas, source.first, source.second, mapWidth, mapHeight, true)
                labelPaint.color = 0xC9D9DFFF.toInt()
                canvas.drawText(
                    if (destinationPending) "ОПРЕДЕЛЯЮ СТРАНУ СЕРВЕРА…" else "КАНАЛ ПОДКЛЮЧЁН",
                    dp(8f), mapHeight - dp(7f), labelPaint
                )
                drawPoint(canvas, source.first, source.second, phase)
            }
        } else {
            drawIdleNetwork(canvas, source.first, source.second, mapWidth, mapHeight, false)
            labelPaint.color = 0xA8C3C9D8.toInt()
            canvas.drawText(
                if (connecting) "СТРОЮ ЗАЩИЩЁННЫЙ МАРШРУТ" else "NOVA GLOBAL NETWORK",
                dp(8f), mapHeight - dp(7f), labelPaint
            )
            drawPoint(canvas, source.first, source.second, phase)
        }
        canvas.restoreToCount(save)
    }

    private fun drawLand(canvas: Canvas, w: Float, h: Float) {
        val shapes = listOf(
            listOf(
                -16.0 to 70.0, -7.0 to 73.0, 4.0 to 70.0, 11.0 to 64.0,
                22.0 to 66.0, 31.0 to 61.0, 25.0 to 55.0, 13.0 to 54.0,
                8.0 to 49.0, -2.0 to 51.0, -9.0 to 58.0
            ),
            listOf(
                -10.0 to 71.0, 5.0 to 72.0, 22.0 to 68.0, 38.0 to 70.0,
                56.0 to 66.0, 72.0 to 70.0, 91.0 to 66.0, 113.0 to 68.0,
                130.0 to 58.0, 120.0 to 49.0, 105.0 to 46.0, 95.0 to 51.0,
                80.0 to 48.0, 65.0 to 55.0, 53.0 to 50.0, 42.0 to 54.0,
                31.0 to 48.0, 20.0 to 45.0, 9.0 to 47.0, -1.0 to 53.0
            ),
            listOf(
                -17.0 to 36.0, -4.0 to 37.0, 11.0 to 35.0, 31.0 to 31.0,
                43.0 to 12.0, 34.0 to -5.0, 22.0 to -27.0, 8.0 to -35.0,
                -1.0 to -22.0, -8.0 to 0.0
            ),
            listOf(
                43.0 to 39.0, 57.0 to 40.0, 68.0 to 29.0, 59.0 to 22.0,
                49.0 to 28.0
            ),
            listOf(
                112.0 to -11.0, 130.0 to -12.0, 132.0 to -25.0,
                122.0 to -36.0, 113.0 to -31.0
            )
        )
        shapes.forEach { points ->
            val path = Path()
            points.forEachIndexed { index, pair ->
                val p = project(pair.second, pair.first, w, h)
                if (index == 0) path.moveTo(p.first, p.second)
                else path.lineTo(p.first, p.second)
            }
            path.close()
            canvas.drawPath(path, landPaint)
            canvas.drawPath(path, coastPaint)
        }
    }

    private fun drawRoute(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float) {
        val controlX = (sx + ex) / 2f
        val controlY = min(sy, ey) - dp(34f)
        val path = Path().apply {
            moveTo(sx, sy)
            quadTo(controlX, controlY, ex, ey)
        }
        canvas.drawPath(path, routePaint)
        val measure = PathMeasure(path, false)
        val pos = FloatArray(2)
        val travel = phase * measure.length
        measure.getPosTan(travel, pos, null)
        canvas.drawCircle(pos[0], pos[1], dp(12f), glowPaint)
        canvas.drawCircle(pos[0], pos[1], dp(3.7f), dotPaint)
        drawPoint(canvas, sx, sy, phase * 0.45f)
        drawPoint(canvas, ex, ey, 1f - phase * 0.45f)
    }

    private fun drawIdleNetwork(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        w: Float,
        h: Float,
        isConnected: Boolean
    ) {
        val nodes = listOf(
            14.0 to 52.0,
            2.0 to 42.0,
            48.0 to 58.0,
            76.0 to 51.0,
            111.0 to 45.0,
            28.0 to 30.0
        )
        val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isConnected) 0x3D9D8AFF else 0x315D8CFF
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
            pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(5f)), phase * dp(8f))
        }
        nodes.forEachIndexed { index, coord ->
            val point = project(coord.second, coord.first, w, h)
            val path = Path().apply {
                moveTo(sx, sy)
                quadTo((sx + point.first) / 2f, min(sy, point.second) - dp(10f), point.first, point.second)
            }
            canvas.drawPath(path, pathPaint)
            val radius = dp(2.4f + ((index + phase * 3f) % 2f))
            canvas.drawCircle(point.first, point.second, radius * 3f, glowPaint)
            canvas.drawCircle(point.first, point.second, radius, dotPaint)
        }
    }

    private fun drawPoint(canvas: Canvas, x: Float, y: Float, pulse: Float) {
        val radius = dp(5f + pulse * 3f)
        canvas.drawCircle(x, y, radius * 3f, glowPaint)
        canvas.drawCircle(x, y, radius, dotPaint)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x889F8DFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
        canvas.drawCircle(x, y, radius + dp(5f + pulse * 5f), ring)
    }

    private fun project(
        latitude: Double,
        longitude: Double,
        w: Float,
        h: Float
    ): Pair<Float, Float> {
        val x = ((longitude + 20.0) / 150.0).coerceIn(0.02, 0.98) * w
        val y = ((80.0 - latitude) / 145.0).coerceIn(0.06, 0.96) * h
        return x.toFloat() to y.toFloat()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimator()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
