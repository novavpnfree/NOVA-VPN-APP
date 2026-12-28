package com.nova.vpn

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val subscriptionExecutor = Executors.newSingleThreadExecutor()
    private val connectivityExecutor = Executors.newFixedThreadPool(2)
    private var connectionPulse: AnimatorSet? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stateText: TextView
    private lateinit var detailText: TextView
    private lateinit var nodesText: TextView
    private lateinit var serverText: TextView
    private lateinit var connectButton: FrameLayout
    private lateinit var connectButtonLabel: TextView
    private lateinit var refreshButton: Button
    private lateinit var lastRefreshText: TextView
    private lateinit var diagnosticText: TextView
    private lateinit var diagnosticButton: Button
    @Volatile private var diagnosticRunning = false
    @Volatile private var refreshingSubscriptions = false
    @Volatile private var busy = false
    @Volatile private var selectingAutomatically = false
    @Volatile private var cancelRequested = false

    companion object {
        private const val VPN_PERMISSION_REQUEST = 701
        private const val BG = 0xFF080D19.toInt()
        private const val PANEL = 0xFF111C2F.toInt()
        private const val PANEL_LIGHT = 0xFF182741.toInt()
        private const val ICE = 0xFF9BC9F5.toInt()
        private const val WHITE = 0xFFF3F7FF.toInt()
        private const val MUTED = 0xFF9EACC2.toInt()
        private const val MAX_AUTOPICK_CANDIDATES = 300
        private const val MAX_RANK_CANDIDATES = 100
        private const val VPN_START_TIMEOUT_MS = 18_000L
        private const val CONNECTIVITY_PROBE_TIMEOUT_MS = 7_500L
        private const val CONNECTIVITY_ENDPOINT_TIMEOUT_MS = 5_000
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildUi()
        SubscriptionRefreshScheduler.schedule(this)
        updateStatus()
        updateNodeCount()
        handler.post(statusTicker)
        requestBackgroundOperationAccess()
        if (SubscriptionManager.lastRefresh(this) == 0L ||
            System.currentTimeMillis() - SubscriptionManager.lastRefresh(this) > 55 * 60 * 1000L
        ) {
            refreshSubscriptions(showToast = false)
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        brand.addView(label("NOVA VPN", 30f, WHITE, true).apply {
            letterSpacing = 0.10f
        })
        brand.addView(label("АВТОМАТИЧЕСКИЙ ВЫБОР СЕРВЕРА", 10f, ICE, true).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(5), 0, dp(20))
        })
        header.addView(
            brand,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val settingsGear = TextView(this).apply {
            text = "⚙"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(ICE)
            contentDescription = "Настройки"
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(PANEL)
                setStroke(dp(1), 0xFF476487.toInt())
            }
            setOnClickListener {
                animate().rotationBy(90f).setDuration(240L).start()
                startActivity(Intent(this@MainActivity, NetworkSettingsActivity::class.java))
            }
        }
        header.addView(
            settingsGear,
            LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                gravity = Gravity.TOP
                topMargin = dp(2)
                marginStart = dp(10)
            }
        )
        root.addView(header, marginParams(bottom = 5))

        val statusCard = card(PANEL)
        root.addView(statusCard, marginParams(bottom = 16))
        statusCard.addView(label("СОСТОЯНИЕ ПОДКЛЮЧЕНИЯ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
        })
        stateText = label("Отключено", 25f, WHITE, true).apply {
            setPadding(0, dp(8), 0, dp(4))
        }
        statusCard.addView(stateText)
        detailText = label("Нажмите кнопку для подключения.", 13f, MUTED)
        statusCard.addView(detailText)
        serverText = label("Сервер: автоматически", 12f, ICE, true).apply {
            setPadding(0, dp(12), 0, 0)
        }
        statusCard.addView(serverText)

        connectButton = createConnectionOrb()
        root.addView(
            connectButton,
            LinearLayout.LayoutParams(dp(204), dp(204)).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(18)
            }
        )
        connectButton.setOnClickListener {
            when {
                selectingAutomatically -> {
                    cancelRequested = true
                    AutoVlessVpnService.stop(this)
                    setDetails("Останавливаю автоматический подбор…")
                    updateStatus()
                }
                VpnStatus.state.value == VpnConnectionState.CONNECTED -> {
                    AutoVlessVpnService.stop(this)
                    setDetails("Отключаю VPN…")
                }
                busy -> Unit
                else -> requestVpnPermission()
            }
        }

        val stats = card(PANEL)
        root.addView(stats, marginParams(bottom = 14))
        stats.addView(label("ПОДПИСКИ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
        })
        nodesText = label("Серверов: 0", 18f, WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(3))
        }
        stats.addView(nodesText)
        stats.addView(label(
            "${SubscriptionManager.sources.size} источников · автообновление каждый час",
            12f, MUTED
        ))
        lastRefreshText = label(lastRefreshSummary(), 11f, MUTED).apply {
            setPadding(0, dp(7), 0, 0)
        }
        stats.addView(lastRefreshText)

        refreshButton = button("ОБНОВИТЬ ПОДПИСКИ")
        root.addView(refreshButton, marginParams(bottom = 10))
        refreshButton.setOnClickListener { refreshSubscriptions(showToast = true) }

        val diagnostics = card(PANEL)
        root.addView(diagnostics, marginParams(bottom = 14))
        diagnostics.addView(label("ДИАГНОСТИКА СОЕДИНЕНИЯ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
        })
        diagnosticText = label(
            "Проверит доступ к интернету через текущее подключение.",
            12f, MUTED
        ).apply {
            setPadding(0, dp(7), 0, dp(10))
        }
        diagnostics.addView(diagnosticText)
        diagnosticButton = button("ПРОВЕРИТЬ СОЕДИНЕНИЕ")
        diagnostics.addView(diagnosticButton)
        diagnosticButton.setOnClickListener { runDiagnostics() }

        root.addView(label(
            "Сервер выбирается автоматически. При сбое выполняется переход к следующему.",
            11f, MUTED
        ))
        root.addView(label(
            "Серверы предоставлены внешними источниками.",
            11f, MUTED
        ).apply { setPadding(0, dp(10), 0, 0) })
        root.addView(label(
            "NOVA VPN · v${BuildConfig.VERSION_NAME}",
            10f, MUTED
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        })
    }

    private fun lastRefreshSummary(): String {
        val timestamp = SubscriptionManager.lastRefresh(this)
        if (timestamp <= 0L) return "Последнее обновление: ещё не выполнялось"
        val formatted = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            .format(Date(timestamp))
        return "Последнее обновление: $formatted"
    }

    private fun runDiagnostics() {
        if (busy || diagnosticRunning) return
        diagnosticRunning = true
        diagnosticButton.isEnabled = false
        diagnosticButton.alpha = 0.55f
        diagnosticText.text = "Проверяю интернет через текущее подключение…"

        executor.execute {
            var latencyMs: Long? = null
            var lastError = "Нет ответа от проверочных адресов"
            val endpoints = listOf(
                "https://cp.cloudflare.com/generate_204",
                "https://connectivitycheck.gstatic.com/generate_204"
            )
            for (endpoint in endpoints) {
                var connection: HttpURLConnection? = null
                try {
                    val startedAt = System.currentTimeMillis()
                    connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        useCaches = false
                    }
                    val code = connection.responseCode
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (code in 200..399) {
                        latencyMs = elapsed
                        break
                    } else {
                        lastError = "HTTP $code"
                    }
                } catch (e: Exception) {
                    lastError = e.javaClass.simpleName
                } finally {
                    connection?.disconnect()
                }
            }

            val via = if (VpnStatus.state.value == VpnConnectionState.CONNECTED) {
                "через VPN"
            } else {
                "без VPN"
            }
            runOnUiThread {
                diagnosticText.text = latencyMs?.let {
                    "Интернет доступен · $it мс · проверено $via"
                } ?: "Проверка не прошла ($lastError). Проверь интернет или VPN."
                diagnosticRunning = false
                diagnosticButton.isEnabled = !busy
                diagnosticButton.alpha = if (busy) 0.55f else 1f
            }
        }
    }

    private fun requestVpnPermission() {
        if (busy) return
        val intent = VpnService.prepare(this)
        if (intent != null) {
            startActivityForResult(intent, VPN_PERMISSION_REQUEST)
        } else {
            connectAutomatically()
        }
    }

    @Deprecated("Legacy VPN permission callback retained for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_PERMISSION_REQUEST) {
            if (resultCode == RESULT_OK) connectAutomatically()
            else setDetails("Разрешение Android на VPN не получено.")
        }
    }

    private fun connectAutomatically() {
        if (busy) return
        busy = true
        selectingAutomatically = true
        cancelRequested = false
        setButtonsEnabled(false)
        setState("Подбираю сервер…")
        setDetails("Проверяю доступность подписочных узлов.")
        updateStatus()

        executor.execute {
            try {
                var candidates = ConnectionStore.loadSubscriptionCandidates(this)
                if (candidates.isEmpty()) {
                    val waitedForRefresh = refreshingSubscriptions
                    if (waitedForRefresh) {
                        val deadline = System.currentTimeMillis() + 20_000L
                        while (refreshingSubscriptions && !cancelRequested &&
                            System.currentTimeMillis() < deadline
                        ) Thread.sleep(200L)
                        candidates = ConnectionStore.loadSubscriptionCandidates(this)
                    } else {
                        val refresh = SubscriptionManager.refresh(this)
                        candidates = ConnectionStore.loadSubscriptionCandidates(this)
                        publish("Добавлено серверов: ${refresh.added}.")
                    }
                }
                val candidatePool = spreadCandidates(candidates)
                val ranked = SubscriptionManager.rankCandidates(
                    candidatePool.take(MAX_RANK_CANDIDATES)
                )
                val rankedIds = ranked.mapTo(HashSet()) { it.id }
                // Keep every sampled candidate as a fallback. A TCP ping must never
                // permanently discard a node that might work after the VPN starts.
                val ordered = ranked + candidatePool.filterNot { it.id in rankedIds }
                if (ordered.isEmpty()) {
                    publish("Нет доступных серверов")
                    return@execute
                }

                var connected = false
                for ((index, candidate) in ordered.withIndex()) {
                    if (cancelRequested) break
                    publish("Автопроверка узла ${index + 1}/${ordered.size}…")
                    val config = try {
                        val profile = ConnectionProfileParser.parse(candidate.link)
                        val rawConfig = ConnectionConfigBuilder.build(
                            profile,
                            RoutingSettingsStore.load(this)
                        )
                        NetworkConfigTransformer.apply(
                            rawConfig,
                            NetworkSettingsStore.load(this)
                        )
                    } catch (_: Exception) {
                        continue
                    }
                    if (LibboxValidator.validate(config).isFailure) continue
                    if (cancelRequested) break

                    // Do not let a previous attempt's CONNECTED state leak into this one.
                    if (VpnStatus.state.value != VpnConnectionState.DISCONNECTED ||
                        VpnStatus.activeConnectionId.value != null
                    ) {
                        AutoVlessVpnService.stop(this)
                        if (!waitForVpnStopped(12_000L)) {
                            publish("Ожидаю остановки предыдущего подключения…")
                            continue
                        }
                    }

                    AutoVlessVpnService.start(this, config, candidate.id)
                    if (!waitForVpnState(VPN_START_TIMEOUT_MS)) {
                        AutoVlessVpnService.stop(this)
                        if (!cancelRequested) waitForVpnStopped(12_000L)
                        continue
                    }
                    if (cancelRequested) {
                        AutoVlessVpnService.stop(this)
                        break
                    }

                    if (checkTunnelInternet()) {
                        if (cancelRequested) {
                            AutoVlessVpnService.stop(this)
                            break
                        }
                        connected = true
                        publish("Подключено")
                        break
                    }

                    AutoVlessVpnService.stop(this)
                    if (!cancelRequested) waitForVpnStopped(12_000L)
                }

                if (cancelRequested) {
                    AutoVlessVpnService.stop(this)
                    publish("Подбор остановлен")
                } else if (!connected) {
                    publish("Подключение не удалось. Обновите подписки и попробуйте снова.")
                    AutoVlessVpnService.stop(this)
                }
            } catch (e: Exception) {
                publish("Ошибка: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                finishBusy()
            }
        }
    }

    private fun spreadCandidates(candidates: List<SavedConnection>): List<SavedConnection> {
        if (candidates.size <= MAX_AUTOPICK_CANDIDATES) return candidates

        // Stored subscriptions can contain thousands of old entries. Sample evenly
        // through the whole list so new feeds near the end are checked too.
        val selected = LinkedHashMap<String, SavedConnection>()
        for (index in 0 until MAX_AUTOPICK_CANDIDATES) {
            val position = (((index + 0.5) * candidates.size) / MAX_AUTOPICK_CANDIDATES)
                .toInt()
                .coerceIn(0, candidates.lastIndex)
            val candidate = candidates[position]
            selected.putIfAbsent(candidate.id, candidate)
        }
        return selected.values.toList()
    }

    private fun waitForVpnState(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (cancelRequested) return false
            when (VpnStatus.state.value) {
                VpnConnectionState.CONNECTED -> return true
                VpnConnectionState.ERROR -> return false
                else -> Thread.sleep(150L)
            }
        }
        return VpnStatus.state.value == VpnConnectionState.CONNECTED && !cancelRequested
    }

    private fun waitForVpnStopped(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (VpnStatus.state.value == VpnConnectionState.DISCONNECTED &&
                VpnStatus.activeConnectionId.value == null
            ) return true
            Thread.sleep(150L)
        }
        return VpnStatus.state.value == VpnConnectionState.DISCONNECTED &&
            VpnStatus.activeConnectionId.value == null
    }

    private fun checkTunnelInternet(): Boolean {
        val urls = listOf(
            "https://cp.cloudflare.com/generate_204",
            "https://connectivitycheck.gstatic.com/generate_204"
        )
        val completion = ExecutorCompletionService<Boolean>(connectivityExecutor)
        val checks = urls.map { endpoint ->
            completion.submit {
                var connection: HttpURLConnection? = null
                try {
                    if (cancelRequested) return@submit false
                    connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = CONNECTIVITY_ENDPOINT_TIMEOUT_MS
                        readTimeout = CONNECTIVITY_ENDPOINT_TIMEOUT_MS
                        instanceFollowRedirects = false
                        useCaches = false
                    }
                    connection.responseCode in 200..399
                } catch (_: Exception) {
                    false
                } finally {
                    connection?.disconnect()
                }
            }
        }

        val deadline = System.nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(CONNECTIVITY_PROBE_TIMEOUT_MS)
        try {
            repeat(checks.size) {
                if (cancelRequested) return false
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) return false
                val completed = completion.poll(remaining, TimeUnit.NANOSECONDS) ?: return false
                if (runCatching { completed.get() }.getOrDefault(false)) return true
            }
            return false
        } finally {
            checks.forEach { if (!it.isDone) it.cancel(true) }
        }
    }

    private fun refreshSubscriptions(showToast: Boolean) {
        if (refreshingSubscriptions) return
        refreshingSubscriptions = true
        runOnUiThread {
            refreshButton.isEnabled = false
            refreshButton.alpha = 0.55f
            lastRefreshText.text = "Обновление источников…"
        }

        subscriptionExecutor.execute {
            var result: RefreshResult? = null
            var errorMessage: String? = null
            try {
                result = SubscriptionManager.refresh(this)
            } catch (e: Exception) {
                errorMessage = e.message ?: "ошибка сети"
            } finally {
                refreshingSubscriptions = false
                runOnUiThread {
                    refreshButton.isEnabled = !busy
                    refreshButton.alpha = if (busy) 0.55f else 1f
                    if (result != null) {
                        nodesText.text = "Серверов: ${result.total}"
                        lastRefreshText.text = lastRefreshSummary()
                        if (showToast) {
                            android.widget.Toast.makeText(
                                this, "Добавлено: ${result.added}",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    } else {
                        lastRefreshText.text = "Не удалось обновить источники"
                        if (showToast) {
                            android.widget.Toast.makeText(
                                this, "Ошибка обновления: ${errorMessage ?: "сеть недоступна"}",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
    }

    private fun finishBusy() {
        busy = false
        selectingAutomatically = false
        cancelRequested = false
        runOnUiThread {
            setButtonsEnabled(true)
            updateStatus()
        }
    }

    private fun publish(message: String) {
        runOnUiThread {
            detailText.text = message
            updateStatus()
            updateNodeCount()
        }
    }

    private fun animateText(target: TextView, message: String) {
        if (target.text.toString() == message) return
        target.animate().cancel()
        target.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction {
                target.text = message
                target.animate().alpha(1f).setDuration(170L).start()
            }
            .start()
    }

    private fun setDetails(message: String) {
        if (::detailText.isInitialized) animateText(detailText, message)
    }

    private fun setState(message: String) {
        if (::stateText.isInitialized) animateText(stateText, message)
    }

    private fun updateConnectionAnimation() {
        if (!::connectButton.isInitialized || !::connectButtonLabel.isInitialized) return
        val active = selectingAutomatically ||
            VpnStatus.state.value == VpnConnectionState.CONNECTING

        if (active) {
            if (connectionPulse?.isStarted == true) return
            connectionPulse?.cancel()
            val interpolator = AccelerateDecelerateInterpolator()
            val scaleX = ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 1.045f).apply {
                duration = 850L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val scaleY = ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 1.045f).apply {
                duration = 850L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val labelAlpha = ObjectAnimator.ofFloat(connectButtonLabel, View.ALPHA, 0.78f, 1f).apply {
                duration = 850L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            connectionPulse = AnimatorSet().apply {
                playTogether(scaleX, scaleY, labelAlpha)
                start()
            }
        } else {
            connectionPulse?.cancel()
            connectionPulse = null
            connectButton.animate().cancel()
            connectButtonLabel.animate().cancel()
            connectButton.scaleX = 1f
            connectButton.scaleY = 1f
            connectButtonLabel.alpha = 1f
        }
    }

    private fun stopConnectionAnimation() {
        connectionPulse?.cancel()
        connectionPulse = null
        if (::connectButton.isInitialized) {
            connectButton.scaleX = 1f
            connectButton.scaleY = 1f
        }
        if (::connectButtonLabel.isInitialized) connectButtonLabel.alpha = 1f
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        refreshButton.isEnabled = enabled && !refreshingSubscriptions
        refreshButton.alpha = if (enabled && !refreshingSubscriptions) 1f else 0.55f
        diagnosticButton.isEnabled = enabled && !diagnosticRunning
        diagnosticButton.alpha = if (enabled && !diagnosticRunning) 1f else 0.55f
        connectButton.isEnabled = true
        connectButton.alpha = 1f
    }

    private fun requestBackgroundOperationAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            BackgroundAccessHelper.requestNotificationPermission(this, 702)
        } else {
            handler.postDelayed({
                BackgroundAccessHelper.requestBatteryExemption(this)
            }, 900L)
        }
    }

    @Deprecated("Compatibility callback for Android 13+ notification permission")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 702) {
            handler.postDelayed({
                BackgroundAccessHelper.requestBatteryExemption(this)
            }, 500L)
        }
    }

    private fun updateStatus() {
        if (!::stateText.isInitialized) return
        when (VpnStatus.state.value) {
            VpnConnectionState.CONNECTED -> {
                animateText(stateText, "Подключено")
                val id = VpnStatus.activeConnectionId.value
                val node = id?.let { ConnectionStore.find(this, it) }
                animateText(serverText, "Сервер: ${node?.name ?: "автоматически выбран"}")
            }
            VpnConnectionState.CONNECTING -> {
                animateText(stateText, "Подключаюсь…")
                animateText(serverText, "Сервер: автоматически")
            }
            VpnConnectionState.ERROR -> {
                animateText(stateText, "Ошибка соединения")
                animateText(serverText, "Повторный выбор сервера")
            }
            VpnConnectionState.DISCONNECTED -> {
                animateText(stateText, "Отключено")
                animateText(serverText, "Сервер: автоматически")
            }
        }
        animateText(connectButtonLabel, when {
            selectingAutomatically -> "ОТМЕНИТЬ\nПОДБОР"
            VpnStatus.state.value == VpnConnectionState.CONNECTED -> "ОТКЛЮЧИТЬ\nVPN"
            VpnStatus.state.value == VpnConnectionState.CONNECTING -> "ПОДКЛЮЧЕНИЕ…"
            VpnStatus.state.value == VpnConnectionState.ERROR -> "ПОВТОРИТЬ"
            else -> "ПОДКЛЮЧИТЬ"
        })
        updateConnectionAnimation()
        if (::lastRefreshText.isInitialized) lastRefreshText.text = lastRefreshSummary()
    }

    private fun updateNodeCount() {
        if (::nodesText.isInitialized) {
            nodesText.text = "Серверов: ${ConnectionStore.loadSubscriptionCandidates(this).size}"
        }
    }

    private val statusTicker = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 1500L)
        }
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.START
        }

    private fun card(color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(21).toFloat()
            setStroke(dp(1), 0xFF263A55.toInt())
        }
    }

    private fun createConnectionOrb(): FrameLayout {
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF15243A.toInt())
                setStroke(dp(2), 0xFF9BC9F5.toInt())
            }
            elevation = dp(10).toFloat()
        }
        val inner = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFB7D9FA.toInt(), 0xFF4B83BF.toInt(), 0xFF283A73.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xFFDDEEFF.toInt())
            }
        }
        connectButtonLabel = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 16f
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
            setTextColor(WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        inner.addView(
            connectButtonLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        outer.addView(
            inner,
            FrameLayout.LayoutParams(dp(174), dp(174), Gravity.CENTER)
        )
        return outer
    }

    private fun button(text: String) =
        Button(this).apply {
            this.text = text
            textSize = 12f
            letterSpacing = 0.04f
            setTextColor(WHITE)
            background = GradientDrawable().apply {
                setColor(PANEL_LIGHT)
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0xFF314966.toInt())
            }
            isAllCaps = false
            minHeight = dp(52)
            stateListAnimator = null
        }

    private fun marginParams(bottom: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(bottom) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onStop() {
        stopConnectionAnimation()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::connectButton.isInitialized) updateConnectionAnimation()
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        stopConnectionAnimation()
        executor.shutdownNow()
        subscriptionExecutor.shutdownNow()
        connectivityExecutor.shutdownNow()
        super.onDestroy()
    }
}
