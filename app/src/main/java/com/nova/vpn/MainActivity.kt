package com.nova.vpn

import android.animation.ArgbEvaluator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.VpnService
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val palette: NovaPalette get() = NovaAppearance.palette(this)
    private val bgColor: Int get() = palette.background
    private val panelColor: Int get() = palette.panel
    private val panelLightColor: Int get() = palette.panelLight
    private val accentColor: Int get() = palette.accent
    private val textColor: Int get() = palette.text
    private val mutedColor: Int get() = palette.muted
    private var displayedTheme: NovaTheme? = null
    private var tapAnimator: AnimatorSet? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val diagnosticExecutor = Executors.newSingleThreadExecutor()
    private val subscriptionExecutor = Executors.newSingleThreadExecutor()
    private val geoExecutor = Executors.newSingleThreadExecutor()
    private val connectionSnapshotExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var connectionSnapshotById: Map<String, SavedConnection> = emptyMap()
    private var connectionSnapshotMode: SubscriptionMode? = null
    private var connectionSnapshotRequestedMode: SubscriptionMode? = null
    private var connectionSnapshotRequestId = 0L
    private var serverScreenOpening = false
    private var geoLookupConnectionId: String? = null
    private var connectionPulse: AnimatorSet? = null
    private var idlePulse: AnimatorSet? = null
    private var ambientAnimator: ValueAnimator? = null
    private lateinit var backgroundGradient: GradientDrawable
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stateText: TextView
    private lateinit var detailText: TextView
    private lateinit var nodesText: TextView
    private lateinit var serverText: TextView
    private lateinit var connectButton: FrameLayout
    private lateinit var connectButtonLabel: TextView
    private lateinit var routeMapView: NovaRouteMapView
    private lateinit var refreshButton: Button
    private lateinit var lastRefreshText: TextView
    private lateinit var sessionText: TextView
    private lateinit var sourceSummaryText: TextView
    private lateinit var blacklistModeCard: LinearLayout
    private lateinit var whitelistModeCard: LinearLayout
    private lateinit var blacklistModeTitle: TextView
    private lateinit var whitelistModeTitle: TextView
    private lateinit var blacklistModeSubtitle: TextView
    private lateinit var whitelistModeSubtitle: TextView
    private lateinit var blacklistModeStatus: TextView
    private lateinit var whitelistModeStatus: TextView
    private lateinit var diagnosticText: TextView
    private lateinit var killSwitchStatusText: TextView
    private lateinit var killSwitchToggle: Switch
    private lateinit var diagnosticButton: Button
    @Volatile private var diagnosticRunning = false
    @Volatile private var refreshingSubscriptions = false
    @Volatile private var pendingRefreshMode: SubscriptionMode? = null
    @Volatile private var pendingRefreshShowToast = false
    @Volatile private var busy = false
    @Volatile private var selectingAutomatically = false
    @Volatile private var cancelRequested = false

    companion object {
        private const val VPN_PERMISSION_REQUEST = 701
        private const val MAX_AUTOPICK_CANDIDATES = 1_200
        private const val MAX_RANK_CANDIDATES = 420
        private const val VPN_START_TIMEOUT_MS = 18_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        displayedTheme = NovaAppearance.selected(this)
        applySystemBars()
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
        backgroundGradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.gradientTop, palette.gradientMiddle, palette.gradientBottom)
        )

        val screen = FrameLayout(this).apply { background = backgroundGradient }
        screen.addView(WinterSnowView(this), FrameLayout.LayoutParams(-1, -1))
        routeMapView = NovaRouteMapView(this).apply { alpha = 0.96f }
        screen.addView(routeMapView, FrameLayout.LayoutParams(-1, dp(230), Gravity.TOP))

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(7))
        }
        screen.addView(shell, FrameLayout.LayoutParams(-1, -1))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(5), dp(4), dp(15))
        }
        scroll.addView(page)
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(12))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(
            NovaIconView(this, NovaIconKind.SNOW, accentColor),
            LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
        )
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(label("NOVA VPN", 25f, textColor, true).apply {
            letterSpacing = 0.045f
        })
        brandText.addView(label("WINTER NETWORK  ·  SECURE CONNECTION", 8f, accentColor, true).apply {
            letterSpacing = 0.055f
            setPadding(0, dp(2), 0, 0)
        })
        brand.addView(brandText)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(
            NovaIconView(this, NovaIconKind.SHIELD, accentColor),
            LinearLayout.LayoutParams(dp(38), dp(38))
        )
        page.addView(header)

        page.addView(label("РЕЖИМ РАБОТЫ", 9f, mutedColor, true).apply {
            letterSpacing = 0.12f
            setPadding(dp(2), 0, 0, dp(6))
        })
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        blacklistModeCard = createModeCard(SubscriptionMode.BLACKLIST)
        whitelistModeCard = createModeCard(SubscriptionMode.WHITELIST)
        modeRow.addView(
            blacklistModeCard,
            LinearLayout.LayoutParams(0, dp(80), 1f).apply { marginEnd = dp(5) }
        )
        modeRow.addView(
            whitelistModeCard,
            LinearLayout.LayoutParams(0, dp(80), 1f).apply { marginStart = dp(5) }
        )
        page.addView(modeRow, marginParams(bottom = 12))
        updateModeSelection()

        val statusCard = card(panelColor).apply {
            setPadding(dp(15), dp(12), dp(15), dp(11))
        }
        statusCard.addView(label("СОСТОЯНИЕ VPN", 9f, mutedColor, true).apply {
            letterSpacing = 0.12f
        })
        stateText = label("Отключено", 20f, textColor, true).apply {
            setPadding(0, dp(4), 0, 0)
        }
        statusCard.addView(stateText)
        detailText = label("Защищённый канал готов к запуску.", 12f, mutedColor).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        statusCard.addView(detailText)
        page.addView(statusCard, marginParams(bottom = 8))

        connectButton = createConnectControl()
        page.addView(
            connectButton,
            LinearLayout.LayoutParams(-1, dp(82)).apply {
                gravity = Gravity.CENTER
                leftMargin = dp(12)
                rightMargin = dp(12)
                topMargin = dp(9)
                bottomMargin = dp(8)
            }
        )
        connectButton.setOnClickListener {
            animateConnectTap()
            handleConnectionButtonClick()
        }

        page.addView(label("ЗАЩИЩЁННЫЙ КАНАЛ NOVA", 10f, mutedColor, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.13f
            setPadding(0, dp(1), 0, dp(11))
        })

        val serverAndSession = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val serverCard = card(panelColor).apply {
            setPadding(dp(13), dp(10), dp(13), dp(10))
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
        }
        serverCard.addView(label("СЕРВЕР", 10f, mutedColor, true))
        serverText = label("Авто", 17f, textColor, true).apply {
            setPadding(0, dp(5), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        serverCard.addView(serverText)
        serverCard.addView(label("Нажми, чтобы выбрать", 10f, accentColor).apply {
            setPadding(0, dp(3), 0, 0)
        })
        serverCard.setOnClickListener { openServers() }
        NovaAnimations.attachPress(serverCard)

        val sessionCard = card(panelColor).apply {
            setPadding(dp(13), dp(10), dp(13), dp(10))
        }
        sessionCard.addView(label("СЕССИЯ", 10f, mutedColor, true))
        sessionText = label("00:00", 17f, textColor, true).apply {
            setPadding(0, dp(5), 0, 0)
        }
        sessionCard.addView(sessionText)
        sessionCard.addView(label("Время подключения", 10f, mutedColor).apply {
            setPadding(0, dp(3), 0, 0)
        })

        serverAndSession.addView(serverCard, LinearLayout.LayoutParams(0, dp(94), 1f).apply {
            marginEnd = dp(5)
        })
        serverAndSession.addView(sessionCard, LinearLayout.LayoutParams(0, dp(94), 1f).apply {
            marginStart = dp(5)
        })
        page.addView(serverAndSession, marginParams(bottom = 9))

        val stats = card(panelColor).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        nodesText = label("Серверов: 0", 14f, textColor, true)
        stats.addView(nodesText)
        sourceSummaryText = label(sourceSummary(SubscriptionManager.loadMode(this)), 11f, mutedColor).apply {
            setPadding(0, dp(3), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        stats.addView(sourceSummaryText)
        lastRefreshText = label(lastRefreshSummary(), 10f, mutedColor).apply {
            setPadding(0, dp(3), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        stats.addView(lastRefreshText)
        diagnosticText = label("Интернет и Telegram ещё не проверялись.", 10f, mutedColor).apply {
            setPadding(0, dp(4), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        stats.addView(diagnosticText)
        page.addView(stats, marginParams(bottom = 8))

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        refreshButton = button("ОБНОВИТЬ")
        diagnosticButton = button("ПРОВЕРИТЬ")
        actionRow.addView(
            refreshButton,
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(5) }
        )
        actionRow.addView(
            diagnosticButton,
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(5) }
        )
        page.addView(actionRow, marginParams(bottom = 9))
        refreshButton.setOnClickListener { refreshSubscriptions(showToast = true) }
        diagnosticButton.setOnClickListener { runDiagnostics() }

        page.addView(label("NOVA VPN  ·  v" + BuildConfig.VERSION_NAME, 10f, mutedColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        })

        shell.addView(
            NovaBottomNavigation.create(this, NovaTab.HOME),
            LinearLayout.LayoutParams(-1, dp(78))
        )
        setContentView(screen)
        NovaAnimations.attachPress(refreshButton)
        NovaAnimations.attachPress(diagnosticButton)
    }

    private fun roundedBackground(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), palette.border)
        }

    private fun openServers() {
        if (serverScreenOpening) return
        serverScreenOpening = true
        try {
            startActivity(Intent(this, ServersActivity::class.java))
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        } catch (error: RuntimeException) {
            serverScreenOpening = false
            android.util.Log.e("NOVA", "Не удалось открыть экран серверов", error)
            android.widget.Toast.makeText(
                this,
                "Не удалось открыть серверы: " + (error.message ?: "ошибка запуска"),
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun sourceSummary(mode: SubscriptionMode): String {
        val count = SubscriptionManager.sourcesFor(mode).size +
            UserSubscriptionStore.load(this).count { it.mode == mode }
        val noun = when {
            count % 10 == 1 && count % 100 != 11 -> "источник"
            count % 10 in 2..4 && count % 100 !in 12..14 -> "источника"
            else -> "источников"
        }
        return "$count $noun · режим ${mode.shortTitle} · автообновление каждый час"
    }

    private fun lastRefreshSummary(
        mode: SubscriptionMode = SubscriptionManager.loadMode(this)
    ): String {
        val timestamp = SubscriptionManager.lastRefresh(this, mode)
        if (timestamp <= 0L) return "Последнее обновление ${mode.shortTitle}: ещё не выполнялось"
        val formatted = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            .format(Date(timestamp))
        return "Последнее обновление ${mode.shortTitle}: $formatted"
    }

    private fun createModeCard(mode: SubscriptionMode): LinearLayout {
        val isBlacklist = mode == SubscriptionMode.BLACKLIST
        val title = label(if (isBlacklist) "ЧС" else "БС", 19f, textColor, true)
        val subtitle = label(if (isBlacklist) "Чёрный список" else "Белый список", 11f, mutedColor)
            .apply { setPadding(0, dp(1), 0, 0) }
        val status = label("НАЖМИТЕ ДЛЯ ВЫБОРА", 9f, mutedColor, true).apply {
            letterSpacing = 0.04f
            setPadding(0, dp(2), 0, 0)
        }
        if (isBlacklist) {
            blacklistModeTitle = title
            blacklistModeSubtitle = subtitle
            blacklistModeStatus = status
        } else {
            whitelistModeTitle = title
            whitelistModeSubtitle = subtitle
            whitelistModeStatus = status
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(8), dp(13), dp(8))
            minimumHeight = dp(80)
            elevation = dp(3).toFloat()
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            addView(title)
            addView(subtitle)
            addView(status)
            setOnClickListener { selectMode(mode) }
            NovaAnimations.attachPress(this)
        }
    }

    private fun modeBackground(mode: SubscriptionMode, selected: Boolean) =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (selected) {
                intArrayOf(palette.selectedStart, palette.selectedEnd)
            } else {
                intArrayOf(palette.unselectedStart, palette.unselectedEnd)
            }
        ).apply {
            cornerRadius = dp(18).toFloat()
            setStroke(
                if (selected) dp(2) else dp(1),
                if (selected) palette.accent else palette.border
            )
        }

    private fun selectMode(mode: SubscriptionMode) {
        val previous = SubscriptionManager.loadMode(this)
        if (previous == mode) {
            updateModeSelection(animate = true)
            return
        }

        val previousState = VpnStatus.state.value
        if (busy) {
            cancelRequested = true
            AutoVlessVpnService.stop(this)
        } else if (previousState == VpnConnectionState.CONNECTED ||
            previousState == VpnConnectionState.CONNECTING ||
            previousState == VpnConnectionState.VERIFYING
        ) {
            AutoVlessVpnService.stop(this)
        }

        SubscriptionManager.saveMode(this, mode)
        updateModeSelection(animate = true)
        updateNodeCount()
        lastRefreshText.text = lastRefreshSummary(mode)
        setDetails(
            if (busy || previousState == VpnConnectionState.CONNECTED ||
                previousState == VpnConnectionState.CONNECTING ||
                previousState == VpnConnectionState.VERIFYING
            ) {
                "Режим " + mode.shortTitle + " выбран. Следующее подключение будет использовать его подписки."
            } else {
                "Выбран режим " + mode.fullTitle + ". Обновляю его отдельные подписки…"
            }
        )
        refreshSubscriptions(showToast = false, mode = mode)
    }

    private fun updateModeSelection(animate: Boolean = false) {
        if (!::blacklistModeCard.isInitialized || !::whitelistModeCard.isInitialized) return
        val selected = SubscriptionManager.loadMode(this)
        val blacklistSelected = selected == SubscriptionMode.BLACKLIST
        blacklistModeCard.background = modeBackground(SubscriptionMode.BLACKLIST, blacklistSelected)
        whitelistModeCard.background = modeBackground(SubscriptionMode.WHITELIST, !blacklistSelected)
        blacklistModeTitle.setTextColor(if (blacklistSelected) textColor else mutedColor)
        whitelistModeTitle.setTextColor(if (!blacklistSelected) textColor else mutedColor)
        blacklistModeSubtitle.setTextColor(if (blacklistSelected) accentColor else mutedColor)
        whitelistModeSubtitle.setTextColor(if (!blacklistSelected) accentColor else mutedColor)
        blacklistModeStatus.text = if (blacklistSelected) "● ВЫБРАНО" else "НАЖМИТЕ ДЛЯ ВЫБОРА"
        whitelistModeStatus.text = if (!blacklistSelected) "● ВЫБРАНО" else "НАЖМИТЕ ДЛЯ ВЫБОРА"
        blacklistModeStatus.setTextColor(if (blacklistSelected) accentColor else mutedColor)
        whitelistModeStatus.setTextColor(if (!blacklistSelected) accentColor else mutedColor)
        if (animate) {
            val activeCard = if (blacklistSelected) blacklistModeCard else whitelistModeCard
            val inactiveCard = if (blacklistSelected) whitelistModeCard else blacklistModeCard
            activeCard.animate().cancel()
            inactiveCard.animate().cancel()
            activeCard.animate()
                .alpha(0.86f)
                .scaleX(0.975f)
                .scaleY(0.975f)
                .setDuration(100L)
                .withEndAction {
                    activeCard.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(300L)
                        .setInterpolator(OvershootInterpolator(1.08f))
                        .start()
                }
                .start()
            inactiveCard.animate()
                .alpha(0.76f)
                .setDuration(100L)
                .withEndAction {
                    inactiveCard.animate()
                        .alpha(0.92f)
                        .setDuration(220L)
                        .setInterpolator(AccelerateDecelerateInterpolator())
                        .start()
                }
                .start()
        }
    }

    private fun setModeCardsEnabled(enabled: Boolean) {
        if (!::blacklistModeCard.isInitialized || !::whitelistModeCard.isInitialized) return
        // Mode selection must never be disabled by subscription refresh or VPN startup.
        listOf(blacklistModeCard, whitelistModeCard).forEach { card ->
            card.isEnabled = true
            card.isClickable = true
            card.alpha = 1f
        }
    }

    private fun runDiagnostics() {
        if (busy || diagnosticRunning) return
        diagnosticRunning = true
        diagnosticButton.isEnabled = false
        diagnosticButton.alpha = 0.55f
        diagnosticText.text = "Проверяю интернет и доступность Telegram…"

        diagnosticExecutor.execute {
            val vpnActive = VpnStatus.state.value == VpnConnectionState.CONNECTED ||
                VpnStatus.state.value == VpnConnectionState.VERIFYING
            val result = TunnelConnectivityChecker.check(throughProxy = vpnActive)
            val via = if (vpnActive) "через VPN" else "без VPN"
            val message = when {
                result.internetAvailable && result.telegramAvailable ->
                    "Интернет и Telegram доступны · ${result.elapsedMs} мс · $via"
                result.internetAvailable ->
                    "Интернет доступен, но Telegram не прошёл проверку · $via"
                result.telegramAvailable ->
                    "Telegram отвечает, но общая проверка интернета не прошла · $via"
                else ->
                    "Интернет и Telegram не подтвердили доступность · $via"
            }
            runOnUiThread {
                diagnosticText.text = message
                diagnosticRunning = false
                diagnosticButton.isEnabled = !busy
                diagnosticButton.alpha = if (busy) 0.55f else 1f
            }
        }
    }

    private fun handleConnectionButtonClick() {
        connectButton.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when {
            selectingAutomatically -> {
                cancelRequested = true
                setDetails("Останавливаю автоматический подбор…")
                animateText(connectButtonLabel, "ОСТАНОВКА…")
                AutoVlessVpnService.stop(this)
                updateStatus()
            }
            VpnStatus.state.value == VpnConnectionState.CONNECTED -> {
                setDetails("Отключаю VPN…")
                animateText(connectButtonLabel, "ОТКЛЮЧАЮ…")
                AutoVlessVpnService.stop(this)
                updateStatus()
            }
            VpnStatus.state.value == VpnConnectionState.VERIFYING ||
                VpnStatus.state.value == VpnConnectionState.CONNECTING -> {
                if (busy) cancelRequested = true
                setDetails("Останавливаю VPN…")
                AutoVlessVpnService.stop(this)
                updateStatus()
            }
            busy -> {
                setDetails("Подбор уже выполняется. Подожди завершения или нажми «Отменить подбор».")
            }
            else -> requestVpnPermission()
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
        val selectedMode = SubscriptionManager.loadMode(this)
        busy = true
        selectingAutomatically = true
        cancelRequested = false
        setButtonsEnabled(false)
        setState("Подбираю сервер…")
        setDetails("Проверяю доступность подписочных узлов.")
        updateStatus()

        executor.execute {
            try {
                var candidates = ConnectionStore.loadSubscriptionCandidates(this, selectedMode)
                if (candidates.isEmpty()) {
                    val waitedForRefresh = refreshingSubscriptions
                    if (waitedForRefresh) {
                        val deadline = System.currentTimeMillis() + 20_000L
                        while (refreshingSubscriptions && !cancelRequested &&
                            System.currentTimeMillis() < deadline
                        ) Thread.sleep(200L)
                        candidates = ConnectionStore.loadSubscriptionCandidates(this, selectedMode)
                    } else {
                        val refresh = SubscriptionManager.refresh(this, selectedMode)
                        candidates = ConnectionStore.loadSubscriptionCandidates(this, selectedMode)
                        publish("Добавлено серверов: ${refresh.added}.")
                    }
                }
                val candidatePool = spreadCandidates(candidates)
                // Probe a whole wave of servers concurrently. TCP-only pings are used
                // for ordering; UDP-only Hysteria2/TUIC nodes remain available as fallbacks.
                val pingResults = SubscriptionManager.pingCandidates(
                    candidatePool.take(MAX_RANK_CANDIDATES),
                    maxConcurrent = 10,
                    timeoutMs = 4_500L,
                    connectTimeoutMs = 1_500
                )
                val latencyById = pingResults.associate { it.connection.id to it.latencyMs }
                val lastSuccessfulId = ConnectionStore.lastSuccessfulId(this)
                val fastestLatency = pingResults.firstOrNull()?.latencyMs ?: Long.MAX_VALUE
                val rememberedPing = pingResults.firstOrNull {
                    it.connection.id == lastSuccessfulId
                }
                val preferredPings = if (
                    rememberedPing != null &&
                    rememberedPing.latencyMs <= fastestLatency + 100L
                ) {
                    listOf(rememberedPing) + pingResults.filterNot {
                        it.connection.id == rememberedPing.connection.id
                    }
                } else {
                    pingResults
                }
                val ranked = preferredPings.map { it.connection }
                val rankedIds = ranked.mapTo(HashSet()) { it.id }
                // Preserve nodes that did not answer a TCP ping: some UDP servers
                // cannot be judged by a TCP port check but may still establish a tunnel.
                val fallback = candidatePool.filterNot { it.id in rankedIds }
                val rememberedFallback = fallback.firstOrNull { it.id == lastSuccessfulId }
                val automaticOrder = ranked +
                    listOfNotNull(rememberedFallback) +
                    fallback.filterNot { it.id == rememberedFallback?.id }
                val preferredId = ConnectionStore.selectedId(this)
                val preferredServer = candidatePool.firstOrNull { it.id == preferredId }
                val ordered = if (preferredServer != null) {
                    listOf(preferredServer) + automaticOrder.filterNot { it.id == preferredServer.id }
                } else {
                    automaticOrder
                }

                publish(
                    "Мягкая проверка: ${pingResults.size} ответивших узлов из ${candidatePool.size}. " +
                        "Пинг только задаёт порядок — остальные серверы тоже будут проверены."
                )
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
                        val networkConfig = NetworkConfigTransformer.apply(
                            rawConfig,
                            NetworkSettingsStore.load(this)
                        )
                        ConnectionPreferencesTransformer.apply(
                            networkConfig,
                            ConnectionPreferencesStore.load(this)
                        )
                    } catch (_: Exception) {
                        continue
                    }
                    if (LibboxValidator.validate(config).isFailure) continue
                    if (cancelRequested) break

                    // Do not let a previous attempt's CONNECTED state leak into this one.
                    val alreadyBlocking = KillSwitchManager.isBlocking(this) &&
                        VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
                    if (!alreadyBlocking && (
                        VpnStatus.state.value != VpnConnectionState.DISCONNECTED ||
                            VpnStatus.activeConnectionId.value != null
                    )) {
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

                    val probe = TunnelConnectivityChecker.check(isCancelled = { cancelRequested }, throughProxy = true)
                    if (probe.ready) {
                        if (cancelRequested) {
                            AutoVlessVpnService.stop(this)
                            break
                        }
                        AutoVlessVpnService.confirmConnected(this)
                        ConnectionStore.rememberSuccessful(this, candidate.id)
                        connected = true
                        val pingLabel = latencyById[candidate.id]?.let { "пинг $it мс" }
                            ?: "UDP-узел / TCP-пинг недоступен"
                        publish(
                            "Подключено · $pingLabel · интернет и Telegram проверены " +
                                "(${probe.elapsedMs} мс)"
                        )
                        break
                    }

                    val failedService = when {
                        !probe.internetAvailable && !probe.telegramAvailable ->
                            "интернет и Telegram"
                        !probe.internetAvailable -> "интернет"
                        else -> "Telegram"
                    }
                    publish("Узел не прошёл проверку ($failedService), проверяю следующий…")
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

        // Sample evenly so recently added feeds are represented, but always retain
        // the user's explicitly selected server even when it falls outside the sample.
        val sampled = LinkedHashMap<String, SavedConnection>()
        for (index in 0 until MAX_AUTOPICK_CANDIDATES) {
            val position = (((index + 0.5) * candidates.size) / MAX_AUTOPICK_CANDIDATES)
                .toInt()
                .coerceIn(0, candidates.lastIndex)
            val candidate = candidates[position]
            sampled.putIfAbsent(candidate.id, candidate)
        }
        val selectedServer = ConnectionStore.selectedId(this)
            ?.let { id -> candidates.firstOrNull { it.id == id } }
        if (selectedServer == null) return sampled.values.toList()
        sampled.putIfAbsent(selectedServer.id, selectedServer)
        return listOf(selectedServer) + sampled.values.filterNot { it.id == selectedServer.id }
    }

    private fun waitForVpnState(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (cancelRequested) return false
            when (VpnStatus.state.value) {
                VpnConnectionState.VERIFYING,
                VpnConnectionState.CONNECTED -> return true
                VpnConnectionState.ERROR,
                VpnConnectionState.KILL_SWITCH_ACTIVE -> return false
                else -> Thread.sleep(150L)
            }
        }
        return VpnStatus.state.value == VpnConnectionState.CONNECTED && !cancelRequested
    }

    private fun waitForVpnStopped(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            val state = VpnStatus.state.value
            if ((state == VpnConnectionState.DISCONNECTED ||
                    state == VpnConnectionState.KILL_SWITCH_ACTIVE) &&
                VpnStatus.activeConnectionId.value == null
            ) return true
            Thread.sleep(150L)
        }
        val state = VpnStatus.state.value
        return (state == VpnConnectionState.DISCONNECTED ||
            state == VpnConnectionState.KILL_SWITCH_ACTIVE) &&
            VpnStatus.activeConnectionId.value == null
    }



    private fun refreshSubscriptions(
        showToast: Boolean,
        mode: SubscriptionMode = SubscriptionManager.loadMode(this)
    ) {
        if (refreshingSubscriptions) {
            // Keep the most recently selected mode and refresh it after the current job.
            pendingRefreshMode = mode
            pendingRefreshShowToast = pendingRefreshShowToast || showToast
            runOnUiThread {
                if (::lastRefreshText.isInitialized) {
                    lastRefreshText.text = "Обновление " + mode.shortTitle + " поставлено в очередь…"
                }
            }
            return
        }

        refreshingSubscriptions = true
        runOnUiThread {
            refreshButton.isEnabled = false
            refreshButton.alpha = 0.55f
            lastRefreshText.text = "Обновляю подписки " + mode.shortTitle + "…"
        }

        subscriptionExecutor.execute {
            var result: RefreshResult? = null
            var errorMessage: String? = null
            try {
                result = SubscriptionManager.refresh(this, mode)
            } catch (e: Exception) {
                errorMessage = e.message ?: "ошибка сети"
            } finally {
                refreshingSubscriptions = false
                runOnUiThread {
                    refreshButton.isEnabled = !busy
                    refreshButton.alpha = if (busy) 0.55f else 1f
                    updateNodeCount(force = true)
                    lastRefreshText.text = lastRefreshSummary()

                    if (result != null && showToast) {
                        android.widget.Toast.makeText(
                            this,
                            "Обновлено: добавлено " + result.added,
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    } else if (result == null && showToast) {
                        android.widget.Toast.makeText(
                            this,
                            "Ошибка обновления: " + (errorMessage ?: "сеть недоступна"),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }

                    val queuedMode = pendingRefreshMode
                    val queuedToast = pendingRefreshShowToast
                    pendingRefreshMode = null
                    pendingRefreshShowToast = false
                    if (queuedMode != null && queuedMode != mode) {
                        refreshSubscriptions(queuedToast, queuedMode)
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

    private fun animateConnectTap() {
        if (!::connectButton.isInitialized) return
        tapAnimator?.cancel()
        tapAnimator = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 0.93f, 1.045f, 1f),
                ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 0.93f, 1.045f, 1f)
            )
            duration = 300L
            interpolator = OvershootInterpolator(0.65f)
            start()
        }
    }

    private fun updateConnectionAnimation() {
        if (!::connectButton.isInitialized || !::connectButtonLabel.isInitialized) return
        val active = selectingAutomatically ||
            VpnStatus.state.value == VpnConnectionState.CONNECTING ||
            VpnStatus.state.value == VpnConnectionState.VERIFYING
        val connected = VpnStatus.state.value == VpnConnectionState.CONNECTED

        if (active) {
            idlePulse?.cancel()
            idlePulse = null
            if (connectionPulse?.isStarted == true) return
            connectionPulse?.cancel()
            val interpolator = AccelerateDecelerateInterpolator()
            val scaleX = ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 1.022f).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val scaleY = ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 1.022f).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val labelAlpha = ObjectAnimator.ofFloat(connectButtonLabel, View.ALPHA, 0.72f, 1f).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val tilt = ObjectAnimator.ofFloat(connectButton, View.ROTATION, -0.25f, 0.25f).apply {
                duration = 2_000L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val glow = ObjectAnimator.ofFloat(connectButton, View.TRANSLATION_Z, dp(6).toFloat(), dp(12).toFloat()).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            connectionPulse = AnimatorSet().apply {
                playTogether(scaleX, scaleY, labelAlpha, tilt, glow)
                start()
            }
        } else {
            connectionPulse?.cancel()
            connectionPulse = null
            connectButtonLabel.alpha = 1f
            if (connected) {
                idlePulse?.cancel()
                idlePulse = null
                connectButton.scaleX = 1f
                connectButton.scaleY = 1f
            } else if (idlePulse?.isStarted != true) {
                idlePulse?.cancel()
                val interpolator = AccelerateDecelerateInterpolator()
                idlePulse = AnimatorSet().apply {
                    playTogether(
                        ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 1.012f).apply {
                            duration = 1_650L
                            repeatCount = ObjectAnimator.INFINITE
                            repeatMode = ObjectAnimator.REVERSE
                            this.interpolator = interpolator
                        },
                        ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 1.012f).apply {
                            duration = 1_650L
                            repeatCount = ObjectAnimator.INFINITE
                            repeatMode = ObjectAnimator.REVERSE
                            this.interpolator = interpolator
                        },
                        ObjectAnimator.ofFloat(connectButtonLabel, View.ALPHA, 0.88f, 1f).apply {
                            duration = 1_650L
                            repeatCount = ObjectAnimator.INFINITE
                            repeatMode = ObjectAnimator.REVERSE
                            this.interpolator = interpolator
                        }
                    )
                    start()
                }
            }
        }
    }

    private fun stopConnectionAnimation() {
        connectionPulse?.cancel()
        connectionPulse = null
        idlePulse?.cancel()
        idlePulse = null
        if (::connectButton.isInitialized) {
            connectButton.scaleX = 1f
            connectButton.scaleY = 1f
            connectButton.rotation = 0f
            connectButton.elevation = dp(10).toFloat()
        }
        tapAnimator?.cancel()
        tapAnimator = null
        if (::connectButtonLabel.isInitialized) connectButtonLabel.alpha = 1f
    }

    private fun startAmbientAnimations() {
        if (!::backgroundGradient.isInitialized || ambientAnimator?.isStarted == true) return
        ambientAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7_500L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                val evaluator = ArgbEvaluator()
                val top = evaluator.evaluate(fraction, palette.gradientTop, palette.ambientTop) as Int
                val middle = evaluator.evaluate(fraction, palette.gradientMiddle, palette.ambientMiddle) as Int
                val bottom = evaluator.evaluate(fraction, palette.gradientBottom, palette.ambientBottom) as Int
                backgroundGradient.setColors(intArrayOf(top, middle, bottom))
            }
            start()
        }
        updateConnectionAnimation()
    }

    private fun stopAmbientAnimations() {
        ambientAnimator?.cancel()
        ambientAnimator = null
        stopConnectionAnimation()
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        refreshButton.isEnabled = enabled && !refreshingSubscriptions
        refreshButton.alpha = if (enabled && !refreshingSubscriptions) 1f else 0.55f
        diagnosticButton.isEnabled = enabled && !diagnosticRunning
        diagnosticButton.alpha = if (enabled && !diagnosticRunning) 1f else 0.55f
        connectButton.isEnabled = true
        connectButton.isClickable = true
        connectButton.alpha = 1f
        setModeCardsEnabled(true)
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
                val node = id?.let { connectionSnapshotById[it] }
                animateText(serverText, node?.name ?: "Автоматически выбран")
                val sessionPrefs = getSharedPreferences("nova_session", MODE_PRIVATE)
                var startedAt = sessionPrefs.getLong("started_at", 0L)
                if (startedAt <= 0L) {
                    startedAt = System.currentTimeMillis()
                    sessionPrefs.edit().putLong("started_at", startedAt).apply()
                }
                if (::sessionText.isInitialized) {
                    val elapsed = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
                    sessionText.text = String.format(
                        Locale.getDefault(), "%02d:%02d",
                        elapsed / 3600L, (elapsed % 3600L) / 60L
                    ) + ":" + String.format(Locale.getDefault(), "%02d", elapsed % 60L)
                }
            }
            VpnConnectionState.CONNECTING -> {
                animateText(stateText, "Подключаюсь…")
                val chosen = ConnectionStore.selectedId(this)?.let { connectionSnapshotById[it] }
                animateText(serverText, chosen?.name ?: "Авто")
            }
            VpnConnectionState.VERIFYING -> {
                animateText(stateText, "Проверяю трафик…")
                val id = VpnStatus.activeConnectionId.value
                val node = id?.let { connectionSnapshotById[it] }
                animateText(serverText, "Проверяю: ${node?.name ?: "сервер"}")
            }
            VpnConnectionState.ERROR -> {
                animateText(stateText, "Ошибка соединения")
                animateText(serverText, "Повторный выбор сервера")
            }
            VpnConnectionState.KILL_SWITCH_ACTIVE -> {
                animateText(stateText, "Защита активна")
                animateText(serverText, "Трафик заблокирован · переподключись или выключи защиту")
            }
            VpnConnectionState.DISCONNECTED -> {
                animateText(stateText, "Отключено")
                val chosen = ConnectionStore.selectedId(this)?.let { connectionSnapshotById[it] }
                animateText(serverText, chosen?.name ?: "Авто")
                getSharedPreferences("nova_session", MODE_PRIVATE).edit().remove("started_at").apply()
            }
        }
        if (::sessionText.isInitialized && VpnStatus.state.value != VpnConnectionState.CONNECTED) {
            sessionText.text = "00:00:00"
        }
        animateText(connectButtonLabel, when {
            selectingAutomatically -> "ОТМЕНИТЬ ПОДБОР"
            VpnStatus.state.value == VpnConnectionState.CONNECTED -> "ОТКЛЮЧИТЬ VPN"
            VpnStatus.state.value == VpnConnectionState.CONNECTING ||
                VpnStatus.state.value == VpnConnectionState.VERIFYING -> "ПОДКЛЮЧЕНИЕ…"
            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE -> "ПОДКЛЮЧИТЬ СНОВА"
            VpnStatus.state.value == VpnConnectionState.ERROR -> "ПОВТОРИТЬ"
            else -> "ПОДКЛЮЧИТЬ"
        })
        updateConnectionAnimation()
        updateRouteMap()
        if (::lastRefreshText.isInitialized) lastRefreshText.text = lastRefreshSummary()
    }

    private fun updateRouteMap() {
        if (!::routeMapView.isInitialized) return
        val state = VpnStatus.state.value
        val connected = state == VpnConnectionState.CONNECTED
        val connecting = selectingAutomatically ||
            state == VpnConnectionState.CONNECTING ||
            state == VpnConnectionState.VERIFYING
        routeMapView.setConnectionState(connected, connecting)

        if (!connected) {
            geoLookupConnectionId = null
            return
        }

        val id = VpnStatus.activeConnectionId.value ?: run {
            routeMapView.setDestinationPending()
            return
        }
        if (geoLookupConnectionId == id) return
        val saved = connectionSnapshotById[id]
        if (saved == null) {
            routeMapView.setDestinationPending()
            return
        }

        geoLookupConnectionId = id
        routeMapView.setDestinationPending()
        geoExecutor.execute {
            val profile = runCatching {
                ConnectionProfileParser.parse(saved.link)
            }.getOrNull()
            val resolved = ServerLocationLookup.knownFromLabel(saved.name)
                ?: profile?.let {
                    ServerLocationLookup.lookup(applicationContext, it.host)
                        ?: ServerLocationLookup.knownFromLabel(it.name.orEmpty())
                }
            runOnUiThread {
                if (!isFinishing && !isDestroyed &&
                    VpnStatus.state.value == VpnConnectionState.CONNECTED &&
                    VpnStatus.activeConnectionId.value == id &&
                    ::routeMapView.isInitialized
                ) {
                    routeMapView.setDestination(resolved)
                    if (resolved != null) {
                        animateText(serverText, resolved.country + " · " + saved.name)
                    }
                }
            }
        }
    }

    private fun updateKillSwitchStatus() {
        if (!::killSwitchStatusText.isInitialized) return
        if (::killSwitchToggle.isInitialized &&
            killSwitchToggle.isChecked != KillSwitchManager.isEnabled(this)
        ) {
            killSwitchToggle.isChecked = KillSwitchManager.isEnabled(this)
        }
        val enabled = KillSwitchManager.isEnabled(this)
        val blocking = KillSwitchManager.isBlocking(this) &&
            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
        val message = when {
            blocking -> "АКТИВЕН · весь трафик заблокирован"
            enabled && VpnStatus.state.value == VpnConnectionState.CONNECTED ->
                "ВКЛЮЧЁН · защита вооружена"
            enabled && VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE ->
                "АКТИВЕН · туннель блокирует трафик"
            enabled -> "ВООРУЖЁН · активируется при запуске VPN"
            else -> "ВЫКЛЮЧЕН · обычный режим"
        }
        killSwitchStatusText.text = message
        killSwitchStatusText.setTextColor(
            if (blocking) palette.warning else if (enabled) palette.success else mutedColor
        )
    }

    private fun onKillSwitchChanged(enabled: Boolean) {
        if (enabled) {
            KillSwitchManager.setEnabled(this, true)
            updateKillSwitchStatus()
            android.widget.Toast.makeText(
                this,
                "NOVA Kill Switch включён. При потере туннеля трафик будет заблокирован.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        if (KillSwitchManager.isBlocking(this) ||
            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
        ) {
            AlertDialog.Builder(this)
                .setTitle("Выключить Kill Switch?")
                .setMessage(
                    "Сейчас NOVA удерживает VPN-туннель и блокирует трафик. " +
                        "После выключения защиты интернет снова пойдёт напрямую."
                )
                .setPositiveButton("ВЫКЛЮЧИТЬ") { _, _ ->
                    KillSwitchManager.setEnabled(this, false)
                    AutoVlessVpnService.disableKillSwitch(this)
                    updateKillSwitchStatus()
                }
                .setNegativeButton("ОСТАВИТЬ ВКЛЮЧЁННЫМ") { _, _ ->
                    killSwitchToggle.isChecked = true
                }
                .setOnCancelListener {
                    killSwitchToggle.isChecked = true
                }
                .show()
        } else {
            KillSwitchManager.setEnabled(this, false)
            updateKillSwitchStatus()
        }
    }

    private fun updateNodeCount(force: Boolean = false) {
        if (!::nodesText.isInitialized) return
        val mode = SubscriptionManager.loadMode(this)

        if (!force && connectionSnapshotMode == mode) {
            nodesText.text = "Серверов " + mode.shortTitle + ": " + connectionSnapshotById.size
            if (::sourceSummaryText.isInitialized) {
                sourceSummaryText.text = sourceSummary(mode)
            }
            return
        }
        if (!force && connectionSnapshotRequestedMode == mode) return

        connectionSnapshotRequestedMode = mode
        val requestId = ++connectionSnapshotRequestId
        connectionSnapshotExecutor.execute {
            val result = runCatching {
                ConnectionStore.loadSubscriptionCandidates(applicationContext, mode)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestId != connectionSnapshotRequestId) {
                    return@runOnUiThread
                }
                connectionSnapshotRequestedMode = null
                if (SubscriptionManager.loadMode(this) != mode) return@runOnUiThread

                result.onSuccess { connections ->
                    connectionSnapshotById = connections.associateBy { it.id }
                    connectionSnapshotMode = mode
                    nodesText.text = "Серверов " + mode.shortTitle + ": " + connections.size
                    if (::sourceSummaryText.isInitialized) {
                        sourceSummaryText.text = sourceSummary(mode)
                    }
                    updateStatus()
                }.onFailure { error ->
                    android.util.Log.e("NOVA", "Не удалось загрузить локальные серверы", error)
                    nodesText.text = "Серверов " + mode.shortTitle + ": —"
                    if (::sourceSummaryText.isInitialized) {
                        sourceSummaryText.text = "Не удалось прочитать локальный список серверов"
                    }
                }
            }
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
            includeFontPadding = false
            gravity = Gravity.START
        }

    private fun card(color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        elevation = dp(4).toFloat()
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.cardStart, palette.cardMiddle, palette.cardEnd)
        ).apply {
            cornerRadius = dp(23).toFloat()
            setStroke(dp(1), palette.border)
        }
    }

    private fun createConnectControl(): FrameLayout {
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            elevation = dp(7).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xD2262036.toInt(), 0xE00B0A12.toInt())
            ).apply {
                cornerRadius = dp(25).toFloat()
                setStroke(dp(1), 0xB28F79D8.toInt())
            }
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(8), dp(17), dp(8))
        }

        val powerRing = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xB8211A32.toInt())
                setStroke(dp(1), 0xA99E8BEA.toInt())
            }
            elevation = dp(2).toFloat()
        }
        powerRing.addView(
            NovaIconView(this, NovaIconKind.POWER, 0xFFF0EAFF.toInt()),
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
        )
        content.addView(
            powerRing,
            LinearLayout.LayoutParams(dp(50), dp(50)).apply { marginEnd = dp(13) }
        )

        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connectButtonLabel = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 14f
            letterSpacing = 0.025f
            gravity = Gravity.START
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        textColumn.addView(connectButtonLabel)
        textColumn.addView(TextView(this).apply {
            text = "ЗАПУСТИТЬ ЗАЩИЩЁННЫЙ КАНАЛ"
            textSize = 9f
            letterSpacing = 0.025f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(0xFFBDB4D0.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        content.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
        outer.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        NovaAnimations.attachPress(outer)
        return outer
    }

    private fun button(text: String) =
        Button(this).apply {
            this.text = text
            textSize = 12f
            letterSpacing = 0.04f
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(palette.buttonStart, palette.buttonEnd)
            ).apply {
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), palette.buttonStroke)
            }
            isAllCaps = false
            minHeight = dp(52)
            stateListAnimator = null
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            NovaAnimations.attachPress(this)
        }

    private fun marginParams(bottom: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(bottom) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onStop() {
        stopAmbientAnimations()
        super.onStop()
    }

    private fun applySystemBars() {
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
        val lightFlags = if (palette.lightSystemBars) {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                } else 0
        } else 0
        window.decorView.systemUiVisibility = lightFlags
    }

    override fun onResume() {
        super.onResume()
        serverScreenOpening = false
        if (displayedTheme != null && displayedTheme != NovaAppearance.selected(this)) {
            displayedTheme = NovaAppearance.selected(this)
            recreate()
            return
        }
        updateNodeCount(force = connectionSnapshotMode == SubscriptionManager.loadMode(this))
        startAmbientAnimations()
        if (::connectButton.isInitialized) updateConnectionAnimation()
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        stopAmbientAnimations()
        executor.shutdownNow()
        diagnosticExecutor.shutdownNow()
        geoExecutor.shutdownNow()
        connectionSnapshotRequestId++
        connectionSnapshotExecutor.shutdownNow()
        subscriptionExecutor.shutdownNow()
        super.onDestroy()
    }
}
