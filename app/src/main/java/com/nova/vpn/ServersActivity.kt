package com.nova.vpn

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
    private var mode: SubscriptionMode = SubscriptionMode.BLACKLIST
    private var candidates: List<SavedConnection> = emptyList()
    private var ordered: List<SavedConnection> = emptyList()
    private var pingById: Map<String, Long> = emptyMap()
    private var pinging = false
    private var loadRequestId = 0
    private var visibleCount = 30
    private val pageSize = 30

    private lateinit var list: LinearLayout
    private lateinit var countText: TextView
    private lateinit var pingButton: Button
    private lateinit var blacklistButton: Button
    private lateinit var whitelistButton: Button
    private lateinit var refreshButton: Button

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
        root.addView(WinterSnowView(this), FrameLayout.LayoutParams(-1, -1))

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
            "Выбери узел NOVA или отсортируй список по отклику.",
            11f, palette.muted
        ).apply { setPadding(0, dp(4), 0, dp(16)) })

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        blacklistButton = button("ЧЁРНЫЙ СПИСОК")
        whitelistButton = button("БЕЛЫЙ СПИСОК")
        modeRow.addView(blacklistButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) })
        modeRow.addView(whitelistButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(5) })
        content.addView(modeRow, margin(bottom = 10))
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
        countText = text("Серверов: 0", 13f, palette.muted, true)
        actionRow.addView(countText, LinearLayout.LayoutParams(0, dp(46), 1f))
        pingButton = button("↻  ПИНГ")
        refreshButton = button("ОБНОВИТЬ")
        actionRow.addView(pingButton, LinearLayout.LayoutParams(dp(112), dp(44)).apply { marginStart = dp(5) })
        actionRow.addView(refreshButton, LinearLayout.LayoutParams(dp(112), dp(44)).apply { marginStart = dp(5) })
        content.addView(actionRow, margin(bottom = 12))
        pingButton.setOnClickListener { sortByPing() }
        refreshButton.setOnClickListener { refreshSubscriptions() }

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)

        val connectButton = button("ПЕРЕЙТИ К ПОДКЛЮЧЕНИЮ")
        content.addView(connectButton, margin(top = 12, bottom = 10))
        connectButton.setOnClickListener {
            startActivity(
                android.content.Intent(this, MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        column.addView(
            NovaBottomNavigation.create(this, NovaTab.SERVERS),
            LinearLayout.LayoutParams(-1, dp(78))
        )
        setContentView(root)
        animateButton(blacklistButton)
        animateButton(whitelistButton)
        animateButton(pingButton)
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
        pinging = false
    }

    private fun renderList() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        countText.text = "Серверов " + mode.shortTitle + ": " + ordered.size
        val selectedId = ConnectionStore.selectedId(this)
        val activeId = VpnStatus.activeConnectionId.value
        if (ordered.isEmpty()) {
            list.addView(card().apply {
                addView(text("Пока нет серверов в этом режиме.", 14f, palette.text, true))
                addView(text("Нажми «Обновить», чтобы загрузить подписки.", 11f, palette.muted).apply {
                    setPadding(0, dp(6), 0, 0)
                })
            }, margin(bottom = 9))
            return
        }

        ordered.take(visibleCount).forEach { server ->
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
            titleRow.addView(text(server.name, 14f, palette.text, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            val ping = pingById[server.id]?.let { "$it мс" }
                ?: if (pingById.isEmpty()) "—" else "UDP / нет ответа"
            titleRow.addView(text(ping, 11f,
                if (server.id in pingById) palette.success else palette.muted, true))
            row.addView(titleRow)
            row.addView(text(
                profile?.let { it.protocol.displayName + " · " + it.host + ":" + it.port }
                    ?: "Неподдерживаемый профиль",
                10f, palette.muted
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

        if (ordered.size > visibleCount) {
            val remaining = ordered.size - visibleCount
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
        countText.text = "Проверяю отклик серверов…"
        executor.execute {
            val result = runCatching {
                SubscriptionManager.pingCandidates(
                    candidates.take(600),
                    maxConcurrent = 14,
                    timeoutMs = 18_000L,
                    connectTimeoutMs = 2_000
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

                val results = result.getOrThrow()
                val rankedIds = results.mapTo(HashSet()) { it.connection.id }
                val remaining = candidates.filterNot { it.id in rankedIds }
                val ranked = results.map { it.connection }
                pingById = results.associate { it.connection.id to it.latencyMs }
                ordered = ranked + remaining
                visibleCount = pageSize
                countText.text = "Отвечают: " + ranked.size + " · остальные ниже"
                renderList()
            }
        }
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
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (selected) intArrayOf(palette.selectedStart, palette.selectedEnd)
            else intArrayOf(palette.cardStart, palette.cardEnd)
        ).apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), if (selected) palette.accent else palette.border)
        }
        elevation = dp(2).toFloat()
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun button(value: String) = Button(this).apply {
        text = value
        textSize = 11.5f
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.buttonStart, palette.buttonEnd)
        ).apply {
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), palette.buttonStroke)
        }
        minHeight = dp(44)
        stateListAnimator = null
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
        }
    }

    override fun onDestroy() {
        loadRequestId++
        executor.shutdownNow()
        super.onDestroy()
    }
}
