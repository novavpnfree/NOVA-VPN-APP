package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ServersActivity : Activity() {
    private val palette: NovaPalette get() = NovaAppearance.palette(this)
    private val executor = Executors.newSingleThreadExecutor()
    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRenderTask: Runnable? = null
    private var mode: SubscriptionMode = SubscriptionMode.BLACKLIST
    private var candidates: List<SavedConnection> = emptyList()
    private var ordered: List<SavedConnection> = emptyList()
    private var pingById: Map<String, Long> = emptyMap()
    private var noResponseIds: Set<String> = emptySet()
    private var probeById: Map<String, CandidateProbeResult> = emptyMap()
    private var pinging = false
    private var searchQuery = ""
    private var loadRequestId = 0
    private var visibleCount = 20
    private val pageSize = 20

    private lateinit var list: LinearLayout
    private lateinit var countText: TextView
    private lateinit var pingButton: Button
    private lateinit var vpnCheckButton: Button
    private lateinit var blacklistButton: Button
    private lateinit var whitelistButton: Button
    private lateinit var refreshButton: Button
    private lateinit var autoButton: Button
    private lateinit var searchInput: android.widget.EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = runCatching { SubscriptionManager.loadMode(this) }
            .getOrDefault(SubscriptionMode.BLACKLIST)
        applySystemBars()
        try {
            buildUi()
            reloadCandidates()
        } catch (error: Exception) {
            android.util.Log.e("NOVAServers", "Не удалось открыть список серверов", error)
            showOpenError(error)
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(palette.background) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(text("СЕРВЕРЫ", 25f, palette.text, true))
        content.addView(text(
            "Авто выбирает сервер. Полная проверка запускает туннель и проверяет интернет и Telegram; TCP измеряет только порт.",
            11f, palette.muted
        ).apply { setPadding(0, dp(4), 0, dp(10)) })

        autoButton = button("✓ АВТОВЫБОР СЕРВЕРА")
        content.addView(autoButton, LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(11)
        })
        autoButton.setOnClickListener {
            ConnectionStore.select(this, null)
            Toast.makeText(this, "Включён режим «Авто».", Toast.LENGTH_SHORT).show()
            renderList()
        }

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        blacklistButton = button("ЧЁРНЫЙ СПИСОК")
        whitelistButton = button("БЕЛЫЙ СПИСОК")
        modeRow.addView(blacklistButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) })
        modeRow.addView(whitelistButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(5) })
        content.addView(modeRow, margin(bottom = 9))

        searchInput = android.widget.EditText(this).apply {
            hint = "Поиск: LTE/5G · Все операторы · Европа"
            textSize = 12.5f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(palette.panel)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), palette.border)
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        searchInput.background = NovaGlass.panel(this, palette, 14f, palette.panelLight)
        content.addView(searchInput, margin(bottom = 10))
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = value?.toString().orEmpty()
                visibleCount = pageSize
                searchRenderTask?.let { searchHandler.removeCallbacks(it) }
                searchRenderTask = Runnable { renderList() }
                searchHandler.postDelayed(searchRenderTask!!, 140L)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        blacklistButton.setOnClickListener {
            mode = SubscriptionMode.BLACKLIST
            SubscriptionManager.saveMode(this, mode)
            resetPing()
            visibleCount = pageSize
            updateModeButtons()
            reloadCandidates()
        }
        whitelistButton.setOnClickListener {
            mode = SubscriptionMode.WHITELIST
            SubscriptionManager.saveMode(this, mode)
            resetPing()
            visibleCount = pageSize
            updateModeButtons()
            reloadCandidates()
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countText = text("Серверов: 0", 12f, palette.muted, true)
        actionRow.addView(countText, LinearLayout.LayoutParams(0, dp(44), 1f))
        pingButton = button("TCP")
        vpnCheckButton = button("ПРОВЕРКА VPN")
        refreshButton = button("↻")
        actionRow.addView(pingButton, LinearLayout.LayoutParams(dp(58), dp(42)).apply { marginStart = dp(3) })
        actionRow.addView(vpnCheckButton, LinearLayout.LayoutParams(dp(82), dp(42)).apply { marginStart = dp(3) })
        actionRow.addView(refreshButton, LinearLayout.LayoutParams(dp(52), dp(42)).apply { marginStart = dp(3) })
        content.addView(actionRow, margin(bottom = 12))
        pingButton.setOnClickListener { sortByPing() }
        vpnCheckButton.setOnClickListener { requestFullAutoVerification() }
        refreshButton.setOnClickListener { refreshSubscriptions() }

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)

        val connectButton = button("ПЕРЕЙТИ К ПОДКЛЮЧЕНИЮ")
        content.addView(connectButton, margin(top = 12, bottom = 10))
        connectButton.setOnClickListener {
            startActivity(
                android.content.Intent(this, MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        column.addView(
            NovaBottomNavigation.create(this, NovaTab.SERVERS),
            LinearLayout.LayoutParams(-1, dp(68))
        )
        setContentView(root)
        animateButton(blacklistButton)
        animateButton(whitelistButton)
        animateButton(autoButton)
        animateButton(pingButton)
        animateButton(vpnCheckButton)
        animateButton(refreshButton)
        animateButton(connectButton)
    }

    private fun reloadCandidates() {
        val requestedMode = mode
        val requestId = ++loadRequestId
        countText.text = "Загружаю серверы " + requestedMode.shortTitle + "…"
        list.removeAllViews()
        list.addView(card().apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            addView(text("Загружаю локальный список серверов…", 13f, palette.text, true))
            addView(text("Экран остаётся доступным во время загрузки.", 11f, palette.muted).apply {
                setPadding(0, dp(5), 0, 0)
            })
        }, margin(bottom = 9))

        executor.execute {
            val result = runCatching {
                ConnectionStore.loadSubscriptionCandidates(applicationContext, requestedMode)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestId != loadRequestId || requestedMode != mode) {
                    return@runOnUiThread
                }

                result.onSuccess { connections ->
                    candidates = connections
                    ordered = connections
                    visibleCount = pageSize
                    updateModeButtons()
                    renderList()
                }.onFailure { error ->
                    android.util.Log.e("NOVAServers", "Не удалось загрузить серверы", error)
                    candidates = emptyList()
                    ordered = emptyList()
                    countText.text = "Не удалось загрузить список"
                    list.removeAllViews()
                    list.addView(card().apply {
                        setPadding(dp(14), dp(14), dp(14), dp(14))
                        addView(text("Не удалось прочитать список серверов.", 13f, palette.text, true))
                        addView(text(error.message ?: "Проверь локальные данные и повтори загрузку.", 11f, palette.muted).apply {
                            setPadding(0, dp(5), 0, 0)
                        })
                    }, margin(bottom = 9))
                    Toast.makeText(
                        this,
                        "Ошибка списка серверов: " + (error.message ?: "ошибка данных"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showOpenError(error: Exception) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(palette.background)
        }
        root.addView(text("РАЗДЕЛ СЕРВЕРОВ", 22f, palette.text, true))
        root.addView(text(
            "Не получилось открыть список серверов. Это не отключает VPN.",
            13f, palette.muted
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        })
        root.addView(text(
            error.javaClass.simpleName + ": " + (error.message ?: "неизвестная ошибка"),
            10f, palette.warning
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(15))
        })
        val retry = button("ПОВТОРИТЬ")
        root.addView(retry, LinearLayout.LayoutParams(-1, dp(46)))
        retry.setOnClickListener { recreate() }
        root.addView(
            NovaBottomNavigation.create(this, NovaTab.SERVERS),
            LinearLayout.LayoutParams(-1, dp(78))
        )
        setContentView(root)
    }

    private fun updateModeButtons() {
        blacklistButton.alpha = if (mode == SubscriptionMode.BLACKLIST) 1f else 0.62f
        whitelistButton.alpha = if (mode == SubscriptionMode.WHITELIST) 1f else 0.62f
        blacklistButton.text = if (mode == SubscriptionMode.BLACKLIST) "✓ ЧЁРНЫЙ СПИСОК" else "ЧЁРНЫЙ СПИСОК"
        whitelistButton.text = if (mode == SubscriptionMode.WHITELIST) "✓ БЕЛЫЙ СПИСОК" else "БЕЛЫЙ СПИСОК"
    }

    private fun resetPing() {
        pingById = emptyMap()
        noResponseIds = emptySet()
        probeById = emptyMap()
        pinging = false
    }

    private fun filteredServers(): List<SavedConnection> {
        val query = searchQuery.trim().lowercase()
        if (query.isBlank()) return ordered
        val europeQuery = query == "европа" || query == "europe" || query == "🇪🇺"
        return ordered.filter { server ->
            val parsed = runCatching { ConnectionProfileParser.parse(server.link) }.getOrNull()
            val haystack = listOf(
                server.name,
                server.source,
                parsed?.host.orEmpty(),
                parsed?.protocol?.displayName.orEmpty()
            ).joinToString(" ").lowercase()
            haystack.contains(query) ||
                (europeQuery && server.source.contains("VLESSFORU", ignoreCase = true) &&
                    (server.name.contains("🇪🇺") ||
                        server.name.contains("оператор", ignoreCase = true) ||
                        server.name.contains("lte/5g", ignoreCase = true)))
        }
    }

    private fun renderList() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val filtered = filteredServers()
        countText.text = "Серверов ${mode.shortTitle}: ${filtered.size}" +
            if (searchQuery.isBlank()) "" else " · найдено"
        val selectedId = ConnectionStore.selectedId(this)
        val activeId = VpnStatus.activeConnectionId.value
        autoButton.text = if (selectedId == null) "✓ АВТОВЫБОР СЕРВЕРА" else "АВТОВЫБОР СЕРВЕРА"
        if (filtered.isEmpty()) {
            list.addView(card().apply {
                addView(text(
                    if (ordered.isEmpty()) "Пока нет серверов в этом режиме." else "По этому запросу серверы не найдены.",
                    14f, palette.text, true
                ))
                addView(text(
                    if (ordered.isEmpty()) "Нажми «Обновить», чтобы загрузить подписки." else "Попробуй «Европа», «Все операторы» или LTE/5G.",
                    11f, palette.muted
                ).apply { setPadding(0, dp(6), 0, 0) })
            }, margin(bottom = 9))
            return
        }

        filtered.take(visibleCount).forEach { server ->
            val profile = runCatching { ConnectionProfileParser.parse(server.link) }.getOrNull()
            val isSelected = server.id == selectedId
            val isActive = server.id == activeId
            val row = card(isSelected).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                isFocusable = true
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(palette.ripple), null, null
                )
            }
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(text(server.name, 14f, palette.text, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val isUdp = profile?.protocol == ConnectionProtocol.HYSTERIA2 ||
                profile?.protocol == ConnectionProtocol.TUIC
            val unsupportedXhttp = profile is VlessProfile &&
                profile.network?.equals("xhttp", ignoreCase = true) == true
            val probe = probeById[server.id]
            val ping = when {
                unsupportedXhttp -> "XHTTP · НЕ ПОДДЕРЖИВАЕТСЯ"
                probe?.status == CandidateProbeStatus.TCP_RESPONDED ->
                    "TCP ПОРТ ОТКРЫТ · ${probe.latencyMs ?: 0} мс"
                probe?.status == CandidateProbeStatus.TCP_NO_RESPONSE -> "TCP · НЕТ ОТВЕТА"
                probe?.status == CandidateProbeStatus.UDP_UNVERIFIED -> "UDP / QUIC"
                probe?.status == CandidateProbeStatus.INVALID_PROFILE -> "ОШИБКА ПРОФИЛЯ"
                probe?.status == CandidateProbeStatus.NOT_CHECKED -> "TCP · НЕ ПРОВЕРЕН"
                isUdp -> "UDP / QUIC · БЕЗ TCP"
                else -> "TCP · НЕ ПРОВЕРЕН"
            }
            val pingColor = when {
                unsupportedXhttp || probe?.status == CandidateProbeStatus.INVALID_PROFILE -> palette.warning
                probe?.status == CandidateProbeStatus.TCP_NO_RESPONSE -> palette.warning
                probe?.status == CandidateProbeStatus.TCP_RESPONDED -> palette.accent
                else -> palette.muted
            }
            titleRow.addView(text(ping, 9.5f, pingColor, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(titleRow)

            val health = ServerHealthStore.load(this, server.id)
            val healthLabel = when (health?.state) {
                ServerHealthState.CHECKING -> "ИДЁТ ПОЛНАЯ ПРОВЕРКА VPN…"
                ServerHealthState.VPN_READY -> "VPN РАБОТАЕТ · ИНТЕРНЕТ + TELEGRAM ДОСТУПНЫ"
                ServerHealthState.VPN_START_FAILED -> "VPN-ТУННЕЛЬ НЕ ЗАПУСТИЛСЯ"
                ServerHealthState.INTERNET_FAILED -> "VPN ЗАПУСТИЛСЯ · НЕТ ИНТЕРНЕТА"
                ServerHealthState.TELEGRAM_FAILED -> "VPN + ИНТЕРНЕТ OK · TELEGRAM НЕДОСТУПЕН"
                ServerHealthState.INTERNET_AND_TELEGRAM_FAILED -> "ТУННЕЛЬ ПОДНЯЛСЯ · СЕРВИСЫ НЕДОСТУПНЫ"
                ServerHealthState.CONFIG_INVALID -> "ОШИБКА КОНФИГУРАЦИИ"
                ServerHealthState.UNSUPPORTED -> "НЕ ПОДДЕРЖИВАЕТСЯ ЭТИМ ЯДРОМ"
                null -> "VPN · ЕЩЁ НЕ ПРОВЕРЕН"
            }
            val healthColor = when (health?.state) {
                ServerHealthState.VPN_READY -> palette.success
                ServerHealthState.CHECKING -> palette.accent
                null -> palette.muted
                else -> palette.warning
            }
            row.addView(text(healthLabel, 10f, healthColor, true).apply {
                setPadding(0, dp(5), 0, dp(1))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val detail = health?.detail ?: when (probe?.status) {
                CandidateProbeStatus.TCP_RESPONDED ->
                    "TCP-порт открылся, но запуск VPN и доступность Telegram ещё не проверялись."
                CandidateProbeStatus.TCP_NO_RESPONSE ->
                    "TCP не ответил. Это не доказывает, что узел не работает; авто проверит VPN отдельно."
                CandidateProbeStatus.UDP_UNVERIFIED ->
                    "UDP/QUIC нельзя оценить обычным TCP-пингом; нужна попытка VPN-подключения."
                CandidateProbeStatus.INVALID_PROFILE -> "Не удалось разобрать ссылку этого сервера."
                CandidateProbeStatus.NOT_CHECKED -> "Проверка порта не завершилась вовремя; состояние неизвестно."
                null -> "Нажми «ПРОВЕРКА VPN», чтобы запустить туннель и проверить доступность сервисов."
            }
            row.addView(text(detail, 9.5f, palette.muted).apply {
                setPadding(0, dp(3), 0, dp(2))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(text(
                when {
                    unsupportedXhttp -> "VLESS · XHTTP · требуется другое ядро"
                    profile != null -> profile.protocol.displayName + " · " + profile.host + ":" + profile.port
                    else -> "Неподдерживаемый профиль"
                },
                10f, if (unsupportedXhttp) palette.warning else palette.muted
            ).apply { setPadding(0, dp(5), 0, dp(2)) })
            row.addView(text(
                when {
                    isActive -> "● ПОДКЛЮЧЁН"
                    isSelected -> "✓ ВЫБРАН ДЛЯ ПОДКЛЮЧЕНИЯ"
                    else -> server.source
                },
                9f, if (isActive || isSelected) palette.accent else palette.muted, true
            ).apply { setPadding(0, dp(4), 0, 0) })

            row.setOnClickListener {
                ConnectionStore.select(this, server.id)
                Toast.makeText(this, "Выбран сервер: " + server.name, Toast.LENGTH_SHORT).show()
                renderList()
            }
            list.addView(row, margin(bottom = 9))
            NovaAnimations.attachPress(row)
        }

        if (filtered.size > visibleCount) {
            val remaining = filtered.size - visibleCount
            val nextPage = button("ПОКАЗАТЬ ЕЩЁ " + minOf(pageSize, remaining) + " · ОСТАЛОСЬ " + remaining)
            nextPage.setOnClickListener {
                visibleCount = (visibleCount + pageSize).coerceAtMost(ordered.size)
                renderList()
            }
            list.addView(nextPage, margin(top = 4, bottom = 12))
            NovaAnimations.attachPress(nextPage)
        }
    }

    private fun sortByPing() {
        if (pinging || candidates.isEmpty()) return
        pinging = true
        pingButton.isEnabled = false
        pingButton.text = "ПРОВЕРЯЮ…"
        countText.text = "Проверяю TCP-порты; это ещё не проверка VPN…"
        executor.execute {
            val result = runCatching {
                val timeout = (((candidates.size + 15) / 16).coerceAtLeast(1) * 1_250L + 1_500L)
                    .coerceIn(6_000L, 45_000L)
                SubscriptionManager.probeCandidates(
                    candidates,
                    maxConcurrent = 16,
                    timeoutMs = timeout,
                    connectTimeoutMs = 1_100
                )
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pinging = false
                pingButton.isEnabled = true
                pingButton.text = "↻  ПИНГ"
                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    android.util.Log.e("NOVAServers", "Проверка отклика завершилась ошибкой", error)
                    countText.text = "Не удалось проверить отклик"
                    Toast.makeText(this, error?.message ?: "Ошибка проверки серверов", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }

                val report = result.getOrThrow()
                probeById = report.associateBy { it.connection.id }
                val responded = report
                    .filter { it.status == CandidateProbeStatus.TCP_RESPONDED }
                    .sortedBy { it.latencyMs ?: Long.MAX_VALUE }
                pingById = responded.mapNotNull { item ->
                    item.latencyMs?.let { item.connection.id to it }
                }.toMap()
                noResponseIds = report
                    .filter { it.status == CandidateProbeStatus.TCP_NO_RESPONSE }
                    .mapTo(HashSet()) { it.connection.id }

                val udp = report.filter { it.status == CandidateProbeStatus.UDP_UNVERIFIED }
                val noReply = report.filter { it.status == CandidateProbeStatus.TCP_NO_RESPONSE }
                val notChecked = report.filter { it.status == CandidateProbeStatus.NOT_CHECKED }
                val invalid = report.filter { it.status == CandidateProbeStatus.INVALID_PROFILE }
                ordered = responded.map { it.connection } +
                    udp.map { it.connection } +
                    noReply.map { it.connection } +
                    notChecked.map { it.connection } +
                    invalid.map { it.connection }

                countText.text =
                    "Порт открыт: ${responded.size} · нет ответа: ${noReply.size} · UDP: ${udp.size} · неизвестно: ${notChecked.size}"
                visibleCount = pageSize
                renderList()
            }
        }
    }

    private fun requestFullAutoVerification() {
        if (pinging) {
            Toast.makeText(this, "Сначала дождись завершения TCP-проверки.", Toast.LENGTH_SHORT).show()
            return
        }
        val state = VpnStatus.state.value
        val connectedNow = state == VpnConnectionState.CONNECTED ||
            state == VpnConnectionState.CONNECTING ||
            state == VpnConnectionState.VERIFYING
        if (connectedNow) {
            AlertDialog.Builder(this)
                .setTitle("Полная проверка VPN")
                .setMessage(
                    "Проверка запустит автоматический подбор и заменит текущее VPN-подключение. " +
                        "Каждый кандидат будет оцениваться по запуску туннеля, интернету и доступности Telegram."
                )
                .setNegativeButton("ОТМЕНА", null)
                .setPositiveButton("ПРОВЕРИТЬ") { _, _ -> launchFullAutoVerification() }
                .show()
        } else {
            launchFullAutoVerification()
        }
    }

    private fun launchFullAutoVerification() {
        ConnectionStore.select(this, null)
        val intent = android.content.Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_RUN_AUTO_CHECK, true)
            addFlags(
                android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        startActivity(intent)
        overridePendingTransition(0, 0)
    }

    private fun refreshSubscriptions() {
        if (pinging || !refreshButton.isEnabled) return
        val requestedMode = mode
        refreshButton.isEnabled = false
        refreshButton.text = "ЗАГРУЗКА…"
        executor.execute {
            val result = runCatching {
                SubscriptionManager.refresh(applicationContext, requestedMode)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                refreshButton.isEnabled = true
                refreshButton.text = "ОБНОВИТЬ"
                if (result.isSuccess) {
                    resetPing()
                    reloadCandidates()
                    Toast.makeText(
                        this,
                        "Добавлено серверов: " + result.getOrThrow().added,
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val error = result.exceptionOrNull()
                    android.util.Log.e("NOVAServers", "Не удалось обновить подписки", error)
                    Toast.makeText(
                        this,
                        "Не удалось обновить подписки: " + (error?.message ?: "ошибка"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun card(selected: Boolean = false) = LinearLayout(this).apply {
        background = NovaGlass.panel(
            this@ServersActivity,
            palette,
            18f,
            if (selected) palette.selectedStart else palette.panel
        )
        elevation = dp(3).toFloat()
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = true
        }

    private fun button(value: String) = Button(this).apply {
        text = value
        textSize = 11.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.01f
        isAllCaps = false
        setTextColor(palette.text)
        backgroundTintList = null
        backgroundTintMode = null
        background = NovaGlass.button(this@ServersActivity, palette, 14f)
        foreground = NovaGlass.rippleMask(this@ServersActivity, palette, 14f)
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        stateListAnimator = null
        NovaAnimations.attachPress(this)
    }

    private fun margin(bottom: Int = 0, top: Int = 0) =
        LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(bottom)
            topMargin = dp(top)
        }

    private fun animateButton(view: View) = NovaAnimations.attachPress(view)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun applySystemBars() {
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        window.decorView.systemUiVisibility = if (palette.lightSystemBars) {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                if (android.os.Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        } else 0
    }

    override fun onResume() {
        super.onResume()
        if (!::list.isInitialized) return
        val savedMode = runCatching { SubscriptionManager.loadMode(this) }
            .getOrDefault(mode)
        if (savedMode != mode) {
            mode = savedMode
            resetPing()
            visibleCount = pageSize
            updateModeButtons()
            reloadCandidates()
        } else {
            renderList()
        }
    }

    override fun onDestroy() {
        searchRenderTask?.let { searchHandler.removeCallbacks(it) }
        loadRequestId++
        executor.shutdownNow()
        super.onDestroy()
    }
}
