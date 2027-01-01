package com.nova.vpn
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.PathMeasure
import android.animation.ValueAnimator
import android.util.Log
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import kotlin.math.abs

data class ServerGeoLocation(val country: String, val countryCode: String, val latitude: Double, val longitude: Double)
private data class NovaGeoPoint(val longitude: Double, val latitude: Double)

class NovaRouteMapView(context: Context) : View(context) {
    private val sea = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3510182A.toInt() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x348C91B5
        style = Paint.Style.STROKE
        strokeWidth = dp(0.65f)
    }
    private val land = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x76565B7D }
    private val coast = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB99B91C7.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(0.7f)
        strokeJoin = Paint.Join.ROUND
    }
    private val routeGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x6654E7A3
        style = Paint.Style.STROKE
        strokeWidth = dp(8f)
        strokeCap = Paint.Cap.ROUND
    }
    private val route = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF65E7A4.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(3.4f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val routePulse = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val routePulseGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB854E7A3.toInt()
        style = Paint.Style.FILL
    }
    private val userGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x5571E8C7 }
    private val userDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9AF0D7.toInt() }
    private val serverGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x667B61E5 }
    private val serverDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2E6FF.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF4FFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE80A0912.toInt() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF5F0FF.toInt()
        textSize = dp(9f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF0E7E4FF.toInt()
        textSize = dp(9f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    @Volatile private var geometry: List<List<NovaGeoPoint>> = emptyList()
    @Volatile private var loading = false
    @Volatile private var loaded = false
    @Volatile private var failed = false
    private var worker: ExecutorService? = null
    private var countryPaths: List<Path> = emptyList()
    private var pathKey: String? = null
    private var pathWidth = -1
    private var pathHeight = -1
    private var connected = false
    private var connecting = false
    private var userLocation: ServerGeoLocation? = null
    private var destination: ServerGeoLocation? = null
    private var destinationPending = false
    private var routeProgress = 0f
    private var routeAnimator: ValueAnimator? = null
    private var zoomScale = 1.08f
    private var zoomAnimator: ValueAnimator? = null
    private var mapReadyListener: ((Boolean) -> Unit)? = null
    private val europeCameraFocus = ServerGeoLocation("Европа", "EU", 50.0, 15.0)

    fun setOnMapReadyListener(listener: (Boolean) -> Unit) {
        mapReadyListener = listener
        when {
            countryPaths.isNotEmpty() -> {
                mapReadyListener = null
                listener(true)
            }
            failed -> {
                mapReadyListener = null
                listener(false)
            }
        }
    }

    private fun notifyMapReady(success: Boolean) {
        val listener = mapReadyListener ?: return
        mapReadyListener = null
        listener(success)
    }

    fun setConnectionState(isConnected: Boolean, isConnecting: Boolean) {
        if (connected == isConnected && connecting == isConnecting) return
        connected = isConnected
        connecting = isConnecting
        updateRouteAnimation()
        updateZoom()
        invalidate()
    }
    fun setUserLocation(location: ServerGeoLocation?) {
        if (userLocation == location) return
        userLocation = location
        updateRouteAnimation()
        invalidate()
    }
    fun setDestination(location: ServerGeoLocation?) {
        if (destination == location && !destinationPending) return
        destination = location
        destinationPending = false
        updateRouteAnimation()
        updateZoom()
        invalidate()
    }
    fun setDestinationPending() {
        if (destinationPending && destination == null) return
        destination = null
        destinationPending = true
        updateRouteAnimation()
        updateZoom()
        invalidate()
    }

    private fun updateRouteAnimation() {
        routeAnimator?.cancel()
        routeAnimator = null
        routeProgress = 0f
    }

    private fun updateZoom() {
        val target = if (connected && destination != null) 1.78f else 1.08f
        if (kotlin.math.abs(zoomScale - target) < 0.015f) return
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(zoomScale, target).apply {
            duration = if (target > zoomScale) 920L else 620L
            interpolator = android.view.animation.DecelerateInterpolator(1.25f)
            addUpdateListener {
                zoomScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun executor(): ExecutorService {
        val current = worker
        if (current != null && !current.isShutdown) return current
        return Executors.newSingleThreadExecutor().also { worker = it }
    }

    private fun startLoading() {
        if (loaded || loading || failed) return
        loading = true
        try {
            executor().execute {
                try {
                    val raw = context.assets.open("ne_110m_admin_0_countries.geojson")
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val features = JSONObject(raw).getJSONArray("features")
                    val result = ArrayList<List<NovaGeoPoint>>(features.length() * 2)
                    for (i in 0 until features.length()) {
                        val geom = features.optJSONObject(i)?.optJSONObject("geometry") ?: continue
                        val coords = geom.optJSONArray("coordinates") ?: continue
                        when (geom.optString("type")) {
                            "Polygon" -> parsePolygon(coords, result)
                            "MultiPolygon" -> {
                                for (j in 0 until coords.length()) {
                                    val polygon = coords.optJSONArray(j) ?: continue
                                    parsePolygon(polygon, result)
                                }
                            }
                        }
                    }
                    geometry = result
                    loaded = result.isNotEmpty()
                    failed = result.isEmpty()
                    post {
                        loading = false
                        if (loaded) rebuildPathsAsync() else notifyMapReady(false)
                        invalidate()
                    }
                } catch (error: Exception) {
                    Log.e("NOVAMap", "Failed to load bundled map boundaries", error)
                    post {
                        loading = false
                        failed = true
                        notifyMapReady(false)
                        invalidate()
                    }
                }
            }
        } catch (error: RejectedExecutionException) {
            loading = false
            Log.e("NOVAMap", "Map worker unavailable", error)
        }
    }

    private fun parsePolygon(rings: JSONArray, output: MutableList<List<NovaGeoPoint>>) {
        val exterior = rings.optJSONArray(0) ?: return
        val points = ArrayList<NovaGeoPoint>(exterior.length())
        for (i in 0 until exterior.length()) {
            val pair = exterior.optJSONArray(i) ?: continue
            if (pair.length() < 2) continue
            val lon = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (lon.isFinite() && lat.isFinite()) points += NovaGeoPoint(lon, lat)
        }
        if (points.size >= 3) output += points
    }

    private fun rebuildPathsAsync() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0 || geometry.isEmpty()) return
        if (pathWidth == w && pathHeight == h && countryPaths.isNotEmpty()) return
        val key = "$w:$h"
        if (pathKey == key) return
        pathKey = key
        val source = geometry
        try {
            executor().execute {
                val mapHeight = (h - dp(10f)).coerceAtLeast(1f)
                val mapWidth = mapHeight * (360f / 165f)
                val paths = source.mapNotNull { points ->
                    if (points.size < 3) return@mapNotNull null
                    val path = Path()
                    var started = false
                    var previous: Double? = null
                    points.forEach { point ->
                        val p = project(point.latitude, point.longitude, mapWidth, mapHeight)
                        if (previous != null && abs(point.longitude - previous!!) > 180.0) {
                            if (started) path.close()
                            started = false
                        }
                        if (!started) { path.moveTo(p.first, p.second); started = true }
                        else path.lineTo(p.first, p.second)
                        previous = point.longitude
                    }
                    if (started) path.close()
                    path
                }
                post {
                    if (pathKey == key) pathKey = null
                    if (width == w && height == h) {
                        countryPaths = paths
                        pathWidth = w
                        pathHeight = h
                        notifyMapReady(paths.isNotEmpty())
                        invalidate()
                    } else rebuildPathsAsync()
                }
            }
        } catch (error: RejectedExecutionException) {
            if (pathKey == key) pathKey = null
            Log.e("NOVAMap", "Map path worker unavailable", error)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pathWidth = -1
        pathHeight = -1
        rebuildPathsAsync()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        if (!loaded && !loading && !failed) startLoading()
        val top = dp(5f)
        val bottom = height - dp(5f)
        val mapHeight = (bottom - top).coerceAtLeast(1f)
        val mapWidth = mapHeight * (360f / 165f)
        val bounds = RectF(0f, top, mapWidth, bottom)
        val save = canvas.save()
        canvas.drawRoundRect(bounds, dp(16f), dp(16f), sea)
        canvas.clipRect(bounds)
        val mapTransformSave = canvas.save()
        val focus = if (connected && destination != null) destination!! else europeCameraFocus
        val focusPoint = project(focus.latitude, focus.longitude, mapWidth, mapHeight)
        canvas.translate(
            width / 2f - focusPoint.first * zoomScale,
            height / 2f - (top + focusPoint.second) * zoomScale
        )
        canvas.scale(zoomScale, zoomScale)
        for (lon in -180..180 step 60) {
            val p = project(0.0, lon.toDouble(), mapWidth, mapHeight)
            canvas.drawLine(p.first, top, p.first, bottom, grid)
        }
        for (lat in -60..60 step 30) {
            val p = project(lat.toDouble(), 0.0, mapWidth, mapHeight)
            canvas.drawLine(0f, top + p.second, mapWidth, top + p.second, grid)
        }
        if (countryPaths.isNotEmpty()) {
            canvas.save()
            canvas.translate(0f, top)
            countryPaths.forEach { canvas.drawPath(it, land); canvas.drawPath(it, coast) }
            canvas.restore()
        }

        route.color = if (connected) 0xFF65E7A4.toInt() else 0xFFC1A8F3.toInt()
        routeGlow.color = if (connected) 0x6654E7A3 else 0x557B65D7
        val user = userLocation
        val server = destination
        val a = user?.let { project(it.latitude, it.longitude, mapWidth, mapHeight) }
        val b = server?.let { project(it.latitude, it.longitude, mapWidth, mapHeight) }
        if (a != null && b != null) {
            val sx = a.first
            val sy = top + a.second
            val ex = b.first
            val ey = top + b.second
            // Draw the complete route as a curved arc, then animate a bright pulse along it.
            val routePath = Path().apply {
                val dx = ex - sx
                val dy = ey - sy
                val arch = (abs(dx) * 0.16f + abs(dy) * 0.08f).coerceIn(dp(22f), dp(76f))
                val control1Y = (sy + dy * 0.28f - arch).coerceAtLeast(top + dp(12f))
                val control2Y = (sy + dy * 0.72f - arch).coerceAtLeast(top + dp(12f))
                moveTo(sx, sy)
                cubicTo(
                    sx + dx * 0.28f, control1Y,
                    sx + dx * 0.72f, control2Y,
                    ex, ey
                )
            }
            canvas.drawPath(routePath, routeGlow)
            canvas.drawPath(routePath, route)

            val measure = PathMeasure(routePath, false)
            val position = FloatArray(2)
            if (measure.length > 0f && measure.getPosTan(measure.length * routeProgress, position, null)) {
                canvas.drawCircle(position[0], position[1], dp(8f), routePulseGlow)
                canvas.drawCircle(position[0], position[1], dp(3.3f), routePulse)
            }
            drawMarker(canvas, sx, sy, true)
            drawMarker(canvas, ex, ey, false)
            drawLabel(canvas, "ВЫ", sx, sy, bounds)
            drawLabel(canvas, server.country.uppercase().take(18), ex, ey, bounds)
        } else {
            if (a != null) {
                val x = a.first
                val y = top + a.second
                drawMarker(canvas, x, y, true)
                drawLabel(canvas, "ВЫ", x, y, bounds)
            }
            if (b != null) {
                val x = b.first
                val y = top + b.second
                drawMarker(canvas, x, y, false)
                drawLabel(canvas, server!!.country.uppercase().take(18), x, y, bounds)
            }
        }

        canvas.restoreToCount(mapTransformSave)
        val status = when {
            failed -> "НЕ УДАЛОСЬ ЗАГРУЗИТЬ КАРТУ"
            !loaded -> "ЗАГРУЖАЮ КАРТУ МИРА…"
            user == null -> "ОПРЕДЕЛЯЮ ПРИБЛИЗИТЕЛЬНОЕ МЕСТО ПО IP…"
            server == null && destinationPending -> "ОПРЕДЕЛЯЮ МЕСТОПОЛОЖЕНИЕ СЕРВЕРА…"
            server == null -> "ВЫБЕРИ СЕРВЕР, ЧТОБЫ ПОСТРОИТЬ МАРШРУТ"
            connecting -> "ПОДКЛЮЧЕНИЕ К СЕРВЕРУ…"
            connected -> "ЗАЩИЩЁННЫЙ МАРШРУТ NOVA"
            else -> "ПРЕДПРОСМОТР МАРШРУТА ДО СЕРВЕРА"
        }
        val captionX = ((width - caption.measureText(status)) / 2f).coerceAtLeast(dp(5f))
        canvas.drawText(status, captionX, bottom - dp(8f), caption)
        canvas.restoreToCount(save)
    }

    private fun drawMarker(canvas: Canvas, x: Float, y: Float, isUser: Boolean) {
        canvas.drawCircle(x, y, dp(10f), if (isUser) userGlow else serverGlow)
        canvas.drawCircle(x, y, dp(5.5f), ring)
        canvas.drawCircle(x, y, dp(3.5f), if (isUser) userDot else serverDot)
    }

    private fun drawLabel(canvas: Canvas, value: String, x: Float, y: Float, bounds: RectF) {
        val pad = dp(7f)
        val w = label.measureText(value) + pad * 2f
        val h = dp(19f)
        val cx = x.coerceIn(bounds.left + w / 2f + dp(2f), bounds.right - w / 2f - dp(2f))
        val labelTop = if (y - h - dp(8f) >= bounds.top) y - h - dp(8f) else y + dp(8f)
        val rect = RectF(cx - w / 2f, labelTop, cx + w / 2f, labelTop + h)
        canvas.drawRoundRect(rect, dp(8f), dp(8f), labelBg)
        val baseline = rect.centerY() - (label.ascent() + label.descent()) / 2f
        canvas.drawText(value, rect.left + pad, baseline, label)
    }

    private fun project(lat: Double, lon: Double, w: Float, h: Float): Pair<Float, Float> {
        val x = ((lon + 180.0) / 360.0).coerceIn(0.0, 1.0) * w
        val y = ((85.0 - lat.coerceIn(-80.0, 85.0)) / 165.0).coerceIn(0.0, 1.0) * h
        return x.toFloat() to y.toFloat()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!loaded && !loading && !failed) startLoading()
        else if (countryPaths.isEmpty() && loaded) rebuildPathsAsync()
        updateRouteAnimation()
    }
    override fun onDetachedFromWindow() {
        routeAnimator?.cancel()
        routeAnimator = null
        zoomAnimator?.cancel()
        zoomAnimator = null
        worker?.shutdownNow()
        worker = null
        loading = false
        pathKey = null
        super.onDetachedFromWindow()
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density
}
