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
import android.widget.TextView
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
    private lateinit var locationHintText: TextView
    private lateinit var modeSwitch: NovaModeSwitchView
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

    companion object {
        const val EXTRA_RUN_AUTO_CHECK = "com.nova.vpn.extra.RUN_AUTO_CHECK"
        private const val VPN_PERMISSION_REQUEST = 701
        private const val MAX_RANK_CANDIDATES = 120
        private const val VPN_START_TIMEOUT_MS = 13_000L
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
        requestUserLocationGeo(force = false)
        handleAutoCheckIntent(intent)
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
        routeMapView = NovaRouteMapView(this).apply {
            alpha = 0.84f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        screen.addView(routeMapView, FrameLayout.LayoutParams(-1, -1))
        screen.addView(WinterSnowView(this), FrameLayout.LayoutParams(-1, -1))

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(7))
        }
        screen.addView(shell, FrameLayout.LayoutParams(-1, -1))

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        shell.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(1), dp(4), dp(6))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(
            NovaIconView(this, NovaIconKind.SNOW, accentColor),
            LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8) }
        )
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(label("NOVA VPN", 22f, textColor, true).apply {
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
            setPadding(dp(2), 0, 0, dp(4))
        })
        modeSwitch = NovaModeSwitchView(this, SubscriptionManager.loadMode(this)) { selected ->
            selectMode(selected)
        }
        page.addView(modeSwitch, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(8) })

        val statusCard = card(panelColor).apply { setPadding(dp(13), dp(9), dp(13), dp(9)) }
        statusCard.addView(label("СОСТОЯНИЕ VPN", 9f, mutedColor, true).apply { letterSpacing = 0.12f })
        stateText = label("Отключено", 18f, textColor, true).apply { setPadding(0, dp(5), 0, 0) }
        statusCard.addView(stateText)
        detailText = label("Защищённый канал готов к запуску.", 11f, mutedColor).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        statusCard.addView(detailText)
        page.addView(statusCard, marginParams(bottom = 7))

        locationHintText = label("ОПРЕДЕЛЯЮ ПРИБЛИЗИТЕЛЬНОЕ МЕСТО ПО IP…", 8f, accentColor, true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(4), dp(2), dp(4), dp(2))
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            setOnClickListener { requestUserLocationGeo(force = true) }
        }
        page.addView(locationHintText, LinearLayout.LayoutParams(-1, dp(23)).apply { bottomMargin = dp(4) })

        connectButton = createConnectControl()
        page.addView(connectButton, LinearLayout.LayoutParams(-1, dp(76)).apply {
            leftMargin = dp(7)
            rightMargin = dp(7)
            gravity = Gravity.CENTER
            bottomMargin = dp(8)
        })
        connectButton.setOnClickListener {
            animateConnectTap()
            handleConnectionButtonClick()
        }

        val serverCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = NovaGlass.panel(this@MainActivity, palette, 19f, palette.panelLight)
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, null)
            elevation = dp(2).toFloat()
        }
        serverCard.addView(
            NovaIconView(this, NovaIconKind.SERVERS, accentColor),
            LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) }
        )
        val serverInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        serverInfo.addView(label("ВЫБРАННЫЙ СЕРВЕР", 9f, mutedColor, true))
        serverText = label("Авто", 14f, textColor, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        serverInfo.addView(serverText)
        serverMetaText = label("НАЖМИ, ЧТОБЫ ИЗМЕНИТЬ", 9f, accentColor, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            letterSpacing = 0.015f
            setPadding(0, dp(4), 0, 0)
        }
        serverInfo.addView(serverMetaText)
        serverCard.addView(serverInfo, LinearLayout.LayoutParams(0, -2, 1f))
        serverCard.setOnClickListener { openServers() }
        NovaAnimations.attachPress(serverCard)
        page.addView(serverCard, marginParams(bottom = 7))

        val stats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBackground(panelColor, 17)
        }
        nodesText = label("Серверов: 0", 13f, textColor, true)
        stats.addView(nodesText)
        sourceSummaryText = label(sourceSummary(SubscriptionManager.loadMode(this)), 9f, mutedColor).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        stats.addView(sourceSummaryText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        page.addView(stats, marginParams(bottom = 6))

        refreshButton = button("ОБНОВИТЬ ПОДПИСКИ").apply {
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(8), 0, dp(8), 0)
        }
        page.addView(refreshButton, LinearLayout.LayoutParams(-1, dp(40)).apply {
            leftMargin = dp(4)
            rightMargin = dp(4)
            bottomMargin = dp(3)
        })
        refreshButton.setOnClickListener { refreshSubscriptions(showToast = true) }
        page.addView(label("NOVA VPN  ·  v" + BuildConfig.VERSION_NAME, 9f, mutedColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(2))
        })

        shell.addView(
            NovaBottomNavigation.create(this, NovaTab.HOME),
            LinearLayout.LayoutParams(-1, dp(68))
        )
        setContentView(screen)
        NovaAnimations.attachPress(refreshButton)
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

    private fun selectMode(mode: SubscriptionMode) {
        val previous = SubscriptionManager.loadMode(this)
        if (previous == mode) {
            modeSwitch.setSelectedMode(mode, animated = true)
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
        modeSwitch.setSelectedMode(mode, animated = true)
        geoLookupConnectionId = null
        geoLookupInProgressId = null
        geoLookupRetryAfterMs = 0L
        updateNodeCount(force = true)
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

                // Sample subscriptions round-robin: fewer sockets, source diversity preserved.
                val candidatePool = if (manual) listOf(selected!!) else {
                    spreadCandidates(candidates).take(MAX_RANK_CANDIDATES)
                }
                val probePool = candidatePool
                val probeTimeout = if (manual) 2_500L else {
                    (((probePool.size + 23) / 24).coerceAtLeast(1) * 1_250L + 1_000L)
                        .coerceAtMost(12_000L)
                }
                val probeReport = SubscriptionManager.probeCandidates(
                    probePool,
                    maxConcurrent = if (manual) 1 else 24,
                    timeoutMs = probeTimeout,
                    connectTimeoutMs = if (manual) 1_600 else 1_100
                )
                val probeById = probeReport.associateBy { it.connection.id }
                val pingResults = probeReport
                    .filter { it.status == CandidateProbeStatus.TCP_RESPONDED }
                    .mapNotNull { result ->
                        result.latencyMs?.let { CandidatePingResult(result.connection, it) }
                    }
                    .sortedBy { it.latencyMs }
                val latencyById = pingResults.associate { it.connection.id to it.latencyMs }

                val ordered: List<SavedConnection> = if (manual) {
                    val parsed = runCatching {
                        ConnectionProfileParser.parse(selected!!.link)
                    }.getOrElse {
                        publish("Ссылка выбранного сервера повреждена. Авто не запускаю.")
                        return@execute
                    }
                    if (parsed is VlessProfile && parsed.network?.equals("xhttp", ignoreCase = true) == true) {
                        publish("Этот узел использует XHTTP, который текущая версия ядра NOVA не поддерживает.")
                        return@execute
                    }
                    val isUdp = parsed.protocol == ConnectionProtocol.HYSTERIA2 ||
                        parsed.protocol == ConnectionProtocol.TUIC
                    if (!isUdp && probeById[selected!!.id]?.status == CandidateProbeStatus.TCP_NO_RESPONSE) {
                        publish("Короткая TCP-проверка не получила ответ. Проверяю полноценное VPN-подключение; другой сервер автоматически не включаю.")
                    }
                    listOf(selected!!)
                } else {
                    val ranked = pingResults.map { it.connection }
                    val rankedIds = ranked.mapTo(HashSet()) { it.id }
                    val rememberedId = ConnectionStore.lastSuccessfulId(this)
                    val remembered = candidatePool.firstOrNull { it.id == rememberedId }
                    val fallbackRank = probeById.mapValues { (_, result) ->
                        when (result.status) {
                            CandidateProbeStatus.UDP_UNVERIFIED -> 0
                            CandidateProbeStatus.NOT_CHECKED -> 1
                            CandidateProbeStatus.TCP_NO_RESPONSE -> 2
                            CandidateProbeStatus.INVALID_PROFILE -> 3
                            CandidateProbeStatus.TCP_RESPONDED -> -1
                        }
                    }
                    val fallback = candidatePool
                        .filterNot { it.id in rankedIds || it.id == remembered?.id }
                        .sortedBy { fallbackRank[it.id] ?: 1 }
                    ranked + listOfNotNull(remembered) + fallback
                }

                if (ordered.isEmpty()) {
                    publish("Нет доступных серверов")
                    return@execute
                }
                if (!manual) {
                    val noTcpReply = probeReport.count { it.status == CandidateProbeStatus.TCP_NO_RESPONSE }
                    val udpUnverified = probeReport.count { it.status == CandidateProbeStatus.UDP_UNVERIFIED }
                    val notChecked = probeReport.count { it.status == CandidateProbeStatus.NOT_CHECKED }
                    publish(
                        "Предварительный TCP-порт: открыт у ${pingResults.size} · без ответа: $noTcpReply · UDP: $udpUnverified · неизвестно: $notChecked. " +
                            "Это не подтверждает работу VPN; каждый кандидат дальше проверяется запуском туннеля, интернетом и Telegram."
                    )
                }

                var connected = false
                for ((index, candidate) in ordered.withIndex()) {
                    if (cancelRequested) break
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
                            RoutingSettingsStore.load(this).copy(
                                excludedCountries = ExcludedCountryRoutingStore.load(this)
                            )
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
                    AutoVlessVpnService.start(this, config, candidate.id)
                    if (!waitForVpnState(VPN_START_TIMEOUT_MS)) {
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
                        isCancelled = { cancelRequested },
                        throughProxy = true,
                        timeoutMs = 7_000L
                    )
                    if (probe.ready) {
                        ServerHealthStore.save(
                            applicationContext, candidate.id, ServerHealthState.VPN_READY,
                            "VPN-туннель запущен; интернет и HTTPS-домены Telegram доступны."
                        )
                        if (cancelRequested) {
                            AutoVlessVpnService.stop(this)
                            break
                        }
                        AutoVlessVpnService.confirmConnected(this)
                        ConnectionStore.rememberSuccessful(this, candidate.id)
                        connected = true
                        val pingLabel = when (probeById[candidate.id]?.status) {
                            CandidateProbeStatus.TCP_RESPONDED -> "TCP-пинг ${latencyById[candidate.id] ?: 0} мс"
                            CandidateProbeStatus.TCP_NO_RESPONSE -> "TCP-пинг: ответа нет"
                            CandidateProbeStatus.UDP_UNVERIFIED -> "UDP / QUIC · TCP-пинг неприменим"
                            else -> "Пинг не измерен"
                        }
                        publish(
                            "Подключено · $pingLabel · интернет и Telegram проверены " +
                                "(${probe.elapsedMs} мс)"
                        )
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
                    publish("Подключение не удалось. Обнови подписки и попробуй снова.")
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
        if (intent?.getBooleanExtra(EXTRA_RUN_AUTO_CHECK, false) != true) return
        intent.removeExtra(EXTRA_RUN_AUTO_CHECK)
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                if (busy) setDetails("Автопроверка уже выполняется.")
                else requestVpnPermission()
            }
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
            duration = 220L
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
            val glow = ObjectAnimator.ofFloat(connectButton, View.TRANSLATION_Z, dp(6).toFloat(), dp(12).toFloat()).apply {
                duration = 720L
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                this.interpolator = interpolator
            }
            connectionPulse = AnimatorSet().apply {
                playTogether(scaleX, scaleY, labelAlpha, glow)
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
        connectButton.isEnabled = true
        connectButton.isClickable = true
        connectButton.alpha = 1f
        modeSwitch.isEnabled = true
        modeSwitch.isClickable = true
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
        updateRouteMap()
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
            else -> if (node == null) "АВТОВЫБОР СЕРВЕРА" else "НАЖМИ, ЧТОБЫ ИЗМЕНИТЬ"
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
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            elevation = dp(8).toFloat()
            background = NovaGlass.button(this@MainActivity, palette, 22f)
            foreground = NovaGlass.rippleMask(this@MainActivity, palette, 22f)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(17), dp(8), dp(16), dp(8))
        }
        val powerRing = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x443B3158)
                setStroke(dp(1), palette.accent)
            }
            elevation = dp(1).toFloat()
        }
        powerRing.addView(
            NovaIconView(this, NovaIconKind.POWER, palette.text),
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
        )
        content.addView(powerRing, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            marginEnd = dp(13)
        })
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connectButtonLabel = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 15f
            letterSpacing = 0.015f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(palette.text)
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD), Typeface.BOLD)
        }
        labels.addView(connectButtonLabel)
        labels.addView(TextView(this).apply {
            text = "ЗАЩИЩЁННОЕ СОЕДИНЕНИЕ NOVA"
            textSize = 8.5f
            letterSpacing = 0.025f
            includeFontPadding = false
            setTextColor(palette.muted)
            setPadding(0, dp(4), 0, 0)
        })
        content.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(TextView(this).apply {
            text = "›"
            textSize = 28f
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(palette.text)
        }, LinearLayout.LayoutParams(dp(25), -1))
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
    }

    override fun onResume() {
        super.onResume()
        serverScreenOpening = false
        if (displayedTheme != null && displayedTheme != NovaAppearance.selected(this)) {
            displayedTheme = NovaAppearance.selected(this)
            recreate()
            return
        }
        modeSwitch.setSelectedMode(SubscriptionManager.loadMode(this), animated = true)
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
