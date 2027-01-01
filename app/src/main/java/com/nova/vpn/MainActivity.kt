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
import android.graphics.Color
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
import android.widget.TextView
import android.widget.ProgressBar
import android.widget.Switch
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
    private val subscriptionExecutor = Executors.newSingleThreadExecutor()
    private val geoExecutor = Executors.newSingleThreadExecutor()
    private val connectionSnapshotExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var connectionSnapshotById: Map<String, SavedConnection> = emptyMap()
    private var connectionSnapshotMode: SubscriptionMode? = null
    private var connectionSnapshotRequestedMode: SubscriptionMode? = null
    private var connectionSnapshotRequestId = 0L
    private var serverScreenOpening = false
    private var geoLookupConnectionId: String? = null
    private var geoLookupInProgressId: String? = null
    private var geoLookupRetryAfterMs = 0L
    private var userGeoLookupInFlight = false
    private var lastUserGeoLookupMs = 0L
    private var userLocationGeo: ServerGeoLocation? = null
    private var connectionPulse: AnimatorSet? = null
    private var idlePulse: AnimatorSet? = null
    private var ambientAnimator: ValueAnimator? = null
    private lateinit var backgroundGradient: GradientDrawable
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stateText: TextView
    private lateinit var detailText: TextView
    private lateinit var nodesText: TextView
    private lateinit var serverText: TextView
    private lateinit var serverMetaText: TextView
    private lateinit var connectButton: FrameLayout
    private lateinit var connectButtonLabel: TextView
    private lateinit var routeMapView: NovaRouteMapView
    private lateinit var encryptionView: NovaEncryptionView
    private lateinit var locationHintText: TextView
    private lateinit var modeControlsRow: LinearLayout
    private lateinit var blacklistModeButton: Button
    private lateinit var whitelistModeButton: Button
    private lateinit var nextServerButton: Button
    private var modeControlsAnimator: ValueAnimator? = null
    private var modeControlsTargetVisible: Boolean? = true
    private var nextServerButtonVisible = false
    private var firstRunBootstrapRequired = false
    private var bootstrapConfigReady = false
    private var bootstrapConfigsLoaded = false
    private var bootstrapMapReady = false
    private var bootstrapMapLoaded = false
    private var startupOverlay: FrameLayout? = null
    private var startupOverlayDetail: TextView? = null
    private lateinit var refreshButton: Button
    private lateinit var sourceSummaryText: TextView
    private lateinit var killSwitchStatusText: TextView
    private lateinit var killSwitchToggle: Switch
    @Volatile private var refreshingSubscriptions = false
    @Volatile private var pendingRefreshMode: SubscriptionMode? = null
    @Volatile private var pendingRefreshShowToast = false
    @Volatile private var busy = false
    @Volatile private var selectingAutomatically = false
    @Volatile private var cancelRequested = false
    @Volatile private var skipCurrentCandidateRequested = false

    companion object {
        const val EXTRA_RUN_SELECTED_CHECK = "com.nova.vpn.extra.RUN_SELECTED_CHECK"
        private const val VPN_PERMISSION_REQUEST = 701
        private const val MAX_AUTO_CANDIDATES = 400
        private const val VPN_START_TIMEOUT_MS = 13_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        displayedTheme = NovaAppearance.selected(this)
        firstRunBootstrapRequired = !getSharedPreferences("nova_first_launch", MODE_PRIVATE)
            .getBoolean("bootstrap_complete", false)
        applySystemBars()
        buildUi()
        SubscriptionRefreshScheduler.schedule(this)
        updateStatus()
        updateNodeCount()
        handler.post(statusTicker)
        requestBackgroundOperationAccess()
        requestUserLocationGeo(force = false)
        if (firstRunBootstrapRequired) beginFirstRunBootstrap()
        else if (SubscriptionManager.lastRefresh(this) == 0L ||
            System.currentTimeMillis() - SubscriptionManager.lastRefresh(this) > 55 * 60 * 1000L
        ) {
            refreshSubscriptions(showToast = false)
        }
        handleAutoCheckIntent(intent)
    }

    private fun buildUi() {
        backgroundGradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.gradientTop, palette.gradientMiddle, palette.gradientBottom)
        )
        val screen = FrameLayout(this).apply { background = backgroundGradient }
        routeMapView = NovaRouteMapView(this).apply {
            alpha = 1f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(7))
        }
        screen.addView(shell, FrameLayout.LayoutParams(-1, -1))
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(1), dp(4), dp(4))
        }
        shell.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(1), dp(4), dp(5))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(
            NovaIconView(this, NovaIconKind.SNOW, accentColor),
            LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) }
        )
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(label("NOVA VPN", 21f, textColor, true).apply {
            letterSpacing = 0.035f
        })
        brandText.addView(label("NEW YEAR 2027 · WINTER EDITION", 8f, accentColor, true).apply {
            letterSpacing = 0.045f
            setPadding(0, dp(1), 0, 0)
        })
        brand.addView(brandText)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(
            NovaIconView(this, NovaIconKind.SHIELD, accentColor),
            LinearLayout.LayoutParams(dp(34), dp(34))
        )
        page.addView(header)
        val winterGarland = FrameLayout(this)
        winterGarland.addView(View(this).apply {
            setBackgroundColor(0x667B6A9E)
        }, FrameLayout.LayoutParams(-1, dp(1), Gravity.CENTER_VERTICAL))
        val garlandLights = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(7), 0, dp(7), 0)
            background = GradientDrawable().apply {
                setColor(0xCC0A0B13.toInt())
                cornerRadius = dp(8).toFloat()
            }
        }
        val lightColors = intArrayOf(
            0xFFE56D82.toInt(), 0xFF78D8A5.toInt(), 0xFFFFD27A.toInt(),
            0xFF7BCBF0.toInt(), 0xFFE56D82.toInt(), 0xFF78D8A5.toInt(),
            0xFFFFD27A.toInt(), 0xFF7BCBF0.toInt()
        )
        lightColors.forEachIndexed { index, color ->
            val light = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(1), 0x66FFFFFF)
                }
                elevation = dp(2).toFloat()
            }
            garlandLights.addView(light, LinearLayout.LayoutParams(dp(6), dp(6)).apply {
                if (index != lightColors.lastIndex) marginEnd = dp(12)
            })
        }
        winterGarland.addView(garlandLights, FrameLayout.LayoutParams(-2, dp(14), Gravity.CENTER))
        page.addView(winterGarland, LinearLayout.LayoutParams(-1, dp(16)).apply {
            bottomMargin = dp(3)
        })

        modeControlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
        }
        blacklistModeButton = button("ЧС · ЧЁРНЫЙ СПИСОК").apply {
            textSize = 10f
            minHeight = dp(39)
            minimumHeight = dp(39)
        }
        whitelistModeButton = button("БС · БЕЛЫЙ СПИСОК").apply {
            textSize = 10f
            minHeight = dp(39)
            minimumHeight = dp(39)
        }
        modeControlsRow.addView(blacklistModeButton, LinearLayout.LayoutParams(0, dp(39), 1f).apply {
            marginEnd = dp(5)
        })
        modeControlsRow.addView(whitelistModeButton, LinearLayout.LayoutParams(0, dp(39), 1f).apply {
            marginStart = dp(5)
        })
        page.addView(modeControlsRow, LinearLayout.LayoutParams(-1, dp(43)).apply {
            bottomMargin = dp(5)
        })
        blacklistModeButton.setOnClickListener { selectMainSubscriptionMode(SubscriptionMode.BLACKLIST) }
        whitelistModeButton.setOnClickListener { selectMainSubscriptionMode(SubscriptionMode.WHITELIST) }
        updateMainModeButtons()

        val statusFill = Color.argb(190, Color.red(panelColor), Color.green(panelColor), Color.blue(panelColor))
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = NovaGlass.panel(this@MainActivity, palette, 17f, statusFill)
        }
        statusCard.addView(label("СОСТОЯНИЕ VPN", 8.5f, mutedColor, true).apply {
            letterSpacing = 0.11f
        })
        stateText = label("Отключено", 17f, textColor, true).apply {
            setPadding(0, dp(2), 0, 0)
        }
        statusCard.addView(stateText)
        detailText = label("Защищённый канал готов к запуску.", 10f, mutedColor).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        statusCard.addView(detailText)
        page.addView(statusCard, marginParams(bottom = 5))

        val mapStage = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(0xFF080B14.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0x665D4C94)
            }
            clipToOutline = true
            clipChildren = true
        }
        mapStage.addView(routeMapView, FrameLayout.LayoutParams(-1, -1))
        mapStage.addView(WinterSnowView(this).apply {
            alpha = 0.24f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(-1, -1))
        encryptionView = NovaEncryptionView(this, accentColor).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        mapStage.addView(encryptionView, FrameLayout.LayoutParams(-1, -1))
        page.addView(mapStage, LinearLayout.LayoutParams(-1, 0, 1f))

        val mapControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
        }
        locationHintText = label("ОПРЕДЕЛЯЮ РЕГИОН ПО IP…", 8.2f, accentColor, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = NovaGlass.panel(
                this@MainActivity, palette, 12f,
                Color.argb(175, Color.red(panelColor), Color.green(panelColor), Color.blue(panelColor))
            )
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            setOnClickListener { requestUserLocationGeo(force = true) }
        }
        mapControls.addView(locationHintText, LinearLayout.LayoutParams(0, dp(32), 1f).apply {
            marginEnd = dp(6)
        })
        nextServerButton = button("ДРУГОЙ СЕРВЕР").apply {
            textSize = 8.5f
            minHeight = dp(34)
            minimumHeight = dp(34)
            setPadding(dp(8), 0, dp(8), 0)
            visibility = View.GONE
            alpha = 0f
        }
        mapControls.addView(nextServerButton, LinearLayout.LayoutParams(dp(132), dp(34)))
        nextServerButton.setOnClickListener { requestNextAutomaticServer() }
        page.addView(mapControls, LinearLayout.LayoutParams(-1, dp(38)).apply {
            topMargin = dp(4)
            bottomMargin = dp(3)
        })

        val serverFill = Color.argb(
            205, Color.red(panelLightColor), Color.green(panelLightColor), Color.blue(panelLightColor)
        )
        val serverCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = NovaGlass.panel(this@MainActivity, palette, 18f, serverFill)
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            elevation = dp(2).toFloat()
        }
        serverCard.addView(
            NovaIconView(this, NovaIconKind.SERVERS, accentColor),
            LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(9) }
        )
        val serverInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        serverInfo.addView(label("ВЫБРАННЫЙ СЕРВЕР", 8.5f, mutedColor, true))
        serverText = label("Автоматический выбор", 13f, textColor, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        serverInfo.addView(serverText)
        serverMetaText = label("ОТКРОЙ СПИСОК СЕРВЕРОВ", 8.5f, accentColor, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            letterSpacing = 0.01f
            setPadding(0, dp(3), 0, 0)
        }
        serverInfo.addView(serverMetaText)
        serverCard.addView(serverInfo, LinearLayout.LayoutParams(0, -2, 1f))
        serverCard.setOnClickListener { openServers() }
        NovaAnimations.attachPress(serverCard)
        page.addView(serverCard, marginParams(bottom = 7))

        connectButton = createConnectControl()
        page.addView(connectButton, LinearLayout.LayoutParams(dp(102), dp(102)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(7)
        })
        connectButton.setOnClickListener {
            animateConnectTap()
            handleConnectionButtonClick()
        }

        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        nodesText = label("Серверов: 0", 11.5f, textColor, true)
        infoRow.addView(nodesText)
        sourceSummaryText = label(sourceSummary(SubscriptionManager.loadMode(this)), 8f, mutedColor).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        infoRow.addView(sourceSummaryText, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(7)
        })
        page.addView(infoRow, marginParams(bottom = 2))

        refreshButton = button("ОБНОВИТЬ ПОДПИСКИ").apply {
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(8), 0, dp(8), 0)
            textSize = 10.5f
        }
        page.addView(refreshButton, LinearLayout.LayoutParams(-1, dp(36)).apply {
            leftMargin = dp(4)
            rightMargin = dp(4)
            bottomMargin = dp(2)
        })
        refreshButton.setOnClickListener { refreshSubscriptions(showToast = true) }

        shell.addView(
            NovaBottomNavigation.create(this, NovaTab.HOME),
            LinearLayout.LayoutParams(-1, dp(68))
        )
        if (firstRunBootstrapRequired) {
            startupOverlay = createStartupOverlay()
            screen.addView(startupOverlay, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(screen)
        NovaAnimations.attachPress(refreshButton)
    }

    private fun createStartupOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(246, 2, 3, 8))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(25), dp(25), dp(25), dp(25))
            background = NovaGlass.panel(this@MainActivity, palette, 25f, panelColor)
        }
        card.addView(
            NovaLaunchMarkView(this, accentColor),
            LinearLayout.LayoutParams(dp(76), dp(76)).apply { gravity = Gravity.CENTER }
        )
        card.addView(label("NOVA VPN", 22f, textColor, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(3))
        })
        card.addView(label("ПЕРВЫЙ ЗАПУСК", 9f, accentColor, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.13f
        })
        startupOverlayDetail = label(
            "Загружаем серверные конфигурации и подготавливаем офлайн-карту…",
            11f, mutedColor
        ).apply {
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(0, dp(16), 0, dp(14))
        }
        card.addView(startupOverlayDetail)
        card.addView(ProgressBar(this).apply { isIndeterminate = true },
            LinearLayout.LayoutParams(dp(42), dp(42)).apply { gravity = Gravity.CENTER })
        overlay.addView(
            card,
            FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
                leftMargin = dp(28)
                rightMargin = dp(28)
            }
        )
        return overlay
    }

    private fun beginFirstRunBootstrap() {
        routeMapView.setOnMapReadyListener { loaded ->
            bootstrapMapReady = true
            bootstrapMapLoaded = loaded
            updateFirstRunBootstrapUi()
        }
        refreshingSubscriptions = true
        refreshButton.isEnabled = false
        refreshButton.alpha = 0.55f
        subscriptionExecutor.execute {
            val result = runCatching {
                SubscriptionManager.refresh(applicationContext, SubscriptionManager.loadMode(applicationContext))
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                refreshingSubscriptions = false
                bootstrapConfigReady = true
                updateNodeCount(force = true)
                result.onSuccess {
                    bootstrapConfigsLoaded = it.checkedSources > 0
                    startupOverlayDetail?.text =
                        if (bootstrapConfigsLoaded) "Серверные конфигурации загружены. Жду готовность карты…"
                        else "Источники пока недоступны. Подготавливаю карту; обновить подписки можно позже."
                }.onFailure {
                    bootstrapConfigsLoaded = false
                    startupOverlayDetail?.text = "Не удалось загрузить конфигурации. Подготавливаю карту; обновить подписки можно позже."
                }
                updateFirstRunBootstrapUi()
            }
        }
    }

    private fun updateFirstRunBootstrapUi() {
        if (!firstRunBootstrapRequired || !bootstrapConfigReady || !bootstrapMapReady) return
        val message = when {
            bootstrapConfigsLoaded && bootstrapMapLoaded ->
                "Готово. Серверные конфигурации и офлайн-карта подготовлены."
            !bootstrapConfigsLoaded && bootstrapMapLoaded ->
                "Офлайн-карта готова, но конфигурации загрузить не удалось. Проверь интернет и обнови подписки."
            bootstrapConfigsLoaded ->
                "Конфигурации загружены, но карта недоступна на этом устройстве."
            else ->
                "Первичная загрузка не завершилась. Можно повторить её кнопкой обновления подписок."
        }
        startupOverlayDetail?.text = message
        if (bootstrapConfigsLoaded) {
            getSharedPreferences("nova_first_launch", MODE_PRIVATE)
                .edit().putBoolean("bootstrap_complete", true).apply()
        }
        startupOverlay?.animate()?.alpha(0f)?.setDuration(240L)?.withEndAction {
            val overlay = startupOverlay
            (overlay?.parent as? android.view.ViewGroup)?.removeView(overlay)
            startupOverlay = null
            refreshButton.isEnabled = !refreshingSubscriptions
            refreshButton.alpha = if (refreshingSubscriptions) 0.55f else 1f
            firstRunBootstrapRequired = false
        }?.start()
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
            startActivity(Intent(this, ServersActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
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
        val selectedId = ConnectionStore.selectedId(this)
        if (selectedId.isNullOrBlank() && !ConnectionStore.autoSelectionEnabled(this)) {
            setState("Сервер не выбран")
            setDetails("Автовыбор выключен. Выбери конкретный сервер или включи АВТО в разделе серверов.")
            return
        }
        val intent = VpnService.prepare(this)
        if (intent != null) {
            startActivityForResult(intent, VPN_PERMISSION_REQUEST)
        } else {
            connectAutomatically(ConnectionStore.selectedId(this))
        }
    }

    @Deprecated("Legacy VPN permission callback retained for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_PERMISSION_REQUEST) {
            if (resultCode == RESULT_OK) connectAutomatically(ConnectionStore.selectedId(this))
            else setDetails("Разрешение Android на VPN не получено.")
        }
    }

    private fun connectAutomatically(manualConnectionId: String? = null) {
        if (busy) return
        val selectedMode = SubscriptionManager.loadMode(this)
        val manual = !manualConnectionId.isNullOrBlank()
        busy = true
        selectingAutomatically = !manual
        cancelRequested = false
        skipCurrentCandidateRequested = false
        setButtonsEnabled(false)
        setState(if (manual) "Подключаю выбранный сервер…" else "Подбираю сервер…")
        setDetails(
            if (manual) "Проверяю только выбранный сервер. Автопереключения не будет."
            else "Проверяю доступность серверов для автоматического выбора."
        )
        updateStatus()

        executor.execute {
            try {
                var candidates = ConnectionStore.loadSubscriptionCandidates(applicationContext, selectedMode)
                if (candidates.isEmpty()) {
                    val waitedForRefresh = refreshingSubscriptions
                    if (waitedForRefresh) {
                        val deadline = System.currentTimeMillis() + 20_000L
                        while (refreshingSubscriptions && !cancelRequested &&
                            System.currentTimeMillis() < deadline
                        ) Thread.sleep(200L)
                        candidates = ConnectionStore.loadSubscriptionCandidates(applicationContext, selectedMode)
                    } else {
                        val refresh = SubscriptionManager.refresh(applicationContext, selectedMode)
                        candidates = ConnectionStore.loadSubscriptionCandidates(applicationContext, selectedMode)
                        publish("Добавлено серверов: ${refresh.added}.")
                    }
                }
                if (cancelRequested) return@execute

                val selected = if (manual) candidates.firstOrNull { it.id == manualConnectionId } else null
                if (manual && selected == null) {
                    publish("Выбранный сервер не найден в режиме ${selectedMode.shortTitle}. Выбери другой или нажми «Автовыбор».")
                    return@execute
                }

                // Country selection checks the complete pool and validates the real VPN exit after HTTP GET.
                val requestedCountryCode = if (manual) null else ServerCountryRoutingStore.load(applicationContext)
                val candidatePool = if (manual) {
                    listOf(selected!!)
                } else if (requestedCountryCode != null) {
                    spreadCandidates(candidates)
                } else {
                    spreadCandidates(candidates).take(MAX_AUTO_CANDIDATES)
                }
                val rememberedId = ConnectionStore.lastSuccessfulId(this)
                val remembered = candidatePool.firstOrNull { it.id == rememberedId }
                val ordered: List<SavedConnection> = if (manual) {
                    val parsed = runCatching { ConnectionProfileParser.parse(selected!!.link) }.getOrElse {
                        publish("Ссылка выбранного сервера повреждена. Автоподбор не запускаю.")
                        return@execute
                    }
                    if (parsed is VlessProfile && parsed.network?.equals("xhttp", ignoreCase = true) == true) {
                        ServerHealthStore.save(
                            applicationContext, selected!!.id, ServerHealthState.UNSUPPORTED,
                            "VLESS XHTTP не поддерживается текущей версией ядра."
                        )
                        publish("Этот сервер использует XHTTP, который текущее ядро NOVA не поддерживает. Автопереключения не будет.")
                        return@execute
                    }
                    listOf(selected!!)
                } else {
                    listOfNotNull(remembered) + candidatePool.filterNot { it.id == remembered?.id }
                }

                if (ordered.isEmpty()) {
                    val requestedCountry = requestedCountryCode?.let { code ->
                        ServerCountryCatalog.countries.firstOrNull { it.code == code }
                    }
                    publish(
                        if (requestedCountry != null) "В списке нет серверов для страны ${requestedCountry.title}. Обнови подписки или выбери другую страну."
                        else "Нет доступных серверов"
                    )
                    return@execute
                }
                var connected = false
                for ((index, candidate) in ordered.withIndex()) {
                    if (cancelRequested) break
                    if (skipCurrentCandidateRequested && !manual) {
                        skipCurrentCandidateRequested = false
                        publish("Сервер пропущен пользователем. Перехожу к следующему…")
                        continue
                    }
                    runOnUiThread {
                        if (::nextServerButton.isInitialized && nextServerButtonVisible && busy) {
                            nextServerButton.isEnabled = true
                        }
                    }
                    publish(
                        if (manual) "Подключаю выбранный сервер…"
                        else "Автопроверка узла ${index + 1}/${ordered.size}…"
                    )
                    val config = try {
                        val parsed = ConnectionProfileParser.parse(candidate.link)
                        if (parsed is VlessProfile && parsed.network?.equals("xhttp", ignoreCase = true) == true) {
                            ServerHealthStore.save(
                                applicationContext, candidate.id, ServerHealthState.UNSUPPORTED,
                                "VLESS XHTTP не поддерживается текущей версией ядра."
                            )
                            continue
                        }
                        val rawConfig = ConnectionConfigBuilder.build(
                            parsed,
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
                    } catch (error: Exception) {
                        ServerHealthStore.save(
                            applicationContext, candidate.id, ServerHealthState.CONFIG_INVALID,
                            error.message ?: "Не удалось собрать конфигурацию."
                        )
                        if (manual) {
                            publish("Выбранный сервер не поддерживается: ${error.message ?: "ошибка конфигурации"}. Авто не запускаю.")
                            return@execute
                        }
                        continue
                    }
                    if (LibboxValidator.validate(config).isFailure) {
                        ServerHealthStore.save(
                            applicationContext, candidate.id, ServerHealthState.CONFIG_INVALID,
                            "Ядро sing-box отклонило конфигурацию узла."
                        )
                        if (manual) {
                            publish("Конфигурация выбранного сервера не прошла проверку. Другой сервер не включаю.")
                            return@execute
                        }
                        continue
                    }
                    if (cancelRequested) break
                    if (skipCurrentCandidateRequested && !manual) {
                        skipCurrentCandidateRequested = false
                        publish("Сервер пропущен пользователем. Перехожу к следующему…")
                        continue
                    }

                    val alreadyBlocking = KillSwitchManager.isBlocking(this) &&
                        VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
                    if (!alreadyBlocking && (
                        VpnStatus.state.value != VpnConnectionState.DISCONNECTED ||
                            VpnStatus.activeConnectionId.value != null
                    )) {
                        AutoVlessVpnService.stop(this)
                        if (!waitForVpnStopped(12_000L)) {
                            publish("Ожидаю остановки предыдущего подключения…")
                            if (manual) return@execute
                            continue
                        }
                    }

                    ServerHealthStore.save(
                        applicationContext, candidate.id, ServerHealthState.CHECKING,
                        "Запускаю VPN-туннель и проверяю интернет и Telegram."
                    )
                    AutoVlessVpnService.start(
                        this,
                        config,
                        candidate.id,
                        allowAutomaticFailover = !manual
                    )
                    if (!waitForVpnState(VPN_START_TIMEOUT_MS)) {
                        if (cancelRequested) {
                            AutoVlessVpnService.stop(this)
                            publish("Подключение остановлено. Выбери другой сервер.")
                            break
                        }
                        if (skipCurrentCandidateRequested && !manual) {
                            AutoVlessVpnService.stop(this)
                            waitForVpnStopped(12_000L)
                            skipCurrentCandidateRequested = false
                            publish("Сервер пропущен пользователем. Проверяю следующий…")
                            continue
                        }
                        ServerHealthStore.save(
                            applicationContext, candidate.id, ServerHealthState.VPN_START_FAILED,
                            "VPN-туннель не перешёл в рабочее состояние за отведённое время."
                        )
                        AutoVlessVpnService.stop(this)
                        if (!cancelRequested) waitForVpnStopped(12_000L)
                        if (manual) {
                            publish("Выбранный сервер не запустил VPN-туннель. Авто не запускаю.")
                            return@execute
                        }
                        continue
                    }
                    if (cancelRequested) {
                        AutoVlessVpnService.stop(this)
                        break
                    }

                    val probe = TunnelConnectivityChecker.check(
                        isCancelled = { cancelRequested || skipCurrentCandidateRequested },
                        throughProxy = true,
                        timeoutMs = 7_000L
                    )
                    if (cancelRequested) {
                        AutoVlessVpnService.stop(this)
                        publish("Подключение остановлено. Выбери другой сервер.")
                        break
                    }
                    if (skipCurrentCandidateRequested && !manual) {
                        AutoVlessVpnService.stop(this)
                        waitForVpnStopped(12_000L)
                        skipCurrentCandidateRequested = false
                        publish("Сервер пропущен пользователем. Проверяю следующий…")
                        continue
                    }
                    if (probe.ready) {
                        if (cancelRequested) {
                            AutoVlessVpnService.stop(this)
                            break
                        }
                        if (skipCurrentCandidateRequested && !manual) {
                            AutoVlessVpnService.stop(this)
                            waitForVpnStopped(12_000L)
                            skipCurrentCandidateRequested = false
                            publish("Сервер пропущен пользователем. Проверяю следующий…")
                            continue
                        }

                        var verifiedExit: ServerGeoLocation? = null
                        if (requestedCountryCode != null) {
                            val requestedCountry = ServerCountryCatalog.countries.firstOrNull { it.code == requestedCountryCode }
                            publish("Проверяю реальный VPN-выход: ${requestedCountry?.title ?: requestedCountryCode}…")
                            val exitGeo = ServerLocationLookup.lookupVpnExit(applicationContext, forceRefresh = true)
                            if (skipCurrentCandidateRequested && !manual) {
                                AutoVlessVpnService.stop(this)
                                waitForVpnStopped(12_000L)
                                skipCurrentCandidateRequested = false
                                publish("Сервер пропущен пользователем. Проверяю следующий…")
                                continue
                            }
                            if (exitGeo == null || exitGeo.countryCode.isBlank()) {
                                ServerHealthStore.save(
                                    applicationContext, candidate.id, ServerHealthState.COUNTRY_UNVERIFIED,
                                    "HTTP GET прошёл, но страну фактического VPN-выхода подтвердить не удалось."
                                )
                                AutoVlessVpnService.stop(this)
                                waitForVpnStopped(12_000L)
                                publish("Не удалось подтвердить страну VPN-выхода. Проверяю следующий сервер…")
                                continue
                            }
                            val actualCode = exitGeo.countryCode.uppercase(Locale.ROOT)
                            if (actualCode != requestedCountryCode) {
                                val actualName = ServerCountryCatalog.countries.firstOrNull { it.code == actualCode }?.title ?: exitGeo.country
                                ServerHealthStore.save(
                                    applicationContext, candidate.id, ServerHealthState.COUNTRY_MISMATCH,
                                    "Фактический выход: $actualName ($actualCode), выбрана другая страна."
                                )
                                AutoVlessVpnService.stop(this)
                                waitForVpnStopped(12_000L)
                                publish("Этот узел выходит через $actualName, а выбрана ${requestedCountry?.title ?: requestedCountryCode}. Ищу следующий…")
                                continue
                            }
                            verifiedExit = exitGeo
                        }
                        if (skipCurrentCandidateRequested && !manual) {
                            AutoVlessVpnService.stop(this)
                            waitForVpnStopped(12_000L)
                            skipCurrentCandidateRequested = false
                            publish("Сервер пропущен пользователем. Проверяю следующий…")
                            continue
                        }
                        ServerHealthStore.save(
                            applicationContext, candidate.id, ServerHealthState.VPN_READY,
                            if (verifiedExit != null) {
                                "VPN работает. Фактический выход: ${verifiedExit.country} (${verifiedExit.countryCode}). Интернет и Telegram доступны."
                            } else {
                                "VPN-туннель запущен; интернет и HTTPS-домены Telegram доступны."
                            }
                        )
                        verifiedExit?.let { exitGeo ->
                            geoLookupConnectionId = candidate.id
                            geoLookupRetryAfterMs = Long.MAX_VALUE
                            routeMapView.setDestination(exitGeo)
                            updateLocationHint("VPN-ВЫХОД · ${exitGeo.country} (${exitGeo.countryCode})")
                        }
                        AutoVlessVpnService.confirmConnected(this)
                        ConnectionStore.rememberSuccessful(this, candidate.id)
                        connected = true
                        publish("Подключено · HTTP GET через VPN прошёл (${probe.elapsedMs} мс); Telegram: ${if (probe.telegramAvailable) "доступен" else "не проверен/недоступен"}")
                        break
                    }

                    val failedService = when {
                        !probe.internetAvailable && !probe.telegramAvailable -> "интернет и Telegram"
                        !probe.internetAvailable -> "интернет"
                        else -> "Telegram"
                    }
                    val healthState = when {
                        !probe.internetAvailable && !probe.telegramAvailable ->
                            ServerHealthState.INTERNET_AND_TELEGRAM_FAILED
                        !probe.internetAvailable -> ServerHealthState.INTERNET_FAILED
                        else -> ServerHealthState.TELEGRAM_FAILED
                    }
                    ServerHealthStore.save(
                        applicationContext, candidate.id, healthState,
                        "Туннель поднялся, но проверка не прошла: $failedService."
                    )
                    publish(
                        if (manual) {
                            "Выбранный сервер не прошёл проверку: $failedService. Авто не запускаю."
                        } else {
                            "Узел не прошёл проверку ($failedService), проверяю следующий…"
                        }
                    )
                    AutoVlessVpnService.stop(this)
                    if (!cancelRequested) waitForVpnStopped(12_000L)
                    if (manual) return@execute
                }

                if (cancelRequested) {
                    AutoVlessVpnService.stop(this)
                    publish("Подключение остановлено")
                } else if (!connected && !manual) {
                    val requestedCountry = requestedCountryCode?.let { code -> ServerCountryCatalog.countries.firstOrNull { it.code == code } }
                    if (requestedCountry != null) {
                        publish("Не найдено рабочих серверов в ${requestedCountry.title}. Проверено узлов: ${ordered.size}. Выбери другую страну или обнови подписки.")
                    } else {
                        publish("Подключение не удалось. Обнови подписки и попробуй снова.")
                    }
                    AutoVlessVpnService.stop(this)
                }
            } catch (error: Exception) {
                publish("Ошибка: ${error.message ?: error.javaClass.simpleName}")
            } finally {
                finishBusy()
            }
        }
    }

    private fun handleAutoCheckIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RUN_SELECTED_CHECK, false) != true) return
        intent.removeExtra(EXTRA_RUN_SELECTED_CHECK)
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            if (ConnectionStore.selectedId(this).isNullOrBlank()) {
                setDetails("Проверка отменена: сначала выбери конкретный сервер. Автовыбор не включён.")
                return@post
            }
            if (busy) setDetails("Проверка уже выполняется.")
            else requestVpnPermission()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            handleAutoCheckIntent(intent)
        }
    }

    private fun spreadCandidates(candidates: List<SavedConnection>): List<SavedConnection> {
        if (candidates.size < 2) return candidates
        val groups = candidates.groupBy { it.source }.values.map { it.iterator() }
        val mixed = ArrayList<SavedConnection>(candidates.size)
        var remaining = true
        while (remaining) {
            remaining = false
            groups.forEach { iterator ->
                if (iterator.hasNext()) {
                    mixed += iterator.next()
                    remaining = true
                }
            }
        }
        return mixed
    }

    private fun waitForVpnState(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (cancelRequested || skipCurrentCandidateRequested) return false
            when (VpnStatus.state.value) {
                VpnConnectionState.VERIFYING,
                VpnConnectionState.CONNECTED -> return true
                VpnConnectionState.ERROR,
                VpnConnectionState.KILL_SWITCH_ACTIVE -> return false
                else -> Thread.sleep(150L)
            }
        }
        return VpnStatus.state.value == VpnConnectionState.CONNECTED &&
            !cancelRequested && !skipCurrentCandidateRequested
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
            }
            return
        }

        refreshingSubscriptions = true
        runOnUiThread {
            refreshButton.isEnabled = false
            refreshButton.alpha = 0.55f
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
        skipCurrentCandidateRequested = false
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
                ObjectAnimator.ofFloat(connectButton, View.ALPHA, 1f, 0.86f, 1f),
                ObjectAnimator.ofFloat(connectButton, View.TRANSLATION_Y, 0f, dp(2).toFloat(), 0f)
            )
            duration = 180L
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun updateConnectionAnimation() {
        if (!::connectButton.isInitialized || !::connectButtonLabel.isInitialized) return
        connectButton.animate().cancel()
        connectButton.alpha = 1f
        connectButton.translationY = 0f
        connectButton.scaleX = 1f
        connectButton.scaleY = 1f
        connectButtonLabel.alpha = 1f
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
        connectButton.isEnabled = true
        connectButton.isClickable = true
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

    @Deprecated("Legacy Android permission callback")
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
            }
            VpnConnectionState.CONNECTING -> {
                animateText(stateText, "Подключаюсь…")
                val chosen = ConnectionStore.selectedId(this)?.let { connectionSnapshotById[it] }
                animateText(
                    serverText,
                    chosen?.name ?: if (ConnectionStore.autoSelectionEnabled(this)) "Автоматический выбор" else "Сервер не выбран"
                )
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
                animateText(
                    serverText,
                    chosen?.name ?: if (ConnectionStore.autoSelectionEnabled(this)) "Автоматический выбор" else "Сервер не выбран"
                )
            }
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
        updateServerMeta()
        updateConnectionAnimation()
        updateHomeInteractionControls()
        updateRouteMap()
    }

    private fun updateMainModeButtons() {
        if (!::blacklistModeButton.isInitialized || !::whitelistModeButton.isInitialized) return
        val inBlacklist = SubscriptionManager.loadMode(this) == SubscriptionMode.BLACKLIST
        blacklistModeButton.text = if (inBlacklist) "✓ ЧС · ЧЁРНЫЙ СПИСОК" else "ЧС · ЧЁРНЫЙ СПИСОК"
        whitelistModeButton.text = if (!inBlacklist) "✓ БС · БЕЛЫЙ СПИСОК" else "БС · БЕЛЫЙ СПИСОК"
        blacklistModeButton.alpha = if (inBlacklist) 1f else 0.68f
        whitelistModeButton.alpha = if (inBlacklist) 0.68f else 1f
    }

    private fun selectMainSubscriptionMode(mode: SubscriptionMode) {
        if (SubscriptionManager.loadMode(this) == mode) return
        SubscriptionManager.saveMode(this, mode)
        ConnectionStore.select(this, null)
        ConnectionStore.setAutoSelectionEnabled(this, true)
        updateMainModeButtons()
        updateNodeCount(force = true)
        setDetails("Переключён режим ${mode.shortTitle}. Обновляю список серверов…")
        refreshSubscriptions(showToast = false, mode = mode)
    }

    private fun animateModeControls(visible: Boolean) {
        if (!::modeControlsRow.isInitialized) return
        val row = modeControlsRow
        if (modeControlsTargetVisible == visible &&
            ((visible && row.visibility == View.VISIBLE && row.height >= dp(39)) ||
                (!visible && row.visibility == View.GONE))
        ) return
        modeControlsTargetVisible = visible
        modeControlsAnimator?.cancel()
        val fullHeight = dp(43)
        if (visible) {
            row.visibility = View.VISIBLE
            val lp = row.layoutParams
            lp.height = 0
            row.layoutParams = lp
            row.alpha = 0f
            row.translationY = -dp(5).toFloat()
        }
        val from = if (visible) 0 else row.height.coerceAtLeast(dp(39))
        val to = if (visible) fullHeight else 0
        modeControlsAnimator = ValueAnimator.ofInt(from, to).apply {
            duration = 220L
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { animator ->
                val animatedHeight = animator.animatedValue as Int
                row.layoutParams = row.layoutParams.apply { height = animatedHeight }
                val fraction = (animatedHeight.toFloat() / fullHeight).coerceIn(0f, 1f)
                row.alpha = fraction
                row.translationY = if (visible) -dp(5) * (1f - fraction) else -dp(4) * fraction
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (modeControlsTargetVisible != visible) return
                    val lp = row.layoutParams
                    lp.height = fullHeight
                    row.layoutParams = lp
                    row.alpha = 1f
                    row.translationY = 0f
                    if (!visible) row.visibility = View.GONE
                }
            })
            start()
        }
    }

    private fun animateNextServerButton(visible: Boolean) {
        if (!::nextServerButton.isInitialized || nextServerButtonVisible == visible) return
        nextServerButtonVisible = visible
        nextServerButton.animate().cancel()
        if (visible) {
            nextServerButton.visibility = View.VISIBLE
            nextServerButton.isEnabled = true
            nextServerButton.alpha = 0f
            nextServerButton.translationY = dp(5).toFloat()
            nextServerButton.animate().alpha(1f).translationY(0f)
                .setDuration(180L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        } else {
            nextServerButton.isEnabled = false
            nextServerButton.animate().alpha(0f).translationY(dp(4).toFloat())
                .setDuration(150L)
                .withEndAction {
                    if (!nextServerButtonVisible) nextServerButton.visibility = View.GONE
                    nextServerButton.alpha = 0f
                    nextServerButton.translationY = 0f
                }
                .start()
        }
    }

    private fun updateHomeInteractionControls() {
        val connected = VpnStatus.state.value == VpnConnectionState.CONNECTED
        if (::modeControlsRow.isInitialized) {
            updateMainModeButtons()
            animateModeControls(!connected)
        }
        val state = VpnStatus.state.value
        val showNext = busy && !cancelRequested && (
            selectingAutomatically ||
                state == VpnConnectionState.CONNECTING ||
                state == VpnConnectionState.VERIFYING
            )
        animateNextServerButton(showNext)
    }

    private fun requestNextAutomaticServer() {
        if (!busy || cancelRequested) return
        nextServerButton.isEnabled = false
        if (selectingAutomatically) {
            skipCurrentCandidateRequested = true
            setDetails("Пропускаю текущий узел и проверяю следующий…")
            AutoVlessVpnService.stop(this)
        } else {
            cancelRequested = true
            setDetails("Останавливаю текущий сервер. Выбери другой в списке…")
            AutoVlessVpnService.stop(this)
            openServers()
        }
        updateHomeInteractionControls()
    }

    private fun updateServerMeta() {
        if (!::serverMetaText.isInitialized) return
        val state = VpnStatus.state.value
        val activeId = VpnStatus.activeConnectionId.value
        val selectedId = ConnectionStore.selectedId(this)
        val id = if (state == VpnConnectionState.CONNECTED) activeId ?: selectedId else selectedId
        val node = id?.let { connectionSnapshotById[it] }
        serverMetaText.text = when (state) {
            VpnConnectionState.CONNECTED -> connectionDescription(node)
            VpnConnectionState.CONNECTING, VpnConnectionState.VERIFYING -> "ПРОВЕРКА VPN-ТУННЕЛЯ…"
            VpnConnectionState.KILL_SWITCH_ACTIVE -> "ЗАЩИТНЫЙ ТУННЕЛЬ БЛОКИРУЕТ ТРАФИК"
            else -> if (node == null) {
                if (ConnectionStore.autoSelectionEnabled(this)) "АВТОВЫБОР ВКЛЮЧЁН" else "РУЧНОЙ РЕЖИМ · ВЫБЕРИ УЗЕЛ"
            } else "НАЖМИ, ЧТОБЫ ИЗМЕНИТЬ"
        }
    }

    private fun connectionDescription(node: SavedConnection?): String {
        if (node == null) return "АКТИВНЫЙ СЕРВЕР · ТИП НЕ ОПРЕДЕЛЁН"
        val profile = runCatching { ConnectionProfileParser.parse(node.link) }.getOrNull()
            ?: return "ТИП ПРОФИЛЯ НЕ ОПРЕДЕЛЁН"
        val parts = when (profile) {
            is VlessProfile -> listOf(
                profile.protocol.displayName,
                (profile.network ?: "tcp").uppercase(Locale.ROOT),
                profile.security?.takeIf { it.isNotBlank() && !it.equals("none", true) }?.uppercase(Locale.ROOT)
            )
            is VmessProfile -> listOf(
                profile.protocol.displayName,
                (profile.network ?: "tcp").uppercase(Locale.ROOT),
                profile.tls?.takeIf { it.isNotBlank() && !it.equals("none", true) }?.uppercase(Locale.ROOT)
            )
            is TrojanProfile -> listOf(
                profile.protocol.displayName,
                (profile.network ?: "tcp").uppercase(Locale.ROOT),
                (profile.security ?: "tls").uppercase(Locale.ROOT)
            )
            is Hysteria2Profile -> listOf(profile.protocol.displayName, "UDP / QUIC")
            is TuicProfile -> listOf(profile.protocol.displayName, "UDP / QUIC")
            is ShadowsocksProfile -> listOf(profile.protocol.displayName, profile.method.uppercase(Locale.ROOT))
        }
        return parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun updateRouteMap() {
        if (!::routeMapView.isInitialized) return
        val state = VpnStatus.state.value
        val connected = state == VpnConnectionState.CONNECTED
        val connecting = selectingAutomatically ||
            state == VpnConnectionState.CONNECTING ||
            state == VpnConnectionState.VERIFYING

        routeMapView.setConnectionState(connected, connecting)
        if (::encryptionView.isInitialized) {
            encryptionView.setConnectionState(connected, connecting)
        }
        routeMapView.setUserLocation(userLocationGeo)

        val id = if (connected) {
            VpnStatus.activeConnectionId.value ?: ConnectionStore.selectedId(this)
        } else {
            ConnectionStore.selectedId(this)
        }
        if (id.isNullOrBlank()) {
            geoLookupConnectionId = null
            geoLookupInProgressId = null
            geoLookupRetryAfterMs = 0L
            routeMapView.setDestination(null)
            return
        }

        val now = System.currentTimeMillis()
        if (geoLookupInProgressId == id) return
        if (geoLookupConnectionId == id && now < geoLookupRetryAfterMs) return

        val saved = connectionSnapshotById[id]
        if (saved == null) {
            routeMapView.setDestinationPending()
            return
        }

        geoLookupInProgressId = id
        routeMapView.setDestinationPending()
        geoExecutor.execute {
            val profile = runCatching { ConnectionProfileParser.parse(saved.link) }.getOrNull()
            val resolved = ServerLocationLookup.knownFromLabel(saved.name)
                ?: profile?.let { ServerLocationLookup.lookup(applicationContext, it.host) }

            runOnUiThread {
                if (geoLookupInProgressId == id) geoLookupInProgressId = null
                if (isFinishing || isDestroyed ||
                    (VpnStatus.activeConnectionId.value != id && ConnectionStore.selectedId(this) != id) ||
                    !::routeMapView.isInitialized
                ) return@runOnUiThread

                if (resolved != null) {
                    geoLookupConnectionId = id
                    geoLookupRetryAfterMs = Long.MAX_VALUE
                } else {
                    geoLookupConnectionId = id
                    geoLookupRetryAfterMs = System.currentTimeMillis() + 45_000L
                }
                routeMapView.setDestination(resolved)
                if (resolved == null) {
                    updateLocationHint("НЕ УДАЛОСЬ ОПРЕДЕЛИТЬ СТРАНУ СЕРВЕРА · ПОВТОРЮ ПОЗЖЕ")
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

    private fun requestUserLocationGeo(force: Boolean) {
        if (userGeoLookupInFlight || isFinishing || isDestroyed) return

        val cached = ServerLocationLookup.cachedUserLocation(applicationContext)
        if (cached != null && userLocationGeo == null) {
            userLocationGeo = cached
            if (::routeMapView.isInitialized) {
                routeMapView.setUserLocation(cached)
                updateRouteMap()
            }
            updateLocationHint("ПРИБЛИЗИТЕЛЬНЫЙ РЕГИОН ДО VPN · ${cached.country}")
        }

        if (!force && cached != null) return
        if (!force && System.currentTimeMillis() - lastUserGeoLookupMs < 60_000L) return

        val vpnActive = VpnStatus.state.value == VpnConnectionState.CONNECTED ||
            VpnStatus.state.value == VpnConnectionState.CONNECTING ||
            VpnStatus.state.value == VpnConnectionState.VERIFYING
        if (vpnActive) {
            updateLocationHint(
                if (cached != null) "ПОКАЗЫВАЮ СОХРАНЁННЫЙ РЕГИОН ДО VPN · ОБНОВИ ПОСЛЕ ОТКЛЮЧЕНИЯ"
                else "IP-ЛОКАЦИЯ ПОКАЖЕТ VPN-СЕРВЕР · ОТКЛЮЧИ VPN ДЛЯ ОПРЕДЕЛЕНИЯ РЕГИОНА"
            )
            return
        }

        userGeoLookupInFlight = true
        lastUserGeoLookupMs = System.currentTimeMillis()
        updateLocationHint("ОПРЕДЕЛЯЮ ПРИМЕРНЫЙ РЕГИОН ПО IP…")
        geoExecutor.execute {
            val result = ServerLocationLookup.lookupUser(applicationContext, forceRefresh = true)
            runOnUiThread {
                userGeoLookupInFlight = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result != null) {
                    userLocationGeo = result
                    if (::routeMapView.isInitialized) {
                        routeMapView.setUserLocation(result)
                        updateRouteMap()
                    }
                    updateLocationHint("ПРИМЕРНОЕ МЕСТО ПО IP · ${result.country} · ОБНОВИТЬ")
                } else {
                    updateLocationHint("НЕ УДАЛОСЬ ОПРЕДЕЛИТЬ РЕГИОН ПО IP · ПОВТОРИТЬ")
                }
            }
        }
    }

    private fun updateLocationHint(message: String) {
        if (::locationHintText.isInitialized) locationHintText.text = message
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
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = true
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
        val circle = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.accent, palette.cardMiddle, palette.cardEnd)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), 0x99FFFFFF.toInt())
        }
        val mask = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            elevation = dp(7).toFloat()
            background = circle
            foreground = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(palette.ripple), null, mask
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(4))
        }
        val powerRing = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x553B3158)
                setStroke(dp(1), 0xCCFFFFFF.toInt())
            }
        }
        powerRing.addView(
            NovaIconView(this, NovaIconKind.POWER, Color.WHITE),
            FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
        )
        content.addView(powerRing, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            bottomMargin = dp(4)
        })
        connectButtonLabel = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 9f
            letterSpacing = 0.01f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD), Typeface.BOLD)
        }
        content.addView(connectButtonLabel)
        outer.addView(content, FrameLayout.LayoutParams(-1, -1))
        NovaAnimations.attachPress(outer)
        return outer
    }

    private fun button(text: String) =
        Button(this).apply {
            this.text = text
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.015f
            setTextColor(palette.text)
            backgroundTintList = null
            backgroundTintMode = null
            background = NovaGlass.button(this@MainActivity, palette, 15f)
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            stateListAnimator = null
            foreground = NovaGlass.rippleMask(this@MainActivity, palette, 15f)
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
        NovaSystemUi.apply(this)
    }

    override fun onResume() {
        super.onResume()
        NovaSystemUi.apply(this)
        serverScreenOpening = false
        if (displayedTheme != null && displayedTheme != NovaAppearance.selected(this)) {
            displayedTheme = NovaAppearance.selected(this)
            recreate()
            return
        }
        updateStatus()
        updateNodeCount(force = connectionSnapshotMode == SubscriptionManager.loadMode(this))
        if (userLocationGeo == null) requestUserLocationGeo(force = false)
        startAmbientAnimations()
        if (::connectButton.isInitialized) updateConnectionAnimation()
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        stopAmbientAnimations()
        executor.shutdownNow()
        userGeoLookupInFlight = false
        geoExecutor.shutdownNow()
        connectionSnapshotRequestId++
        connectionSnapshotExecutor.shutdownNow()
        subscriptionExecutor.shutdownNow()
        super.onDestroy()
    }
}
