package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ServersActivity : Activity() {
    private val palette: NovaPalette get() = NovaAppearance.palette(this)
    private val executor = Executors.newSingleThreadExecutor()
    private val probeExecutor = Executors.newSingleThreadExecutor()
    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRenderTask: Runnable? = null

    private var mode: SubscriptionMode = SubscriptionMode.BLACKLIST
    private var candidates: List<SavedConnection> = emptyList()
    private var ordered: List<SavedConnection> = emptyList()
    private var visibleCount = 20
    private val pageSize = 20
    private var loadRequestId = 0
    private var searchQuery = ""
    private var quickFilter = QuickFilter.ALL
    private var loading = false
    private var probingAll = false
    private var initialFetchAttempted = false
    private var probeSummary = ""

    private lateinit var list: LinearLayout
    private lateinit var countText: TextView
    private lateinit var autoButton: Button
    private lateinit var countryButton: Button
    private lateinit var checkButton: Button
    private lateinit var refreshButton: Button
    private lateinit var blacklistButton: Button
    private lateinit var whitelistButton: Button
    private lateinit var searchInput: android.widget.EditText
    private lateinit var filterButtons: Map<QuickFilter, Button>

    private enum class QuickFilter(val title: String) {
        ALL("ВСЕ"),
        LTE("LTE/5G"),
        ALL_OPERATORS("ВСЕ ОПЕРАТОРЫ"),
        EUROPE("ЕВРОПА")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = SubscriptionManager.loadMode(this)
        applySystemBars()
        buildUi()
        reloadCandidates()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(palette.background) }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        scroll.addView(content)
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(text("СЕРВЕРЫ", 24f, palette.text, true))
        content.addView(text(
            "«ПИНГ ВСЕ» проверяет совместимость профиля с ядром NOVA и доступность TCP. UDP не помечается мёртвым. TCP без ответа не запрещает ручное подключение.",
            11f, palette.muted
        ).apply { setPadding(0, dp(4), 0, dp(11)) })

        autoButton = button("")
        content.addView(autoButton, LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(11)
        })
        autoButton.setOnClickListener { toggleAutoSelection() }

        countryButton = button("")
        content.addView(countryButton, LinearLayout.LayoutParams(-1, dp(43)).apply {
            bottomMargin = dp(9)
        })
        countryButton.setOnClickListener { chooseServerCountry() }

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        blacklistButton = button("ЧЁРНЫЙ СПИСОК")
        whitelistButton = button("БЕЛЫЙ СПИСОК")
        modeRow.addView(blacklistButton, LinearLayout.LayoutParams(0, dp(43), 1f).apply {
            marginEnd = dp(5)
        })
        modeRow.addView(whitelistButton, LinearLayout.LayoutParams(0, dp(43), 1f).apply {
            marginStart = dp(5)
        })
        content.addView(modeRow, margin(bottom = 9))
        blacklistButton.setOnClickListener { changeMode(SubscriptionMode.BLACKLIST) }
        whitelistButton.setOnClickListener { changeMode(SubscriptionMode.WHITELIST) }

        searchInput = android.widget.EditText(this).apply {
            hint = "Поиск сервера, оператора или страны"
            textSize = 12.5f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            background = NovaGlass.panel(this@ServersActivity, palette, 14f, palette.panelLight)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        content.addView(searchInput, margin(bottom = 9))
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = value?.toString().orEmpty()
                visibleCount = pageSize
                scheduleRender()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filterButtons = QuickFilter.values().associateWith { filter ->
            button(filter.title).apply {
                textSize = 9.5f
                minHeight = dp(37)
                setPadding(dp(10), 0, dp(10), 0)
                filterRow.addView(this, LinearLayout.LayoutParams(-2, dp(37)).apply {
                    marginEnd = dp(6)
                })
                setOnClickListener {
                    quickFilter = filter
                    visibleCount = pageSize
                    updateFilterButtons()
                    renderList()
                }
            }
        }
        filterScroll.addView(filterRow)
        content.addView(filterScroll, margin(bottom = 10))

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countText = text("Серверов: 0", 11.5f, palette.muted, true)
        actionRow.addView(countText, LinearLayout.LayoutParams(0, dp(44), 1f))
        checkButton = button("ПИНГ ВСЕ").apply {
            textSize = 9.5f
            minHeight = dp(42)
            setPadding(dp(7), 0, dp(7), 0)
        }
        refreshButton = button("ОБНОВИТЬ").apply {
            textSize = 9.5f
            minHeight = dp(42)
            setPadding(dp(7), 0, dp(7), 0)
        }
        actionRow.addView(checkButton, LinearLayout.LayoutParams(dp(96), dp(42)).apply {
            marginStart = dp(4)
        })
        actionRow.addView(refreshButton, LinearLayout.LayoutParams(dp(83), dp(42)).apply {
            marginStart = dp(5)
        })
        content.addView(actionRow, margin(bottom = 10))
        checkButton.setOnClickListener { checkAllServers() }
        refreshButton.setOnClickListener { refreshSubscriptions() }

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)

        val connectButton = button("НА ГЛАВНУЮ")
        content.addView(connectButton, margin(top = 12, bottom = 8))
        connectButton.setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            overridePendingTransition(0, 0)
        }

        shell.addView(
            NovaBottomNavigation.create(this, NovaTab.SERVERS),
            LinearLayout.LayoutParams(-1, dp(68))
        )
        updateModeButtons()
        updateAutoButton()
        updateCountryButton()
        updateFilterButtons()
        setContentView(root)
    }

    private fun toggleAutoSelection() {
        val enablingAuto = !ConnectionStore.autoSelectionEnabled(this)
        ConnectionStore.select(this, null)
        ConnectionStore.setAutoSelectionEnabled(this, enablingAuto)
        Toast.makeText(
            this,
            if (enablingAuto) "Автовыбор включён. Следующее подключение подберёт сервер."
            else "Автовыбор выключен. Выбери сервер вручную.",
            Toast.LENGTH_SHORT
        ).show()
        updateAutoButton()
        renderList()
    }

    private fun updateAutoButton() {
        val enabled = ConnectionStore.autoSelectionEnabled(this)
        autoButton.text = if (enabled) "✓ АВТО · ВКЛЮЧЕНО" else "АВТО · ВЫКЛЮЧЕНО"
        autoButton.setTextColor(if (enabled) palette.text else palette.muted)
        autoButton.alpha = if (enabled) 1f else 0.78f
    }

    private fun updateCountryButton() {
        if (!::countryButton.isInitialized) return
        val selected = ServerCountryRoutingStore.load(this)?.let { code ->
            ServerCountryCatalog.countries.firstOrNull { it.code == code }
        }
        countryButton.text = selected?.let {
            "СТРАНА: ${it.flag} ${it.title} · АВТОПОИСК"
        } ?: "СТРАНА: ЛЮБАЯ · АВТОПОИСК"
        countryButton.setTextColor(if (selected != null) palette.text else palette.muted)
    }

    private fun chooseServerCountry() {
        val countries = ServerCountryCatalog.countries.sortedBy { it.title }
        val labels = listOf("Любая страна · обычный автовыбор") +
            countries.map { "${it.flag}  ${it.title}" }
        val selectedCode = ServerCountryRoutingStore.load(this)
        val selectedIndex = if (selectedCode == null) 0 else
            countries.indexOfFirst { it.code == selectedCode }.let { if (it < 0) 0 else it + 1 }

        AlertDialog.Builder(this)
            .setTitle("СТРАНА VPN-ВЫХОДА")
            .setSingleChoiceItems(labels.toTypedArray(), selectedIndex) { dialog, which ->
                val code = if (which == 0) null else countries[which - 1].code
                ServerCountryRoutingStore.save(this, code)
                ConnectionStore.select(this, null)
                ConnectionStore.setAutoSelectionEnabled(this, true)
                updateAutoButton()
                updateCountryButton()
                renderList()
                Toast.makeText(
                    this,
                    if (code == null) "Обычный автовыбор включён."
                    else "Автопоиск рабочих серверов: ${countries[which - 1].title}.",
                    Toast.LENGTH_LONG
                ).show()
                dialog.dismiss()
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun changeMode(newMode: SubscriptionMode) {
        if (mode == newMode) return
        mode = newMode
        SubscriptionManager.saveMode(this, mode)
        visibleCount = pageSize
        updateModeButtons()
        reloadCandidates()
    }

    private fun updateModeButtons() {
        if (!::blacklistButton.isInitialized || !::whitelistButton.isInitialized) return
        val inBlacklist = mode == SubscriptionMode.BLACKLIST
        blacklistButton.text = if (inBlacklist) "✓ ЧЁРНЫЙ СПИСОК" else "ЧЁРНЫЙ СПИСОК"
        whitelistButton.text = if (!inBlacklist) "✓ БЕЛЫЙ СПИСОК" else "БЕЛЫЙ СПИСОК"
        blacklistButton.alpha = if (inBlacklist) 1f else 0.68f
        whitelistButton.alpha = if (inBlacklist) 0.68f else 1f
    }

    private fun updateFilterButtons() {
        if (!::filterButtons.isInitialized) return
        filterButtons.forEach { (filter, button) ->
            val selected = filter == quickFilter
            button.alpha = if (selected) 1f else 0.7f
            button.setTextColor(if (selected) palette.text else palette.muted)
        }
    }

    private fun scheduleRender() {
        searchRenderTask?.let { searchHandler.removeCallbacks(it) }
        searchRenderTask = Runnable { renderList() }
        searchHandler.postDelayed(searchRenderTask!!, 120L)
    }

    private fun reloadCandidates() {
        val requestedMode = mode
        val requestId = ++loadRequestId
        loading = true
        countText.text = "Загружаю серверы \${requestedMode.shortTitle}…"
        list.removeAllViews()
        list.addView(card().apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            addView(text("Загрузка локального списка…", 13f, palette.text, true))
            addView(text("Список появится после чтения сохранённых подписок.", 10.5f, palette.muted)
                .apply { setPadding(0, dp(5), 0, 0) })
        }, margin(bottom = 9))

        executor.execute {
            val result = runCatching {
                ConnectionStore.loadSubscriptionCandidates(applicationContext, requestedMode)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestId != loadRequestId || requestedMode != mode) return@runOnUiThread
                loading = false
                result.onSuccess { connections ->
                    candidates = connections
                    ordered = connections.sortedWith(
                        compareBy<SavedConnection> { serverCountrySortKey(it) }
                            .thenBy { it.name.lowercase() }
                    )
                    visibleCount = pageSize
                    probeSummary = ""
                    updateModeButtons()
                    renderList()
                    if (connections.isEmpty() && !initialFetchAttempted &&
                        SubscriptionManager.lastRefresh(this, requestedMode) == 0L
                    ) {
                        initialFetchAttempted = true
                        refreshSubscriptions()
                    }
                }.onFailure { error ->
                    candidates = emptyList()
                    ordered = emptyList()
                    countText.text = "Не удалось загрузить список"
                    list.removeAllViews()
                    list.addView(card().apply {
                        setPadding(dp(14), dp(14), dp(14), dp(14))
                        addView(text("Не удалось прочитать список серверов.", 13f, palette.text, true))
                        addView(text(error.message ?: "Проверь сохранённые подписки и повтори загрузку.", 10.5f, palette.muted)
                            .apply { setPadding(0, dp(5), 0, 0) })
                    }, margin(bottom = 9))
                }
            }
        }
    }

    private fun serverCountrySortKey(server: SavedConnection): String {
        val location = ServerCountryCatalog.detect(server.name + " " + server.source)
        return location?.title ?: "ZZZ"
    }

    private fun isLteServer(server: SavedConnection): Boolean {
        val value = (server.name + " " + server.source).lowercase()
        return value.contains("lte/5g") || value.contains("lte 5g") || value.contains("lte-5g")
    }

    private fun isAllOperatorsServer(server: SavedConnection): Boolean {
        val value = (server.name + " " + server.source).lowercase()
        return isLteServer(server) && (
            value.contains("все операторы") || value.contains("all operators")
        )
    }

    private fun isEuropeServer(server: SavedConnection): Boolean {
        val value = (server.name + " " + server.source).lowercase()
        return value.contains("🇪🇺") || value.contains("европа") || value.contains("europe")
    }

    private fun filteredServers(): List<SavedConnection> {
        val filteredByType = when (quickFilter) {
            QuickFilter.ALL -> ordered
            QuickFilter.LTE -> ordered.filter(::isLteServer)
            QuickFilter.ALL_OPERATORS -> ordered.filter(::isAllOperatorsServer)
            QuickFilter.EUROPE -> ordered.filter(::isEuropeServer)
        }
        val query = searchQuery.trim().lowercase()
        if (query.isBlank()) return filteredByType
        return filteredByType.filter { server ->
            val profile = runCatching { ConnectionProfileParser.parse(server.link) }.getOrNull()
            listOf(
                server.name,
                server.source,
                profile?.host.orEmpty(),
                profile?.protocol?.displayName.orEmpty()
            ).joinToString(" ").lowercase().contains(query)
        }
    }

    private fun renderList() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val filtered = filteredServers()
        val selectedId = ConnectionStore.selectedId(this)
        val activeId = VpnStatus.activeConnectionId.value
        val autoEnabled = ConnectionStore.autoSelectionEnabled(this)

        countText.text = "Серверов: \${filtered.size}" +
            if (searchQuery.isBlank()) "" else " · найдено"
        autoButton.text = if (autoEnabled) "✓ АВТО · ВКЛЮЧЕНО" else "АВТО · ВЫКЛЮЧЕНО"
        if (probeSummary.isNotBlank() && searchQuery.isBlank()) {
            countText.text = countText.text.toString() + " · " + probeSummary
        }

        if (filtered.isEmpty()) {
            list.addView(card().apply {
                setPadding(dp(14), dp(14), dp(14), dp(14))
                addView(text(
                    if (ordered.isEmpty()) "В этом режиме пока нет загруженных серверов." else
                        when (quickFilter) {
                            QuickFilter.LTE -> "В подписке не найдено серверов LTE/5G."
                            QuickFilter.ALL_OPERATORS -> "Не найдено серверов с меткой «Все операторы»."
                            QuickFilter.EUROPE -> "Не найдено серверов с меткой «Европа»."
                            QuickFilter.ALL -> "По этому запросу серверы не найдены."
                        },
                    13f, palette.text, true
                ))
                addView(text("Обнови подписки или выбери другой фильтр.", 10.5f, palette.muted)
                    .apply { setPadding(0, dp(6), 0, 0) })
            }, margin(bottom = 9))
            return
        }

        filtered.take(visibleCount).forEach { server ->
            val profile = runCatching { ConnectionProfileParser.parse(server.link) }.getOrNull()
            val isSelected = server.id == selectedId
            val isActive = server.id == activeId
            val unsupportedXhttp = profile is VlessProfile &&
                profile.network?.equals("xhttp", ignoreCase = true) == true
            val health = ServerHealthStore.load(this, server.id)
            val ping = ServerPingStore.load(this, server.id)

            val row = card(isSelected).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), dp(11), dp(13), dp(11))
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
            titleRow.addView(text(server.name, 13.5f, palette.text, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val healthTitle = when {
                unsupportedXhttp || health?.state == ServerHealthState.UNSUPPORTED -> "XHTTP · НЕ ПОДДЕРЖИВАЕТСЯ"
                health?.state == ServerHealthState.VPN_READY -> "VPN РАБОТАЕТ"
                health?.state == ServerHealthState.CHECKING -> "ПРОВЕРКА VPN…"
                health?.state == ServerHealthState.VPN_START_FAILED -> "VPN НЕ ЗАПУСТИЛСЯ"
                health?.state == ServerHealthState.TELEGRAM_FAILED -> "TELEGRAM НЕДОСТУПЕН"
                health?.state == ServerHealthState.INTERNET_FAILED ||
                    health?.state == ServerHealthState.INTERNET_AND_TELEGRAM_FAILED -> "ТРАФИК НЕ ПРОШЁЛ"
                health?.state == ServerHealthState.CONFIG_INVALID -> "ОШИБКА ПРОФИЛЯ"
                health?.state == ServerHealthState.COUNTRY_MISMATCH -> "ДРУГАЯ СТРАНА"
                health?.state == ServerHealthState.COUNTRY_UNVERIFIED -> "СТРАНА НЕ ПОДТВЕРЖДЕНА"
                ping?.status == CandidateProbeStatus.TCP_RESPONDED -> "ЯДРО ПРИНЯЛО · TCP OK"
                ping?.status == CandidateProbeStatus.TCP_NO_RESPONSE -> "ЯДРО ПРИНЯЛО · TCP НЕТ"
                ping?.status == CandidateProbeStatus.UDP_UNVERIFIED -> "ЯДРО ПРИНЯЛО · UDP"
                ping?.status == CandidateProbeStatus.CORE_REJECTED -> "ЯДРО ОТКЛОНИЛО"
                ping?.status == CandidateProbeStatus.INVALID_PROFILE -> "ОШИБКА ФОРМАТА"
                else -> "НЕ ПРОВЕРЕН"
            }
            val healthColor = when {
                health?.state == ServerHealthState.VPN_READY ||
                    ping?.status == CandidateProbeStatus.TCP_RESPONDED -> palette.success
                health?.state == ServerHealthState.CHECKING ||
                    ping?.status == CandidateProbeStatus.UDP_UNVERIFIED -> palette.accent
                ping?.status == CandidateProbeStatus.TCP_NO_RESPONSE -> palette.accent
                health == null && ping == null -> palette.muted
                else -> palette.warning
            }
            titleRow.addView(text(healthTitle, 9.2f, healthColor, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(titleRow)

            val detectedCountry = ServerCountryCatalog.detect(server.name + " " + server.source)
            row.addView(text(
                detectedCountry?.let { "ЛОКАЦИЯ · ${it.flag} ${it.title}" } ?: "ЛОКАЦИЯ · НЕ ОПРЕДЕЛЕНА",
                9.2f,
                if (detectedCountry != null) palette.accent else palette.muted,
                detectedCountry != null
            ).apply { setPadding(0, dp(4), 0, 0) })

            val profileText = when {
                unsupportedXhttp -> "VLESS · XHTTP · требуется поддержка в ядре"
                profile != null -> profile.protocol.displayName + " · " + profile.host + ":" + profile.port
                else -> "Неподдерживаемый профиль"
            }
            row.addView(text(profileText, 10f, if (unsupportedXhttp) palette.warning else palette.muted)
                .apply { setPadding(0, dp(4), 0, dp(1)) })

            val pingLabel = ping?.let {
                when (it.status) {
                    CandidateProbeStatus.TCP_RESPONDED -> "TCP ДОСТУПЕН · ${it.latencyMs ?: "?"} мс"
                    CandidateProbeStatus.TCP_NO_RESPONSE -> "TCP БЕЗ ОТВЕТА · РУЧНОЙ ЗАПУСК НЕ ЗАПРЕЩЁН"
                    CandidateProbeStatus.UDP_UNVERIFIED -> "UDP · TCP-ПИНГ НЕПРИМЕНИМ"
                    CandidateProbeStatus.CORE_REJECTED -> "ТЕКУЩЕЕ ЯДРО NOVA НЕ ПРИНИМАЕТ ПРОФИЛЬ"
                    CandidateProbeStatus.INVALID_PROFILE -> "ПРОФИЛЬ · ОШИБКА ФОРМАТА"
                    CandidateProbeStatus.NOT_CHECKED -> "ПРОВЕРКА · НЕ ЗАВЕРШЕНА"
                }
            }
            if (pingLabel != null) {
                val pingColor = when (ping?.status) {
                    CandidateProbeStatus.TCP_RESPONDED -> palette.success
                    CandidateProbeStatus.TCP_NO_RESPONSE,
                    CandidateProbeStatus.UDP_UNVERIFIED -> palette.accent
                    else -> palette.warning
                }
                row.addView(text(pingLabel, 9.5f, pingColor, true)
                    .apply { setPadding(0, dp(4), 0, dp(1)) })
            }

            val healthDetail = health?.detail ?: when {
                unsupportedXhttp -> "Этот профиль не поддерживается текущей версией ядра."
                ping?.status == CandidateProbeStatus.CORE_REJECTED ->
                    "Конфигурация не прошла проверку текущим ядром NOVA."
                ping?.status == CandidateProbeStatus.TCP_NO_RESPONSE ->
                    "Профиль принят ядром. TCP-проверка не ответила, но ручной запуск VPN всё равно разрешён."
                ping?.status == CandidateProbeStatus.TCP_RESPONDED ||
                    ping?.status == CandidateProbeStatus.UDP_UNVERIFIED ->
                    "Профиль принят ядром. Реальная работа VPN подтверждается только после запуска туннеля."
                else -> "Нажми «ПОДКЛЮЧИТЬ» на главной для полной проверки VPN-туннеля."
            }
            row.addView(text(healthDetail, 9.5f, palette.muted).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(text(
                when {
                    isActive -> "● ПОДКЛЮЧЁН"
                    isSelected -> "✓ ВЫБРАН · РУЧНОЙ РЕЖИМ"
                    else -> server.source
                },
                9f, if (isActive || isSelected) palette.accent else palette.muted, true
            ).apply { setPadding(0, dp(5), 0, 0) })

            row.setOnClickListener {
                ConnectionStore.select(this, server.id)
                ConnectionStore.setAutoSelectionEnabled(this, false)
                updateAutoButton()
                Toast.makeText(this, "Выбран сервер: " + server.name, Toast.LENGTH_SHORT).show()
                renderList()
            }
            list.addView(row, margin(bottom = 8))
            NovaAnimations.attachPress(row)
        }

        if (filtered.size > visibleCount) {
            val remaining = filtered.size - visibleCount
            val nextPage = button("ПОКАЗАТЬ ЕЩЁ " + minOf(pageSize, remaining) + " · ОСТАЛОСЬ " + remaining)
            nextPage.setOnClickListener {
                visibleCount = (visibleCount + pageSize).coerceAtMost(filtered.size)
                renderList()
            }
            list.addView(nextPage, margin(top = 4, bottom = 12))
            NovaAnimations.attachPress(nextPage)
        }
    }

    private fun checkAllServers() {
        if (probingAll || loading) return
        val snapshot = candidates.toList()
        if (snapshot.isEmpty()) {
            if (!initialFetchAttempted) {
                initialFetchAttempted = true
                refreshSubscriptions()
            } else {
                Toast.makeText(this, "В режиме ${mode.shortTitle} пока нет серверов. Обнови подписки.", Toast.LENGTH_LONG).show()
            }
            return
        }

        probingAll = true
        checkButton.isEnabled = false
        checkButton.text = "ПИНГ…"
        probeSummary = ""
        countText.text = "Проверяю 0 из ${snapshot.size} серверов…"
        val timeoutMs = (((snapshot.size + 47) / 48).coerceAtLeast(1) * 2_500L + 6_000L)
            .coerceIn(12_000L, 90_000L)

        probeExecutor.execute {
            val scan = runCatching {
                SubscriptionManager.probeCandidates(
                    candidates = snapshot,
                    protectSocket = { socket -> AutoVlessVpnService.protectProbeSocket(socket) },
                    maxConcurrent = 48,
                    timeoutMs = timeoutMs,
                    connectTimeoutMs = 1_700,
                    context = applicationContext,
                    onProgress = { completed, total ->
                        if (completed == total || completed % 5 == 0) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed && probingAll) {
                                    countText.text = "Проверяю серверы: $completed / $total…"
                                }
                            }
                        }
                    }
                )
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                probingAll = false
                checkButton.isEnabled = true
                checkButton.text = "ПИНГ ВСЕ"
                scan.onSuccess { results ->
                    results.forEach { result ->
                        ServerPingStore.save(this, result.connection.id, result.status, result.latencyMs)
                    }
                    val priority = mapOf(
                        CandidateProbeStatus.TCP_RESPONDED to 0,
                        CandidateProbeStatus.UDP_UNVERIFIED to 1,
                        CandidateProbeStatus.TCP_NO_RESPONSE to 2,
                        CandidateProbeStatus.NOT_CHECKED to 3,
                        CandidateProbeStatus.CORE_REJECTED to 4,
                        CandidateProbeStatus.INVALID_PROFILE to 5
                    )
                    ordered = results.sortedWith(
                        compareBy<CandidateProbeResult>(
                            { priority[it.status] ?: 5 },
                            { it.latencyMs ?: Long.MAX_VALUE }
                        )
                    ).map { it.connection }
                    val reachable = results.count { it.status == CandidateProbeStatus.TCP_RESPONDED }
                    val noResponse = results.count { it.status == CandidateProbeStatus.TCP_NO_RESPONSE }
                    val udp = results.count { it.status == CandidateProbeStatus.UDP_UNVERIFIED }
                    val coreRejected = results.count { it.status == CandidateProbeStatus.CORE_REJECTED }
                    val invalid = results.count { it.status == CandidateProbeStatus.INVALID_PROFILE }
                    val notChecked = results.count { it.status == CandidateProbeStatus.NOT_CHECKED }
                    val coreAccepted = reachable + noResponse + udp
                    probeSummary = "ядро приняло: $coreAccepted · TCP: $reachable · UDP: $udp · без TCP: $noResponse · отклонено: $coreRejected"
                    visibleCount = maxOf(visibleCount, pageSize)
                    renderList()
                    Toast.makeText(
                        this,
                        "Ядро NOVA приняло профилей: $coreAccepted. TCP ответ: $reachable; TCP без ответа: $noResponse (ручной запуск разрешён); UDP: $udp; ядро отклонило: $coreRejected; формат ошибки: $invalid; не завершено: $notChecked.",
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure { error ->
                    Toast.makeText(this, "Проверка не завершена: ${error.message ?: "ошибка"}", Toast.LENGTH_LONG).show()
                    renderList()
                }
            }
        }
    }

    private fun refreshSubscriptions() {
        if (!refreshButton.isEnabled || loading) return
        val requestedMode = mode
        refreshButton.isEnabled = false
        refreshButton.text = "ЗАГРУЗКА…"
        executor.execute {
            val result = runCatching { SubscriptionManager.refresh(applicationContext, requestedMode) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                refreshButton.isEnabled = true
                refreshButton.text = "ОБНОВИТЬ"
                if (result.isSuccess) {
                    reloadCandidates()
                    Toast.makeText(this, "Добавлено серверов: " + result.getOrThrow().added, Toast.LENGTH_LONG).show()
                } else {
                    val error = result.exceptionOrNull()
                    android.util.Log.e("NOVAServers", "Не удалось обновить подписки", error)
                    Toast.makeText(this, "Не удалось обновить подписки: " + (error?.message ?: "ошибка данных"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun card(selected: Boolean = false) = LinearLayout(this).apply {
        background = NovaGlass.panel(
            this@ServersActivity, palette, 18f,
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
            includeFontPadding = false
        }

    private fun button(value: String) = Button(this).apply {
        text = value
        textSize = 11f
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
        minHeight = dp(42)
        stateListAnimator = null
        NovaAnimations.attachPress(this)
    }

    private fun margin(bottom: Int = 0, top: Int = 0) =
        LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(bottom)
            topMargin = dp(top)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun applySystemBars() {
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (palette.lightSystemBars) {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        } else 0
        NovaSystemUi.apply(this)
    }

    override fun onResume() {
        super.onResume()
        applySystemBars()
        val savedMode = SubscriptionManager.loadMode(this)
        if (savedMode != mode) {
            mode = savedMode
            updateModeButtons()
            reloadCandidates()
        } else {
            updateAutoButton()
            renderList()
        }
    }

    override fun onDestroy() {
        searchRenderTask?.let { searchHandler.removeCallbacks(it) }
        loadRequestId++
        executor.shutdownNow()
        probeExecutor.shutdownNow()
        super.onDestroy()
    }
}
