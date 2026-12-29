package com.nova.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.util.Log
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ServerGeoLocation(
    val country: String,
    val countryCode: String,
    val latitude: Double,
    val longitude: Double
)

private data class NovaGeoPoint(
    val longitude: Double,
    val latitude: Double
)

class NovaRouteMapView(context: Context) : View(context) {
    private val seaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x16070A13
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x245E5A73
        style = Paint.Style.STROKE
        strokeWidth = dp(0.65f)
    }
    private val landPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x624C4268
        style = Paint.Style.FILL
    }
    private val coastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xA17C70A3.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(0.65f)
        strokeJoin = Paint.Join.ROUND
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE3B3A2FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(2.1f)
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x587F6BFF
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF1EDFF.toInt()
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB59D8BFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xD9E3DDF2.toInt()
        textSize = dp(8.5f)
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium",
            android.graphics.Typeface.BOLD
        )
    }

    @Volatile private var mapGeometry: List<List<NovaGeoPoint>> = emptyList()
    @Volatile private var mapLoading = false
    @Volatile private var mapLoaded = false
    @Volatile private var mapLoadFailed = false

    private var mapExecutor: ExecutorService? = null
    private var countryPaths: List<Path> = emptyList()
    private var projectedWidth = -1
    private var projectedHeight = -1
    private var connected = false
    private var connecting = false
    private var destination: ServerGeoLocation? = null
    private var destinationPending = false
    private var phase = 0f
    private var animator: ValueAnimator? = null

    private val sourceLatitude = 55.7558
    private val sourceLongitude = 37.6173

    init {
        isClickable = false
        isFocusable = false
    }

    fun setConnectionState(isConnected: Boolean, isConnecting: Boolean) {
        val changed = connected != isConnected || connecting != isConnecting
        connected = isConnected
        connecting = isConnecting
        if (!connected) {
            destination = null
            destinationPending = false
        }
        if (changed) updateAnimator()
        rebuildCountryPaths()
        invalidate()
    }

    fun setDestination(location: ServerGeoLocation?) {
        destination = location
        destinationPending = false
        rebuildCountryPaths()
        invalidate()
    }

    fun setDestinationPending() {
        destinationPending = true
        invalidate()
    }

    private fun startMapLoading() {
        if (mapLoaded || mapLoading) return
        mapLoading = true
        val executor = mapExecutor ?: Executors.newSingleThreadExecutor().also {
            mapExecutor = it
        }
        executor.execute {
            try {
                val jsonText = context.assets.open("ne_110m_admin_0_countries.geojson")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                val features = JSONObject(jsonText).getJSONArray("features")
                val parsed = ArrayList<List<NovaGeoPoint>>(features.length() * 2)

                for (featureIndex in 0 until features.length()) {
                    val feature = features.optJSONObject(featureIndex) ?: continue
                    val geometry = feature.optJSONObject("geometry") ?: continue
                    val type = geometry.optString("type")
                    val coordinates = geometry.optJSONArray("coordinates") ?: continue

                    when (type) {
                        "Polygon" -> parsePolygon(coordinates, parsed)
                        "MultiPolygon" -> {
                            for (polygonIndex in 0 until coordinates.length()) {
                                val polygon = coordinates.optJSONArray(polygonIndex) ?: continue
                                parsePolygon(polygon, parsed)
                            }
                        }
                    }
                }

                mapGeometry = parsed
                mapLoaded = parsed.isNotEmpty()
                mapLoadFailed = parsed.isEmpty()
                post {
                    mapLoading = false
                    projectedWidth = -1
                    projectedHeight = -1
                    rebuildCountryPaths()
                    invalidate()
                }
            } catch (error: Exception) {
                Log.e("NOVAMap", "Не удалось загрузить офлайн-геометрию карты", error)
                post {
                    mapLoading = false
                    mapLoadFailed = true
                    invalidate()
                }
            }
        }
    }

    private fun parsePolygon(
        rings: JSONArray,
        output: MutableList<List<NovaGeoPoint>>
    ) {
        for (ringIndex in 0 until rings.length()) {
            val ring = rings.optJSONArray(ringIndex) ?: continue
            val points = ArrayList<NovaGeoPoint>(ring.length())
            for (pointIndex in 0 until ring.length()) {
                val pair = ring.optJSONArray(pointIndex) ?: continue
                if (pair.length() < 2) continue
                val longitude = pair.optDouble(0, Double.NaN)
                val latitude = pair.optDouble(1, Double.NaN)
                if (longitude.isNaN() || latitude.isNaN()) continue
                points += NovaGeoPoint(longitude, latitude)
            }
            if (points.size >= 3) output += points
        }
    }

    private fun rebuildCountryPaths() {
        if (width <= 0 || height <= 0 || mapGeometry.isEmpty()) return
        if (projectedWidth == width && projectedHeight == height && countryPaths.isNotEmpty()) return

        val left = dp(5f)
        val top = dp(12f)
        val mapWidth = (width - left * 2f).coerceAtLeast(1f)
        val mapHeight = (height - top - dp(18f)).coerceAtLeast(1f)

        countryPaths = mapGeometry.mapNotNull { ring ->
            if (ring.size < 3) return@mapNotNull null
            val path = Path()
            var started = false
            var previousLongitude: Double? = null

            ring.forEach { point ->
                val projected = project(point.latitude, point.longitude, mapWidth, mapHeight)
                val crossesDateLine = previousLongitude != null &&
                    abs(point.longitude - previousLongitude!!) > 180.0

                if (crossesDateLine) {
                    if (started) path.close()
                    started = false
                }

                if (!started) {
                    path.moveTo(projected.first, projected.second)
                    started = true
                } else {
                    path.lineTo(projected.first, projected.second)
                }
                previousLongitude = point.longitude
            }
            if (started) path.close()
            path
        }

        projectedWidth = width
        projectedHeight = height
    }

    private fun updateAnimator() {
        animator?.cancel()
        if (!isAttachedToWindow) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (connected) 2_300L else 3_400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        projectedWidth = -1
        projectedHeight = -1
        rebuildCountryPaths()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        if (!mapLoaded && !mapLoading && !mapLoadFailed) startMapLoading()

        val left = dp(5f)
        val top = dp(12f)
        val right = width - left
        val bottom = height - dp(6f)
        val mapWidth = right - left
        val mapHeight = (bottom - top - dp(12f)).coerceAtLeast(1f)
        val bounds = RectF(left, top, right, bottom)

        val save = canvas.save()
        canvas.drawRoundRect(bounds, dp(19f), dp(19f), seaPaint)
        canvas.clipRect(bounds)

        for (longitude in -180..180 step 60) {
            val point = project(0.0, longitude.toDouble(), mapWidth, mapHeight)
            canvas.drawLine(left + point.first, top, left + point.first, bottom, gridPaint)
        }
        for (latitude in -60..60 step 30) {
            val point = project(latitude.toDouble(), 0.0, mapWidth, mapHeight)
            canvas.drawLine(left, top + point.second, right, top + point.second, gridPaint)
        }

        if (countryPaths.isNotEmpty()) {
            countryPaths.forEach { path ->
                canvas.save()
                canvas.translate(left, top)
                canvas.drawPath(path, landPaint)
                canvas.drawPath(path, coastPaint)
                canvas.restore()
            }
        }

        val source = project(sourceLatitude, sourceLongitude, mapWidth, mapHeight)
        val currentDestination = destination
        if (connected && currentDestination != null) {
            val target = project(
                currentDestination.latitude,
                currentDestination.longitude,
                mapWidth,
                mapHeight
            )
            drawRoute(canvas, left + source.first, top + source.second, left + target.first, top + target.second)
            drawMarker(canvas, left + source.first, top + source.second, phase)
            drawMarker(canvas, left + target.first, top + target.second, 1f - phase)
            labelPaint.color = 0xF1F0E9FF.toInt()
            canvas.drawText("МОСКВА · RU", left + source.first + dp(7f), top + source.second - dp(8f), labelPaint)
            val countryLabel = currentDestination.country.uppercase().take(20)
            canvas.drawText(countryLabel, left + target.first + dp(7f), top + target.second - dp(8f), labelPaint)
        } else {
            drawMarker(canvas, left + source.first, top + source.second, phase)
            labelPaint.color = 0xE0E5DFF0.toInt()
            canvas.drawText(
                if (connecting) "ПОДБИРАЮ МАРШРУТ…"
                else if (connected && destinationPending) "ОПРЕДЕЛЯЮ СТРАНУ СЕРВЕРА…"
                else if (connected) "КАНАЛ ПОДКЛЮЧЁН · ГЕОЛОКАЦИЯ НЕ ОПРЕДЕЛЕНА"
                else "КАРТА МАРШРУТА · ТОЧКА ВХОДА МОСКВА",
                left + dp(7f),
                bottom - dp(7f),
                labelPaint
            )
            labelPaint.color = 0xD5F0E9FF.toInt()
            canvas.drawText("МОСКВА · RU", left + source.first + dp(7f), top + source.second - dp(8f), labelPaint)
        }

        if (!mapLoaded) {
            labelPaint.color = 0xE0E5DFF0.toInt()
            canvas.drawText(
                if (mapLoadFailed) "КАРТА НЕ ЗАГРУЗИЛАСЬ" else "ЗАГРУЖАЮ КАРТУ…",
                left + dp(7f),
                top + dp(11f),
                labelPaint
            )
        }
        canvas.restoreToCount(save)
    }

    private fun drawRoute(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float) {
        val controlX = (sx + ex) / 2f
        val controlY = max(dp(18f), min(sy, ey) - dp(24f))
        val path = Path().apply {
            moveTo(sx, sy)
            quadTo(controlX, controlY, ex, ey)
        }
        canvas.drawPath(path, routePaint)
        val measure = PathMeasure(path, false)
        val position = FloatArray(2)
        measure.getPosTan((phase * measure.length).coerceIn(0f, measure.length), position, null)
        canvas.drawCircle(position[0], position[1], dp(12f), glowPaint)
        canvas.drawCircle(position[0], position[1], dp(3.8f), dotPaint)
    }

    private fun drawMarker(canvas: Canvas, x: Float, y: Float, pulse: Float) {
        val radius = dp(3.5f + pulse * 1.8f)
        canvas.drawCircle(x, y, radius * 3.6f, glowPaint)
        canvas.drawCircle(x, y, radius + dp(2f), ringPaint)
        canvas.drawCircle(x, y, radius, dotPaint)
    }

    private fun project(
        latitude: Double,
        longitude: Double,
        mapWidth: Float,
        mapHeight: Float
    ): Pair<Float, Float> {
        val x = ((longitude + 180.0) / 360.0).coerceIn(0.0, 1.0) * mapWidth
        val y = ((85.0 - latitude.coerceIn(-80.0, 85.0)) / 165.0).coerceIn(0.0, 1.0) * mapHeight
        return x.toFloat() to y.toFloat()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!mapLoaded && !mapLoading) startMapLoading()
        updateAnimator()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        mapExecutor?.shutdownNow()
        mapExecutor = null
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density
}
