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
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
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
    private val executor = Executors.newSingleThreadExecutor()
    private val diagnosticExecutor = Executors.newSingleThreadExecutor()
    private val subscriptionExecutor = Executors.newSingleThreadExecutor()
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
    private lateinit var refreshButton: Button
    private lateinit var lastRefreshText: TextView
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
    private lateinit var happLinkCard: LinearLayout
    private lateinit var diagnosticButton: Button
    @Volatile private var diagnosticRunning = false
    @Volatile private var refreshingSubscriptions = false
    @Volatile private var busy = false
    @Volatile private var selectingAutomatically = false
    @Volatile private var cancelRequested = false

    companion object {
        private const val VPN_PERMISSION_REQUEST = 701
        private const val BG = 0xFF07150F.toInt()
        private const val PANEL = 0xFF102219.toInt()
        private const val PANEL_LIGHT = 0xFF183025.toInt()
        private const val ICE = 0xFFB6ED76.toInt()
        private const val WHITE = 0xFFEAF3E9.toInt()
        private const val MUTED = 0xFF91A79A.toInt()
        private const val HAPP_CHS_LINK = "happ://crypt5/fzvdrZMp9JgoiO9hAOQqC4PH10uKJC8MEQHAzceiVEid4gcSpXJf5GDUj+XBtCR1ulwbE0B8jmSlv9j2kla3fmkZgnTyN8uhIzsKV5F+utNHcLewF01iTTyCWyYHs8TwLgw47M23rqQ=dHHg8QJhwimT2FEgv3/tMe5Lq8iR81TuPWfA0kC5d+eT/z+Pvo9picKjf/CCuaJAY78ig74wJ1kWHdtLt5+7BU85deR1lug+DE18U4uvNYex7WnLGMwylAIBcljxRGRSFtuZfnQnh0Yp0hzRuvj2zJ6JcjjFQ8OEj1uYS6KNU4xrvLDNV71JSQTwUJQQisIqcD8Y1K6lrcTlNCadA3k78WyBP2lz7Pfb2TWnUNVp2/y7JBqVVqz2EgurDcucsxyFiOFQ25tqmwlkYZz6tQjxbyUPFRzBQcBlgWhCZ6s6Lfc/LJCovOOPLthiYLHVUlDWSWmG+MpgsImWHQmCjGLOTBkkBXa1UMR44UbbNHC1RvG6qx5LFqn2/6+renF9RCJVsUAyBs1nyKYzCNaNXbDr5MfszqpOz92TN9UlO+wWn5o6ev0LcptdHJ+y2Yvs9ryJsMXR9c93ZG+Rya4uh1wOiI91Xv2fsS0wlOzw2SpfcdNgdsTo/00CPa5IJtx8owCsX+faoSDPhx36LujFWUXPw6YF5HiD/pFu22XL8cvdJT0ymWV3GUoXoY7Mwh6IdLs6pjqVNFLsragYMfyA5zci0DcherCFJw9MWUjvfQQc7vdIopRIXm/dq1CxeQoUUfg4VrZkUMlqCj09mORGfLtq/r8h+Llxl583fwyvT49ofoo=ff"
        private const val MAX_AUTOPICK_CANDIDATES = 1_200
        private const val MAX_RANK_CANDIDATES = 420
        private const val VPN_START_TIMEOUT_MS = 18_000L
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
        backgroundGradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF06140E.toInt(), 0xFF0D2118.toInt(), 0xFF071710.toInt())
        )
        val scroll = ScrollView(this).apply {
            background = backgroundGradient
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
                setStroke(dp(1), 0xFF5D8B4B.toInt())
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

        val modeSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        modeSection.addView(label("ВЫБЕРИТЕ ТИП ОГРАНИЧЕНИЙ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(8), 0, dp(10))
        })
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        blacklistModeCard = createModeCard(SubscriptionMode.BLACKLIST)
        whitelistModeCard = createModeCard(SubscriptionMode.WHITELIST)
        modeRow.addView(
            blacklistModeCard,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(7)
            }
        )
        modeRow.addView(
            whitelistModeCard,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(7)
            }
        )
        modeSection.addView(modeRow)
        root.addView(modeSection, marginParams(bottom = 16))
        updateModeSelection()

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
            handleConnectionButtonClick()
        }

        val stats = card(PANEL)
        root.addView(stats, marginParams(bottom = 14))
        stats.addView(label("ПОДПИСКИ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
        })
        nodesText = label("Серверов ЧС: 0", 18f, WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(3))
        }
        stats.addView(nodesText)
        sourceSummaryText = label(sourceSummary(SubscriptionManager.loadMode(this)), 12f, MUTED)
        stats.addView(sourceSummaryText)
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

        val protection = card(PANEL)
        root.addView(protection, marginParams(bottom = 14))
        val protectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val protectionLabels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        protectionLabels.addView(label("ЗАЩИТА СОЕДИНЕНИЯ", 10f, MUTED, true).apply {
            letterSpacing = 0.10f
        })
        protectionLabels.addView(label("NOVA KILL SWITCH", 16f, WHITE, true).apply {
            setPadding(0, dp(6), 0, 0)
        })
        protectionHeader.addView(
            protectionLabels,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        killSwitchToggle = Switch(this).apply {
            isChecked = KillSwitchManager.isEnabled(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(0xFFE8F6D9.toInt())
            trackTintList = ColorStateList.valueOf(0xFF5D8B4B.toInt())
            setOnCheckedChangeListener { _, enabled -> onKillSwitchChanged(enabled) }
        }
        protectionHeader.addView(killSwitchToggle)
        protection.addView(protectionHeader)

        killSwitchStatusText = label("", 12f, ICE, true).apply {
            setPadding(0, dp(11), 0, dp(7))
        }
        protection.addView(killSwitchStatusText)
        protection.addView(label(
            "При потере всех серверов NOVA оставляет VPN-туннель активным и блокирует трафик до восстановления подключения.",
            11f, MUTED
        ).apply { setPadding(0, 0, 0, dp(5)) })
        protection.addView(label(
            "Защита работает, пока Android держит VPN-службу запущенной. Принудительная остановка приложения и перезагрузка могут снять внутренний туннель.",
            10f, MUTED
        ))
        updateKillSwitchStatus()

        happLinkCard = card(PANEL_LIGHT)
        happLinkCard.addView(label("ЗАЩИЩЁННАЯ ПОДПИСКА · HAPP", 10f, ICE, true))
        happLinkCard.addView(label(
            "Ссылка crypt5 зашифрована для Happ и открывается там. NOVA не импортирует скрытые серверы из неё.",
            11f, MUTED
        ).apply { setPadding(0, dp(7), 0, dp(10)) })
        val openHappButton = button("ОТКРЫТЬ В HAPP")
        happLinkCard.addView(openHappButton)
        openHappButton.setOnClickListener { openHappSubscription() }
        root.addView(happLinkCard, marginParams(bottom = 14))
        happLinkCard.visibility = if (
            SubscriptionManager.loadMode(this) == SubscriptionMode.BLACKLIST
        ) View.VISIBLE else View.GONE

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

    private fun sourceSummary(mode: SubscriptionMode): String {
        val count = SubscriptionManager.sourcesFor(mode).size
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
        val title = label(
            if (isBlacklist) "ЧС · ЧЁРНЫЕ СПИСКИ" else "БС · БЕЛЫЕ СПИСКИ",
            13f, WHITE, true
        )
        val subtitle = label(
            if (isBlacklist) "Для сетей с блокировками" else "Для сетей с разрешёнными адресами",
            11f, MUTED
        ).apply {
            setPadding(0, dp(7), 0, dp(10))
        }
        val status = label("НАЖМИТЕ ДЛЯ ВЫБОРА", 9f, MUTED, true).apply {
            letterSpacing = 0.06f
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
            setPadding(dp(13), dp(15), dp(13), dp(14))
            minimumHeight = dp(112)
            elevation = dp(5).toFloat()
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(0x447AE274), null, null)
            addView(title)
            addView(subtitle)
            addView(status)
            setOnClickListener { selectMode(mode) }
        }
    }

    private fun modeBackground(mode: SubscriptionMode, selected: Boolean) =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            when {
                !selected -> intArrayOf(0xD512281D.toInt(), 0xC50D1E15.toInt())
                mode == SubscriptionMode.BLACKLIST ->
                    intArrayOf(0xF02B5036.toInt(), 0xE01A3B29.toInt(), 0xE5122C1D.toInt())
                else -> intArrayOf(0xF02C5540.toInt(), 0xE01A392A.toInt(), 0xE5122C1D.toInt())
            }
        ).apply {
            cornerRadius = dp(21).toFloat()
            setStroke(
                if (selected) dp(2) else dp(1),
                if (selected) 0xFFD2F9A5.toInt() else 0x557A9D7D.toInt()
            )
        }

    private fun selectMode(mode: SubscriptionMode) {
        if (busy || refreshingSubscriptions) return
        val previous = SubscriptionManager.loadMode(this)
        if (previous == mode) {
            updateModeSelection(animate = true)
            return
        }
        SubscriptionManager.saveMode(this, mode)
        updateModeSelection(animate = true)
        updateNodeCount()
        sourceSummaryText.text = sourceSummary(mode)
        lastRefreshText.text = "Обновляю источники режима ${mode.shortTitle}…"
        setDetails("Выбран режим ${mode.fullTitle}. Загружаю его отдельные подписки…")
        refreshSubscriptions(showToast = false, mode = mode)
    }

    private fun updateModeSelection(animate: Boolean = false) {
        if (!::blacklistModeCard.isInitialized || !::whitelistModeCard.isInitialized) return
        val selected = SubscriptionManager.loadMode(this)
        val blacklistSelected = selected == SubscriptionMode.BLACKLIST
        blacklistModeCard.background = modeBackground(SubscriptionMode.BLACKLIST, blacklistSelected)
        whitelistModeCard.background = modeBackground(SubscriptionMode.WHITELIST, !blacklistSelected)
        blacklistModeTitle.setTextColor(if (blacklistSelected) WHITE else MUTED)
        whitelistModeTitle.setTextColor(if (!blacklistSelected) WHITE else MUTED)
        blacklistModeSubtitle.setTextColor(if (blacklistSelected) 0xFFD9E8FF.toInt() else MUTED)
        whitelistModeSubtitle.setTextColor(if (!blacklistSelected) 0xFFD9F7FA.toInt() else MUTED)
        blacklistModeStatus.text = if (blacklistSelected) "● ВЫБРАНО" else "НАЖМИТЕ ДЛЯ ВЫБОРА"
        whitelistModeStatus.text = if (!blacklistSelected) "● ВЫБРАНО" else "НАЖМИТЕ ДЛЯ ВЫБОРА"
        blacklistModeStatus.setTextColor(if (blacklistSelected) ICE else MUTED)
        whitelistModeStatus.setTextColor(if (!blacklistSelected) 0xFF9DE7E9.toInt() else MUTED)
        if (::happLinkCard.isInitialized) {
            happLinkCard.visibility = if (blacklistSelected) View.VISIBLE else View.GONE
        }
        if (animate) {
            val activeCard = if (blacklistSelected) blacklistModeCard else whitelistModeCard
            activeCard.animate().cancel()
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(activeCard, View.SCALE_X, 0.97f, 1.025f, 1f).apply {
                        duration = 420L
                        interpolator = AccelerateDecelerateInterpolator()
                    },
                    ObjectAnimator.ofFloat(activeCard, View.SCALE_Y, 0.97f, 1.025f, 1f).apply {
                        duration = 420L
                        interpolator = AccelerateDecelerateInterpolator()
                    },
                    ObjectAnimator.ofFloat(activeCard, View.ALPHA, 0.82f, 1f).apply {
                        duration = 420L
                        interpolator = AccelerateDecelerateInterpolator()
                    }
                )
                start()
            }
        }
    }

    private fun setModeCardsEnabled(enabled: Boolean) {
        if (!::blacklistModeCard.isInitialized || !::whitelistModeCard.isInitialized) return
        blacklistModeCard.isEnabled = enabled
        whitelistModeCard.isEnabled = enabled
        blacklistModeCard.isClickable = enabled
        whitelistModeCard.isClickable = enabled
        blacklistModeCard.alpha = if (enabled) 1f else 0.6f
        whitelistModeCard.alpha = if (enabled) 1f else 0.6f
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
                val ordered = ranked +
                    listOfNotNull(rememberedFallback) +
                    fallback.filterNot { it.id == rememberedFallback?.id }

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
        if (refreshingSubscriptions) return
        refreshingSubscriptions = true
        runOnUiThread {
            refreshButton.isEnabled = false
            refreshButton.alpha = 0.55f
            setModeCardsEnabled(false)
            sourceSummaryText.text = sourceSummary(mode)
            lastRefreshText.text = "Обновление источников режима ${mode.shortTitle}…"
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
                    setModeCardsEnabled(!busy)
                    sourceSummaryText.text = sourceSummary(mode)
                    if (result != null) {
                        nodesText.text = "Серверов ${mode.shortTitle}: ${result.total}"
                        lastRefreshText.text = lastRefreshSummary(mode)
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
            VpnStatus.state.value == VpnConnectionState.CONNECTING ||
            VpnStatus.state.value == VpnConnectionState.VERIFYING
        val connected = VpnStatus.state.value == VpnConnectionState.CONNECTED

        if (active) {
            idlePulse?.cancel()
            idlePulse = null
            if (connectionPulse?.isStarted == true) return
            connectionPulse?.cancel()
            val interpolator = AccelerateDecelerateInterpolator()
            val scaleX = ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 1.05f).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            val scaleY = ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 1.05f).apply {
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
            connectionPulse = AnimatorSet().apply {
                playTogether(scaleX, scaleY, labelAlpha)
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
                        ObjectAnimator.ofFloat(connectButton, View.SCALE_X, 1f, 1.025f).apply {
                            duration = 1_650L
                            repeatCount = ObjectAnimator.INFINITE
                            repeatMode = ObjectAnimator.REVERSE
                            this.interpolator = interpolator
                        },
                        ObjectAnimator.ofFloat(connectButton, View.SCALE_Y, 1f, 1.025f).apply {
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
        }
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
                val top = evaluator.evaluate(fraction, 0xFF07150F.toInt(), 0xFF1B1240.toInt()) as Int
                val middle = evaluator.evaluate(fraction, 0xFF0D2118.toInt(), 0xFF23442E.toInt()) as Int
                val bottom = evaluator.evaluate(fraction, 0xFF071710.toInt(), 0xFF1A3524.toInt()) as Int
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
        setModeCardsEnabled(enabled && !refreshingSubscriptions)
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
            VpnConnectionState.VERIFYING -> {
                animateText(stateText, "Проверяю трафик…")
                val id = VpnStatus.activeConnectionId.value
                val node = id?.let { ConnectionStore.find(this, it) }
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
                animateText(serverText, "Сервер: автоматически")
            }
        }
        animateText(connectButtonLabel, when {
            selectingAutomatically -> "ОТМЕНИТЬ\nПОДБОР"
            VpnStatus.state.value == VpnConnectionState.CONNECTED -> "ОТКЛЮЧИТЬ\nVPN"
            VpnStatus.state.value == VpnConnectionState.CONNECTING ||
                VpnStatus.state.value == VpnConnectionState.VERIFYING -> "ПОДКЛЮЧЕНИЕ…"
            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE -> "ПОДКЛЮЧИТЬ\nСНОВА"
            VpnStatus.state.value == VpnConnectionState.ERROR -> "ПОВТОРИТЬ"
            else -> "ПОДКЛЮЧИТЬ"
        })
        updateConnectionAnimation()
        if (::lastRefreshText.isInitialized) lastRefreshText.text = lastRefreshSummary()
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
            if (blocking) 0xFFFFCF71.toInt() else if (enabled) 0xFFB6ED76.toInt() else MUTED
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

    private fun openHappSubscription() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(HAPP_CHS_LINK))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        if (intent.resolveActivity(packageManager) != null) {
            runCatching { startActivity(intent) }.onFailure {
                android.widget.Toast.makeText(
                    this,
                    "Не удалось открыть защищённую ссылку Happ.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        } else {
            android.widget.Toast.makeText(
                this,
                "Для этой crypt5-ссылки требуется приложение Happ. NOVA не расшифровывает защищённую подписку.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun updateNodeCount() {
        if (::nodesText.isInitialized) {
            val mode = SubscriptionManager.loadMode(this)
            nodesText.text = "Серверов ${mode.shortTitle}: ${ConnectionStore.loadSubscriptionCandidates(this, mode).size}"
            if (::sourceSummaryText.isInitialized) sourceSummaryText.text = sourceSummary(mode)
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
        elevation = dp(4).toFloat()
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xE5183024.toInt(), 0xD60D2018.toInt(), 0xDB142B20.toInt())
        ).apply {
            cornerRadius = dp(23).toFloat()
            setStroke(dp(1), 0x55D5E9FF.toInt())
        }
    }

    private fun createConnectionOrb(): FrameLayout {
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF10271B.toInt())
                setStroke(dp(2), 0xFFB6ED76.toInt())
            }
            elevation = dp(10).toFloat()
        }
        val inner = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFD7F99A.toInt(), 0xFF6CA84A.toInt(), 0xFF235A35.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xFFE8FFD0.toInt())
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
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xE5264932.toInt(), 0xD0132D20.toInt())
            ).apply {
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0x668CCB82.toInt())
            }
            isAllCaps = false
            minHeight = dp(52)
            stateListAnimator = null
            foreground = RippleDrawable(ColorStateList.valueOf(0x447AE274), null, null)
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

    override fun onResume() {
        super.onResume()
        startAmbientAnimations()
        updateKillSwitchStatus()
        if (::connectButton.isInitialized) updateConnectionAnimation()
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        stopAmbientAnimations()
        executor.shutdownNow()
        diagnosticExecutor.shutdownNow()
        subscriptionExecutor.shutdownNow()
        super.onDestroy()
    }
}
