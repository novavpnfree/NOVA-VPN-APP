package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stateText: TextView
    private lateinit var detailText: TextView
    private lateinit var nodesText: TextView
    private lateinit var serverText: TextView
    private lateinit var connectButton: FrameLayout
    private lateinit var connectButtonLabel: TextView
    private lateinit var refreshButton: Button
    private var busy = false

    companion object {
        private const val VPN_PERMISSION_REQUEST = 701
        private const val BG = 0xFF0B0715.toInt()
        private const val PANEL = 0xFF181128.toInt()
        private const val PURPLE = 0xFF8B5CF6.toInt()
        private const val WHITE = 0xFFF8F6FF.toInt()
        private const val MUTED = 0xFFB9B2CA.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildUi()
        SubscriptionRefreshScheduler.schedule(this)
        updateStatus()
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
            setPadding(dp(22), dp(24), dp(22), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(label("NOVA VPN", 31f, WHITE, true).apply {
            letterSpacing = 0.08f
        })
        root.addView(label("AUTO SELECT • SING-BOX", 11f, PURPLE, true).apply {
            letterSpacing = 0.13f
            setPadding(0, dp(4), 0, dp(22))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(PANEL, 22)
        }
        root.addView(card, marginParams(bottom = 16))
        card.addView(label("СОСТОЯНИЕ VPN", 11f, MUTED, true))
        stateText = label("Отключено", 25f, WHITE, true).apply {
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(stateText)
        detailText = label("Подписки ещё не проверены", 13f, MUTED)
        card.addView(detailText)
        serverText = label("Сервер: не выбран", 13f, WHITE)
        serverText.setPadding(0, dp(14), 0, 0)
        card.addView(serverText)

        connectButton = createConnectionOrb()
        root.addView(
            connectButton,
            LinearLayout.LayoutParams(dp(196), dp(196)).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(16)
            }
        )
        connectButton.setOnClickListener {
            if (VpnStatus.state.value == VpnConnectionState.CONNECTED) {
                AutoVlessVpnService.stop(this)
                setDetails("Отключаю VPN…")
            } else {
                requestVpnPermission()
            }
        }

        val disconnect = button("ОТКЛЮЧИТЬ", 0xFF30283F.toInt())
        root.addView(disconnect, marginParams(bottom = 18))
        disconnect.setOnClickListener {
            AutoVlessVpnService.stop(this)
            setDetails("Отключаю VPN…")
        }

        val stats = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(PANEL, 20)
        }
        root.addView(stats, marginParams(bottom = 14))
        stats.addView(label("ПОДПИСКИ", 11f, MUTED, true))
        nodesText = label("Загруженных узлов: 0", 18f, WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(2))
        }
        stats.addView(nodesText)
        stats.addView(label("${SubscriptionManager.sources.size} источников · обновление каждый час", 12f, MUTED))

        refreshButton = button("ОБНОВИТЬ ПОДПИСКИ", 0xFF302448.toInt())
        root.addView(refreshButton, marginParams(bottom = 10))
        refreshButton.setOnClickListener { refreshSubscriptions(showToast = true) }

        val nodesButton = button("СПИСОК СЕРВЕРОВ", 0xFF302448.toInt())
        root.addView(nodesButton, marginParams(bottom = 20))
        nodesButton.setOnClickListener { showServers() }

        val settingsButton = button("НАСТРОЙКИ СЕТИ И МАРШРУТИЗАЦИИ", 0xFF302448.toInt())
        root.addView(settingsButton, marginParams(bottom = 16))
        settingsButton.setOnClickListener {
            startActivity(Intent(this, NetworkSettingsActivity::class.java))
        }

        root.addView(label(
            "Автовыбор сначала сравнивает TCP-отклик серверов, затем проверяет реальный доступ в интернет через туннель. При двух неудачных проверках подряд приложение ищет замену.",
            12f, MUTED
        ))
        root.addView(label(
            "Подписки содержат адреса и параметры сторонних серверов. Используйте только источники, которым доверяете.",
            11f, MUTED
        ).apply { setPadding(0, dp(12), 0, 0) })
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
        setButtonsEnabled(false)
        setState("Подбираю сервер…")
        setDetails("Проверяю доступность подписочных узлов.")

        executor.execute {
            try {
                var candidates = ConnectionStore.loadSubscriptionCandidates(this)
                if (candidates.isEmpty()) {
                    val refresh = SubscriptionManager.refresh(this)
                    candidates = ConnectionStore.loadSubscriptionCandidates(this)
                    publish("Добавлено узлов: ${refresh.added}.")
                }
                val ranked = SubscriptionManager.rankCandidates(candidates.take(250))
                val ordered = if (ranked.isNotEmpty()) ranked else candidates.take(30)
                if (ordered.isEmpty()) {
                    publish("В подписках не найдено поддерживаемых конфигураций.")
                    finishBusy()
                    return@execute
                }

                var connected = false
                for ((index, candidate) in ordered.withIndex()) {
                    publish("Проверяю сервер ${index + 1}/${ordered.size}: ${candidate.name}")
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
                    } catch (e: Exception) {
                        continue
                    }
                    if (LibboxValidator.validate(config).isFailure) continue

                    AutoVlessVpnService.start(this, config, candidate.id)
                    if (!waitForVpnState(18_000L)) {
                        AutoVlessVpnService.stop(this)
                        Thread.sleep(1_200L)
                        continue
                    }

                    if (checkTunnelInternet()) {
                        connected = true
                        publish("Подключено: ${candidate.name}")
                        break
                    }

                    AutoVlessVpnService.stop(this)
                    Thread.sleep(1_800L)
                }

                if (!connected) {
                    publish("Не удалось подтвердить интернет через проверенные серверы. Попробуйте обновить подписки позже.")
                    AutoVlessVpnService.stop(this)
                }
            } catch (e: Exception) {
                publish("Ошибка: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                finishBusy()
            }
        }
    }

    private fun waitForVpnState(timeoutMs: Long): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            when (VpnStatus.state.value) {
                VpnConnectionState.CONNECTED -> return true
                VpnConnectionState.ERROR -> return false
                else -> Thread.sleep(350L)
            }
        }
        return VpnStatus.state.value == VpnConnectionState.CONNECTED
    }

    private fun checkTunnelInternet(): Boolean {
        val urls = listOf(
            "https://cp.cloudflare.com/generate_204",
            "https://connectivitycheck.gstatic.com/generate_204"
        )
        repeat(3) {
            for (endpoint in urls) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4500
                        readTimeout = 4500
                        instanceFollowRedirects = false
                        useCaches = false
                    }
                    if (connection.responseCode in 200..399) return true
                } catch (_: Exception) {
                } finally {
                    connection?.disconnect()
                }
            }
            Thread.sleep(900L)
        }
        return false
    }

    private fun refreshSubscriptions(showToast: Boolean) {
        if (busy) return
        busy = true
        setButtonsEnabled(false)
        setDetails("Загружаю все источники подписок…")
        executor.execute {
            try {
                val result = SubscriptionManager.refresh(this)
                publish("Обновлено источников: ${result.checkedSources}/8. Новых узлов: ${result.added}. Всего узлов: ${result.total}. Ошибки строк: ${result.errors}.")
                if (showToast) runOnUiThread {
                    android.widget.Toast.makeText(this, "Подписки обновлены: +${result.added}", android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                publish("Не удалось обновить подписки: ${e.message ?: "ошибка сети"}")
            } finally {
                finishBusy()
            }
        }
    }

    private fun showServers() {
        val nodes = ConnectionStore.loadSubscriptionCandidates(this)
        if (nodes.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Серверы")
                .setMessage("Список пуст. Нажмите «Обновить подписки».")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val rows = nodes.take(150).map { "${it.name}\n${it.source}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Подписочные серверы · ${nodes.size}")
            .setItems(rows) { _, which ->
                val chosen = nodes[which]
                setDetails("Выбран сервер: ${chosen.name}. Нажмите «Подключить автоматически», чтобы начать проверку.")
            }
            .setPositiveButton("Закрыть", null)
            .show()
    }

    private fun finishBusy() {
        busy = false
        runOnUiThread {
            setButtonsEnabled(true)
            updateStatus()
        }
    }

    private fun publish(message: String) {
        runOnUiThread {
            detailText.text = message
            updateStatus()
            nodesText.text = "Загруженных узлов: ${ConnectionStore.loadSubscriptionCandidates(this).size}"
        }
    }

    private fun setDetails(message: String) {
        detailText.text = message
    }

    private fun setState(message: String) {
        stateText.text = message
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        connectButton.isEnabled = enabled
        refreshButton.isEnabled = enabled
        connectButton.alpha = if (enabled) 1f else 0.6f
        refreshButton.alpha = if (enabled) 1f else 0.6f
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
                stateText.text = "Подключено"
                val id = VpnStatus.activeConnectionId.value
                val node = id?.let { ConnectionStore.find(this, it) }
                serverText.text = "Сервер: ${node?.name ?: "автоматический"}"
            }
            VpnConnectionState.CONNECTING -> stateText.text = "Подключаюсь…"
            VpnConnectionState.ERROR -> stateText.text = "Ошибка соединения"
            VpnConnectionState.DISCONNECTED -> {
                stateText.text = "Отключено"
                serverText.text = "Сервер: не выбран"
            }
        }
        connectButtonLabel.text = when (VpnStatus.state.value) {
            VpnConnectionState.CONNECTED -> "ОТКЛЮЧИТЬ"
            VpnConnectionState.CONNECTING -> "ПОДБОР…"
            VpnConnectionState.ERROR -> "ПОВТОРИТЬ"
            VpnConnectionState.DISCONNECTED -> "ПОДКЛЮЧИТЬ"
        }
        nodesText.text = "Загруженных узлов: ${ConnectionStore.loadSubscriptionCandidates(this).size}"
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

    private fun createConnectionOrb(): FrameLayout {
        val outer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF211638.toInt())
                setStroke(dp(2), 0xFFB59AFF.toInt())
            }
            elevation = dp(12).toFloat()
        }
        val inner = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFB18CFF.toInt(), 0xFF6D28D9.toInt(), 0xFF4C1D95.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xFFE6D9FF.toInt())
            }
        }
        connectButtonLabel = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 17f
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
            FrameLayout.LayoutParams(dp(164), dp(164), Gravity.CENTER)
        )
        return outer
    }

    private fun button(text: String, color: Int) =
        Button(this).apply {
            this.text = text
            textSize = 13f
            letterSpacing = 0.04f
            setTextColor(WHITE)
            background = rounded(color, 16)
            isAllCaps = false
            minHeight = dp(54)
            stateListAnimator = null
        }

    private fun rounded(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun marginParams(bottom: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(bottom) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        executor.shutdownNow()
        super.onDestroy()
    }
}
