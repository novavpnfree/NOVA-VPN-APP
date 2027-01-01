package com.nova.vpn

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class NetworkSettingsActivity : Activity() {
    private val palette: NovaPalette get() = NovaAppearance.palette(this)
    private val bg: Int get() = palette.background
    private val panel: Int get() = palette.panel
    private val panelLight: Int get() = palette.panelLight
    private val white: Int get() = palette.text
    private val muted: Int get() = palette.muted
    private val ice: Int get() = palette.accent
    private val handler = Handler(Looper.getMainLooper())
    private val settingsWorker = Executors.newSingleThreadExecutor()
    private var detectRussianDefaults = false
    private var detectBankingDefaults = false
    private var settingsTabInitialized = false

    private lateinit var ipv4Switch: Switch
    private lateinit var ipv6Switch: Switch
    private lateinit var appsSwitch: Switch
    private lateinit var sitesSwitch: Switch
    private lateinit var appModeButton: Button
    private lateinit var siteModeButton: Button
    private lateinit var selectedAppsText: TextView
    private lateinit var domainsInput: EditText
    private lateinit var backgroundStatus: TextView
    private lateinit var killSwitchToggle: Switch
    private lateinit var killSwitchStatusText: TextView
    private var updatingKillSwitchUi = false
    private var killSwitchColorAnimator: ValueAnimator? = null
    private lateinit var themeSummary: TextView
    private lateinit var excludedCountriesButton: Button
    private val excludedCountries = linkedSetOf<String>()
    private lateinit var generalContent: LinearLayout
    private lateinit var connectionContent: LinearLayout
    private lateinit var settingsHeader: TextView
    private lateinit var settingsSubtitle: TextView
    private lateinit var connectionEntryButton: Button
    private lateinit var connectionBackButton: Button
    private lateinit var dnsInput: EditText
    private lateinit var optimizeUnstableSwitch: Switch
    private lateinit var preferIpv6Switch: Switch
    private lateinit var tlsMaskSwitch: Switch
    private lateinit var tlsFingerprintButton: Button
    private var tlsFingerprint = "chrome"
    private lateinit var russianBypassSwitch: Switch
    private lateinit var bankingBypassSwitch: Switch
    private lateinit var russianAppsSummary: TextView
    private lateinit var bankingAppsSummary: TextView
    private lateinit var subscriptionsSummary: TextView
    private val russianPackages = mutableSetOf<String>()
    private val bankingPackages = mutableSetOf<String>()
    private var updatingBypassUi = false

    private var appMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private var siteMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private val selectedPackages = mutableSetOf<String>()
    private var initialRouting = RoutingSettings()
    private var initialConnectionPreferences = ConnectionPreferences()
    private var uiReady = false

    private val delayedDomainSave = Runnable {
        if (uiReady) persistSettings()
    }
    private val delayedConnectionSave = Runnable {
        if (uiReady) persistSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars()

        val network = NetworkSettingsStore.load(this)
        excludedCountries += ExcludedCountryRoutingStore.load(this)
        initialRouting = RoutingSettingsStore.load(this).copy(excludedCountries = excludedCountries.toSet())
        initialConnectionPreferences = ConnectionPreferencesStore.load(this)
        tlsFingerprint = TlsFingerprintCatalog.normalize(initialConnectionPreferences.tlsFingerprint)
        appMode = initialRouting.appMode
        siteMode = initialRouting.siteMode
        selectedPackages += initialRouting.packages
        russianPackages += initialRouting.russianPackages
        bankingPackages += initialRouting.bankingPackages
        detectRussianDefaults = russianPackages.isEmpty()
        detectBankingDefaults = bankingPackages.isEmpty()

        val scroll = ScrollView(this).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(12))
        }
        scroll.addView(root)
        settingsHeader = text("НАСТРОЙКИ NOVA", 25f, white, true)
        root.addView(settingsHeader)
        settingsSubtitle = text("ПЕРСОНАЛИЗАЦИЯ И МАРШРУТИЗАЦИЯ", 10f, ice, true).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(5), 0, dp(16))
        }
        root.addView(settingsSubtitle)

        generalContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        connectionContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        root.addView(generalContent)
        root.addView(connectionContent)

        val appearanceCard = card()
        generalContent.addView(appearanceCard, margin(bottom = 13))
        appearanceCard.addView(text("ТЕМА ПРИЛОЖЕНИЯ", 10f, ice, true))
        themeSummary = text(NovaAppearance.selected(this).title, 13f, white, true).apply {
            setPadding(0, dp(8), 0, dp(9))
        }
        appearanceCard.addView(themeSummary)
        val chooseThemeButton = button("ВЫБРАТЬ ТЕМУ")
        appearanceCard.addView(chooseThemeButton)
        chooseThemeButton.setOnClickListener { chooseTheme() }

        val connectionEntryCard = card()
        generalContent.addView(connectionEntryCard, margin(bottom = 13))
        connectionEntryCard.addView(text("СОЕДИНЕНИЕ", 14f, white, true))
        connectionEntryCard.addView(text(
            "DNS, IP-протоколы, стабильность сети и TLS-параметры.",
            11f, muted
        ).apply { setPadding(0, dp(6), 0, dp(10)) })
        connectionEntryButton = button("ОТКРЫТЬ СОЕДИНЕНИЕ  ›")
        connectionEntryCard.addView(connectionEntryButton)
        connectionEntryButton.setOnClickListener { selectSettingsTab(connection = true) }

        val excludedCountriesCard = card()
        generalContent.addView(excludedCountriesCard, margin(bottom = 13))
        excludedCountriesCard.addView(text("ИСКЛЮЧЁННЫЕ СТРАНЫ", 10f, ice, true))
        excludedCountriesCard.addView(text(
            "Узлы с VPN-выходом в этих странах будут отклонены. Трафик к IP-адресам выбранных стран также пойдёт напрямую.",
            11f, muted
        ).apply { setPadding(0, dp(7), 0, dp(9)) })
        excludedCountriesButton = button("")
        excludedCountriesCard.addView(excludedCountriesButton)
        excludedCountriesButton.setOnClickListener { chooseExcludedCountries() }
        updateExcludedCountriesButton()

        connectionBackButton = button("‹  НАЗАД К НАСТРОЙКАМ")
        connectionContent.addView(connectionBackButton, margin(bottom = 12))
        connectionBackButton.setOnClickListener { selectSettingsTab(connection = false) }

        val connectionCard = card()
        connectionContent.addView(connectionCard, margin(bottom = 13))
        connectionCard.addView(text("СОЕДИНЕНИЕ", 10f, ice, true))
        connectionCard.addView(text(
            "СЕТЕВОЙ DNS · ПО УМОЛЧАНИЮ ЯНДЕКС",
            10f, white, true
        ).apply { setPadding(0, dp(11), 0, dp(6)) })
        dnsInput = EditText(this).apply {
            setText(initialConnectionPreferences.dnsServers.joinToString("\n"))
            hint = "77.88.8.8\n77.88.8.1"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            minLines = 2
            maxLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = rounded(panelLight, 13)
            backgroundTintList = ColorStateList.valueOf(palette.strongBorder)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        connectionCard.addView(dnsInput, margin(bottom = 8))
        val dnsPresetContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val dnsPresets = listOf(
            Triple("ЯНДЕКС", "77.88.8.8", "77.88.8.1"),
            Triple("GOOGLE", "8.8.8.8", "8.8.4.4"),
            Triple("CLOUDFLARE", "1.1.1.1", "1.0.0.1"),
            Triple("QUAD9", "9.9.9.9", "149.112.112.112"),
            Triple("ADGUARD", "94.140.14.14", "94.140.15.15"),
            Triple("OPENDNS", "208.67.222.222", "208.67.220.220")
        )
        dnsPresets.chunked(3).forEachIndexed { rowIndex, rowPresets ->
            val dnsPresetRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            rowPresets.forEachIndexed { index, preset ->
                val presetButton = button(preset.first).apply {
                    textSize = 8.2f
                    minHeight = dp(36)
                    minimumHeight = dp(36)
                    setPadding(dp(3), 0, dp(3), 0)
                    setOnClickListener {
                        dnsInput.setText(preset.second + "\n" + preset.third)
                        persistSettings()
                        Toast.makeText(this@NetworkSettingsActivity, "DNS: " + preset.first, Toast.LENGTH_SHORT).show()
                    }
                }
                dnsPresetRow.addView(presetButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    if (index > 0) marginStart = dp(5)
                })
            }
            dnsPresetContainer.addView(dnsPresetRow, LinearLayout.LayoutParams(-1, dp(38)).apply {
                if (rowIndex > 0) topMargin = dp(5)
            })
        }
        connectionCard.addView(dnsPresetContainer, margin(bottom = 9))
        optimizeUnstableSwitch = switchRow(
            "Оптимизация нестабильных сетей",
            initialConnectionPreferences.optimizeUnstableNetworks
        )
        preferIpv6Switch = switchRow(
            "Предпочитать IPv6",
            initialConnectionPreferences.preferIpv6
        )
        tlsMaskSwitch = switchRow(
            "Маскировка TLS · uTLS",
            initialConnectionPreferences.tlsFingerprintMasking
        )
        connectionCard.addView(optimizeUnstableSwitch, margin(top = 3))
        connectionCard.addView(preferIpv6Switch, margin(top = 3))
        connectionCard.addView(tlsMaskSwitch, margin(top = 3))
        tlsFingerprintButton = button("Отпечаток: " + TlsFingerprintCatalog.title(tlsFingerprint))
        connectionCard.addView(tlsFingerprintButton, margin(top = 6))
        tlsFingerprintButton.setOnClickListener { chooseTlsFingerprint() }
        connectionCard.addView(text(
            "Можно выбрать Chrome, Firefox, Edge, Safari, 360, QQ, iOS, Android или случайный профиль. " +
                "uTLS меняет только ClientHello для TLS-подключений и не является точной копией настоящего браузера.",
            10f, muted
        ).apply { setPadding(0, dp(8), 0, 0) })

        val killSwitchCard = card()
        generalContent.addView(killSwitchCard, margin(bottom = 13))
        val killSwitchHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        killSwitchHeader.addView(
            text("NOVA KILL SWITCH", 15f, white, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        killSwitchToggle = Switch(this).apply {
            val enabledNow = KillSwitchManager.isEnabled(this@NetworkSettingsActivity)
            isChecked = enabledNow
            NovaGlass.decorateSwitch(this, palette)
            NovaAnimations.attachSwitch(this, muted, palette.success)
        }
        killSwitchHeader.addView(killSwitchToggle)
        killSwitchCard.addView(killSwitchHeader)
        killSwitchStatusText = text("", 11f, ice, true).apply {
            setPadding(0, dp(7), 0, dp(4))
        }
        killSwitchCard.addView(killSwitchStatusText)
        killSwitchCard.addView(text(
            "При потере всех серверов NOVA удерживает VPN-туннель и блокирует исходящий трафик до восстановления соединения. Защита действует, пока Android не завершил VPN-службу.",
            11f, muted
        ))
        killSwitchToggle.setOnCheckedChangeListener { _, enabled ->
            if (updatingKillSwitchUi) return@setOnCheckedChangeListener
            val protectionActive = KillSwitchManager.isBlocking(this) ||
                VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
            if (!enabled && protectionActive) {
                updatingKillSwitchUi = true
                killSwitchToggle.isChecked = true
                updatingKillSwitchUi = false
                animateKillSwitchToggle(true)
                AlertDialog.Builder(this)
                    .setTitle("Выключить NOVA Kill Switch?")
                    .setMessage("Сейчас NOVA блокирует трафик. После выключения защита снимется и интернет сможет идти напрямую.")
                    .setPositiveButton("ВЫКЛЮЧИТЬ") { _, _ ->
                        KillSwitchManager.setEnabled(this, false)
                        AutoVlessVpnService.disableKillSwitch(this)
                        updateKillSwitchUi()
                    }
                    .setNegativeButton("ОСТАВИТЬ ВКЛЮЧЁННЫМ") { _, _ ->
                        updateKillSwitchUi()
                    }
                    .show()
            } else {
                KillSwitchManager.setEnabled(this, enabled)
                animateKillSwitchToggle(enabled)
                updateKillSwitchUi()
                if (enabled) {
                    Toast.makeText(this, "NOVA Kill Switch включён.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        updateKillSwitchUi()

        val ipCard = card()
        connectionContent.addView(ipCard, margin(bottom = 13))
        ipCard.addView(text("IP-ПРОТОКОЛЫ", 10f, ice, true))
        ipv4Switch = switchRow("IPv4", network.ipv4Enabled)
        ipv6Switch = switchRow("IPv6", network.ipv6Enabled)
        ipCard.addView(ipv4Switch, margin(top = 9))
        ipCard.addView(ipv6Switch, margin(top = 3))
        ipCard.addView(text(
            "Отключённый протокол не будет направляться в VPN. Хотя бы один из двух должен оставаться включённым.",
            11f, muted
        ).apply { setPadding(0, dp(10), 0, 0) })

        val russianCard = card()
        generalContent.addView(russianCard, margin(bottom = 13))
        russianCard.addView(text("ОБХОД РОССИЙСКИХ ПРИЛОЖЕНИЙ", 10f, ice, true))
        russianBypassSwitch = switchRow(
            "Направлять выбранные приложения напрямую",
            initialRouting.bypassRussianAppsEnabled
        )
        russianCard.addView(russianBypassSwitch, margin(top = 8))
        russianAppsSummary = text(
            if (detectRussianDefaults) "Ищу приложения в фоне…" else
                "Автоматически найдено: " + russianPackages.size + " установленных российских приложений",
            11f, muted
        ).apply { setPadding(0, dp(7), 0, 0) }
        russianCard.addView(russianAppsSummary)
        russianCard.addView(text(
            "При включении эти приложения идут напрямую, минуя VPN. Список определяется по названиям установленных приложений.",
            10f, muted
        ).apply { setPadding(0, dp(6), 0, 0) })

        val bankingCard = card()
        generalContent.addView(bankingCard, margin(bottom = 13))
        bankingCard.addView(text("ОБХОД БАНКОВСКИХ ПРИЛОЖЕНИЙ", 10f, ice, true))
        bankingBypassSwitch = switchRow(
            "Направлять выбранные приложения напрямую",
            initialRouting.bypassBankingAppsEnabled
        )
        bankingCard.addView(bankingBypassSwitch, margin(top = 8))
        bankingAppsSummary = text(
            if (detectBankingDefaults) "Ищу приложения в фоне…" else
                "Автоматически найдено: " + bankingPackages.size + " установленных банковских приложений",
            11f, muted
        ).apply { setPadding(0, dp(7), 0, 0) }
        bankingCard.addView(bankingAppsSummary)
        bankingCard.addView(text(
            "Банковские приложения и известные банковские сайты направляются напрямую, вне VPN.",
            10f, muted
        ).apply { setPadding(0, dp(6), 0, 0) })

        val appCard = card()
        generalContent.addView(appCard, margin(bottom = 13))
        appCard.addView(text("ПРИЛОЖЕНИЯ", 10f, ice, true))
        appsSwitch = switchRow("Включить правила для приложений", initialRouting.appEnabled)
        appCard.addView(appsSwitch, margin(top = 9))
        appModeButton = button(modeTitle(appMode))
        appCard.addView(appModeButton, margin(top = 8))
        appModeButton.setOnClickListener {
            chooseMode(appMode) {
                appMode = it
                appModeButton.text = modeTitle(it)
                persistSettings()
            }
        }
        selectedAppsText = text(
            "${selectedPackages.size} приложений выбрано",
            12f, white
        ).apply { setPadding(0, dp(10), 0, dp(7)) }
        appCard.addView(selectedAppsText)
        val appsButton = button("ВЫБРАТЬ ПРИЛОЖЕНИЯ")
        appCard.addView(appsButton)
        appsButton.setOnClickListener { chooseApplications() }

        val siteCard = card()
        generalContent.addView(siteCard, margin(bottom = 13))
        siteCard.addView(text("ДОМЕНЫ И САЙТЫ", 10f, ice, true))
        sitesSwitch = switchRow("Включить правила для сайтов", initialRouting.siteEnabled)
        siteCard.addView(sitesSwitch, margin(top = 9))
        siteModeButton = button(modeTitle(siteMode))
        siteCard.addView(siteModeButton, margin(top = 8))
        siteModeButton.setOnClickListener {
            chooseMode(siteMode) {
                siteMode = it
                siteModeButton.text = modeTitle(it)
                persistSettings()
            }
        }
        domainsInput = EditText(this).apply {
            setText(initialRouting.domains.sorted().joinToString("\n"))
            hint = "example.com\nvideo.example"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            minLines = 3
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = rounded(panelLight, 13)
            backgroundTintList = ColorStateList.valueOf(palette.strongBorder)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        siteCard.addView(domainsInput, margin(top = 10))

        val backgroundCard = card()
        generalContent.addView(backgroundCard, margin(bottom = 13))
        backgroundCard.addView(text("РАБОТА В ФОНОВОМ РЕЖИМЕ", 10f, ice, true))
        backgroundStatus = text("", 12f, muted).apply {
            setPadding(0, dp(9), 0, dp(9))
        }
        backgroundCard.addView(backgroundStatus)
        val backgroundButton = button("НАСТРОИТЬ РАБОТУ В ФОНЕ")
        backgroundCard.addView(backgroundButton)
        backgroundButton.setOnClickListener {
            BackgroundAccessHelper.requestBatteryExemption(this)
        }

        generalContent.addView(text(
            "Для применения новых правил переподключите VPN.",
            11f, muted
        ).apply { setPadding(0, dp(10), 0, 0) })

        val screen = FrameLayout(this).apply { setBackgroundColor(bg) }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(
            NovaBottomNavigation.create(this, NovaTab.SETTINGS),
            LinearLayout.LayoutParams(-1, dp(68))
        )
        screen.addView(shell, FrameLayout.LayoutParams(-1, -1))
        setContentView(screen)

        selectSettingsTab(connection = false)
        attachAutoSave()
        uiReady = true
        if ((initialRouting.bypassRussianAppsEnabled && initialRouting.russianPackages.isEmpty()) ||
            (initialRouting.bypassBankingAppsEnabled && initialRouting.bankingPackages.isEmpty())
        ) {
            persistSettings()
        }
        updateBackgroundStatus()
        updateBypassSummaries()
        loadAppPresetsAsync()
    }

    private fun selectSettingsTab(connection: Boolean) {
        if (!::generalContent.isInitialized || !::connectionContent.isInitialized) return
        val target = if (connection) connectionContent else generalContent
        val hidden = if (connection) generalContent else connectionContent

        if (!settingsTabInitialized) {
            target.visibility = View.VISIBLE
            target.alpha = 1f
            target.translationY = 0f
            hidden.visibility = View.GONE
            hidden.alpha = 1f
            hidden.translationY = 0f
            settingsTabInitialized = true
            settingsHeader.text = if (connection) "СОЕДИНЕНИЕ" else "НАСТРОЙКИ NOVA"
            settingsSubtitle.text = if (connection) {
                "DNS И ПАРАМЕТРЫ VPN-ТУННЕЛЯ"
            } else {
                "ПЕРСОНАЛИЗАЦИЯ И МАРШРУТИЗАЦИЯ"
            }
            return
        }

        hidden.animate().cancel()
        target.animate().cancel()
        hidden.animate()
            .alpha(0f)
            .translationY(dp(7).toFloat())
            .setDuration(75L)
            .withEndAction {
                hidden.visibility = View.GONE
                target.visibility = View.VISIBLE
                target.alpha = 0f
                target.translationY = dp(7).toFloat()
                target.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(160L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            }
            .start()

        if (::settingsHeader.isInitialized) {
            settingsHeader.text = if (connection) "СОЕДИНЕНИЕ" else "НАСТРОЙКИ NOVA"
        }
        if (::settingsSubtitle.isInitialized) {
            settingsSubtitle.text = if (connection) {
                "DNS И ПАРАМЕТРЫ VPN-ТУННЕЛЯ"
            } else {
                "ПЕРСОНАЛИЗАЦИЯ И МАРШРУТИЗАЦИЯ"
            }
        }
    }

    private fun loadAppPresetsAsync() {
        if (!detectRussianDefaults && !detectBankingDefaults) return
        settingsWorker.execute {
            val result = runCatching { RoutingPresetCatalog.detectDefaults(applicationContext) }
            runOnUiThread {
                if (isFinishing || isDestroyed || result.isFailure) return@runOnUiThread
                val (russian, banking) = result.getOrThrow()
                if (detectRussianDefaults && russianPackages.isEmpty()) russianPackages.addAll(russian)
                if (detectBankingDefaults && bankingPackages.isEmpty()) bankingPackages.addAll(banking)
                detectRussianDefaults = false
                detectBankingDefaults = false
                updateBypassSummaries()
                if (uiReady && (initialRouting.bypassRussianAppsEnabled || initialRouting.bypassBankingAppsEnabled)) {
                    persistSettings()
                }
            }
        }
    }

    private fun attachAutoSave() {
        ipv4Switch.setOnCheckedChangeListener { _, checked ->
            if (!uiReady) return@setOnCheckedChangeListener
            if (!checked && !ipv6Switch.isChecked) {
                ipv4Switch.isChecked = true
                Toast.makeText(this, "Оставь включённым IPv4 или IPv6", Toast.LENGTH_SHORT).show()
            } else {
                persistSettings()
            }
        }
        ipv6Switch.setOnCheckedChangeListener { _, checked ->
            if (!uiReady) return@setOnCheckedChangeListener
            if (!checked && preferIpv6Switch.isChecked) {
                preferIpv6Switch.isChecked = false
            }
            if (!checked && !ipv4Switch.isChecked) {
                ipv6Switch.isChecked = true
                Toast.makeText(this, "Оставь включённым IPv4 или IPv6", Toast.LENGTH_SHORT).show()
            } else {
                persistSettings()
            }
        }
        appsSwitch.setOnCheckedChangeListener { _, _ ->
            if (uiReady) persistSettings()
        }
        sitesSwitch.setOnCheckedChangeListener { _, _ ->
            if (uiReady) persistSettings()
        }
        optimizeUnstableSwitch.setOnCheckedChangeListener { _, _ ->
            if (uiReady) persistSettings()
        }
        preferIpv6Switch.setOnCheckedChangeListener { _, checked ->
            if (!uiReady) return@setOnCheckedChangeListener
            if (checked && !ipv6Switch.isChecked) ipv6Switch.isChecked = true
            persistSettings()
        }
        tlsMaskSwitch.setOnCheckedChangeListener { _, _ ->
            if (uiReady) persistSettings()
        }
        russianBypassSwitch.setOnCheckedChangeListener { _, _ ->
            if (!uiReady || updatingBypassUi) return@setOnCheckedChangeListener
            persistSettings()
            updateBypassSummaries()
        }
        bankingBypassSwitch.setOnCheckedChangeListener { _, _ ->
            if (!uiReady || updatingBypassUi) return@setOnCheckedChangeListener
            persistSettings()
            updateBypassSummaries()
        }
        dnsInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!uiReady) return
                handler.removeCallbacks(delayedConnectionSave)
                handler.postDelayed(delayedConnectionSave, 450L)
            }
        })
        domainsInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!uiReady) return
                handler.removeCallbacks(delayedDomainSave)
                handler.postDelayed(delayedDomainSave, 400L)
            }
        })
    }

    private fun persistSettings() {
        if (!uiReady) return
        if (!ipv4Switch.isChecked && !ipv6Switch.isChecked) return

        val domains = domainsInput.text.toString()
            .split(Regex("[,;\\s]+"))
            .map {
                it.trim().lowercase()
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .removePrefix("*.")
                    .removePrefix(".")
            }
            .filter { it.isNotBlank() && it.contains(".") && !it.contains("/") }
            .toSet()

        runCatching {
            NetworkSettingsStore.save(
                this,
                VpnNetworkSettings(
                    ipv4Enabled = ipv4Switch.isChecked,
                    ipv6Enabled = ipv6Switch.isChecked
                )
            )
        }.onFailure {
            android.util.Log.e("NOVASettings", "Не удалось сохранить IP-протоколы", it)
        }

        runCatching {
            val dnsServers = ConnectionPreferencesStore.parseDnsInput(dnsInput.text.toString())
            ConnectionPreferencesStore.save(
                this,
                ConnectionPreferences(
                    dnsServers = dnsServers,
                    optimizeUnstableNetworks = optimizeUnstableSwitch.isChecked,
                    preferIpv6 = preferIpv6Switch.isChecked,
                    tlsFingerprintMasking = tlsMaskSwitch.isChecked,
                    tlsFingerprint = TlsFingerprintCatalog.normalize(tlsFingerprint)
                )
            )
        }.onFailure {
            Toast.makeText(this, it.message ?: "Проверьте DNS-адреса", Toast.LENGTH_SHORT).show()
            android.util.Log.e("NOVASettings", "Не удалось сохранить DNS и параметры соединения", it)
        }

        runCatching {
            RoutingSettingsStore.save(
                this,
                RoutingSettings(
                    siteEnabled = sitesSwitch.isChecked,
                    siteMode = siteMode,
                    domains = domains,
                    appEnabled = appsSwitch.isChecked,
                    appMode = appMode,
                    packages = selectedPackages.toSet(),
                    bypassRussianAppsEnabled = russianBypassSwitch.isChecked,
                    russianPackages = russianPackages.toSet(),
                    bypassBankingAppsEnabled = bankingBypassSwitch.isChecked,
                    bankingPackages = bankingPackages.toSet(),
                    excludedCountries = excludedCountries.toSet()
                )
            )
            ExcludedCountryRoutingStore.save(this, excludedCountries)
        }.onFailure {
            android.util.Log.e("NOVASettings", "Не удалось сохранить маршрутизацию", it)
        }
    }

    private fun killSwitchTrackTint(color: Int): Int =
        Color.argb(125, Color.red(color), Color.green(color), Color.blue(color))

    private fun animateKillSwitchToggle(enabled: Boolean) {
        if (!::killSwitchToggle.isInitialized) return

        killSwitchColorAnimator?.cancel()
        val from = if (enabled) muted else palette.success
        val to = if (enabled) palette.success else muted
        killSwitchColorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                val color = ArgbEvaluator().evaluate(fraction, from, to) as Int
                killSwitchToggle.thumbTintList = ColorStateList.valueOf(color)
                killSwitchToggle.trackTintList = ColorStateList.valueOf(killSwitchTrackTint(color))
            }
            start()
        }

        killSwitchToggle.animate().cancel()
        killSwitchToggle.alpha = 0.88f
        killSwitchToggle.animate().alpha(1f).setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun updateKillSwitchUi() {
        if (!::killSwitchStatusText.isInitialized || !::killSwitchToggle.isInitialized) return
        val enabled = KillSwitchManager.isEnabled(this)
        val blocking = KillSwitchManager.isBlocking(this) &&
            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE
        if (killSwitchToggle.isChecked != enabled) {
            updatingKillSwitchUi = true
            killSwitchToggle.isChecked = enabled
            updatingKillSwitchUi = false
            animateKillSwitchToggle(enabled)
        }
        killSwitchStatusText.text = when {
            blocking -> "АКТИВЕН · трафик заблокирован"
            enabled && VpnStatus.state.value == VpnConnectionState.CONNECTED ->
                "ВКЛЮЧЁН · защита вооружена"
            enabled -> "ВКЛЮЧЁН · сработает при потере сервера"
            else -> "ВЫКЛЮЧЕН"
        }
        killSwitchStatusText.setTextColor(if (blocking) palette.warning else if (enabled) ice else muted)
    }

    private fun chooseTlsFingerprint() {
        val dialog = Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(palette.panelLight, palette.panel)
            ).apply {
                cornerRadius = dp(27).toFloat()
                setStroke(dp(1), palette.border)
            }
        }
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(0x667F8292)
                cornerRadius = dp(3).toFloat()
            }
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(38), dp(5)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(15)
        })
        root.addView(text("TLS CLIENTHELLO", 18f, white, true))
        root.addView(text(
            "Выбери профиль отпечатка. Он применяется только к TLS-подключениям.",
            11f, muted
        ).apply { setPadding(0, dp(5), 0, dp(11)) })

        val descriptions = mapOf(
            "chrome" to "Chrome · desktop",
            "firefox" to "Firefox · desktop",
            "edge" to "Microsoft Edge",
            "safari" to "Safari · Apple",
            "360" to "360 Browser",
            "qq" to "QQ Browser",
            "ios" to "iOS · mobile",
            "android" to "Android · mobile",
            "random" to "Выбрать один из профилей случайно",
            "randomized" to "Случайный ClientHello"
        )
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val selectedProfile = TlsFingerprintCatalog.normalize(tlsFingerprint)
        TlsFingerprintCatalog.values.forEach { value ->
            val selected = value == selectedProfile
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = GradientDrawable().apply {
                    setColor(if (selected) palette.panelLight else 0x00000000)
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(1), if (selected) palette.accent else palette.border)
                }
                isClickable = true
                isFocusable = true
            }
            val icon = TextView(this).apply {
                text = if (selected) "✓" else "○"
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(if (selected) palette.accent else muted)
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(28), dp(30)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            labels.addView(text(TlsFingerprintCatalog.title(value), 13f, white, true))
            labels.addView(text(descriptions[value] ?: "TLS-профиль", 10f, muted)
                .apply { setPadding(0, dp(3), 0, 0) })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(8)
            })
            options.addView(row, LinearLayout.LayoutParams(-1, dp(52)).apply {
                bottomMargin = dp(5)
            })
            row.setOnClickListener {
                tlsFingerprint = value
                tlsFingerprintButton.text = "Отпечаток: " + TlsFingerprintCatalog.title(value)
                persistSettings()
                dialog.dismiss()
            }
        }
        scroll.addView(options)
        root.addView(scroll, LinearLayout.LayoutParams(-1, dp(360)))
        val close = button("ГОТОВО")
        root.addView(close, LinearLayout.LayoutParams(-1, dp(42)).apply {
            topMargin = dp(8)
        })
        close.setOnClickListener { dialog.dismiss() }

        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.window?.setDimAmount(0.58f)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    private fun chooseTheme() {
        val dialog = Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(20))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(palette.panelLight, palette.panel)
            ).apply {
                cornerRadius = dp(27).toFloat()
                setStroke(dp(1), palette.border)
            }
        }
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(0x667F8292)
                cornerRadius = dp(3).toFloat()
            }
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(38), dp(5)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(15)
        })
        root.addView(text("ТЕМА NOVA VPN", 18f, white, true))
        root.addView(text(
            "Выбери оформление приложения",
            12f, muted
        ).apply { setPadding(0, dp(5), 0, dp(13)) })

        val selectedTheme = NovaAppearance.selected(this)
        NovaTheme.values().forEach { theme ->
            val selected = theme == selectedTheme
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(9), dp(13), dp(9))
                background = GradientDrawable().apply {
                    setColor(if (selected) palette.panelLight else 0x00000000)
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(1), if (selected) palette.accent else palette.border)
                }
                isClickable = true
                isFocusable = true
            }
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(themeSurfacePreview(theme))
                    setStroke(dp(1), if (theme == NovaTheme.LIGHT) 0x66505268 else 0x66FFFFFF)
                }
            }
            row.addView(swatch, LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                marginEnd = dp(12)
            })
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            labels.addView(text(theme.title, 14f, white, true).apply {
                maxLines = 1
                includeFontPadding = false
            })
            labels.addView(text(
                when (theme) {
                    NovaTheme.PURPLE -> "Фирменный фиолетовый"
                    NovaTheme.DARK -> "Глубокий чёрный AMOLED"
                    NovaTheme.LIGHT -> "Светлая палитра"
                    NovaTheme.OCEAN -> "Холодный синий"
                    NovaTheme.EMERALD -> "Изумрудный зелёный"
                    NovaTheme.ROSE -> "Мягкий розовый"
                },
                10.5f, muted
            ).apply {
                maxLines = 1
                includeFontPadding = false
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(text(if (selected) "✓" else "›", 18f, if (selected) palette.accent else muted, true))
            root.addView(row, LinearLayout.LayoutParams(-1, dp(58)).apply {
                bottomMargin = dp(6)
            })
            row.setOnClickListener {
                NovaAppearance.save(this, theme)
                themeSummary.text = theme.title
                dialog.dismiss()
                recreate()
            }
        }
        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.window?.setDimAmount(0.56f)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    private fun themeSurfacePreview(theme: NovaTheme): Int = when (theme) {
        NovaTheme.PURPLE -> 0xFF09080F.toInt()
        NovaTheme.DARK -> 0xFF060A0F.toInt()
        NovaTheme.LIGHT -> 0xFFF2F4FA.toInt()
        NovaTheme.OCEAN -> 0xFF06131D.toInt()
        NovaTheme.EMERALD -> 0xFF06120E.toInt()
        NovaTheme.ROSE -> 0xFF12070D.toInt()
    }

    private fun themeAccent(theme: NovaTheme): Int = when (theme) {
        NovaTheme.PURPLE -> 0xFFB9A1FF.toInt()
        NovaTheme.DARK -> 0xFF70D6F5.toInt()
        NovaTheme.LIGHT -> 0xFF6552B8.toInt()
        NovaTheme.OCEAN -> 0xFF62C8F4.toInt()
        NovaTheme.EMERALD -> 0xFF7DE0B1.toInt()
        NovaTheme.ROSE -> 0xFFF0A0C4.toInt()
    }

    private fun updateExcludedCountriesButton() {
        if (!::excludedCountriesButton.isInitialized) return
        excludedCountriesButton.text = if (excludedCountries.isEmpty()) {
            "ВЫБРАТЬ СТРАНЫ"
        } else {
            ExcludedCountryCatalog.countries
                .filter { it.code in excludedCountries }
                .take(4)
                .joinToString(" ") { it.flag } +
                (if (excludedCountries.size > 4) " +${excludedCountries.size - 4}" else "") +
                " · ИЗМЕНИТЬ"
        }
    }

    private fun chooseExcludedCountries() {
        val dialog = Dialog(this)
        val selected = excludedCountries.toMutableSet()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(palette.panelLight, palette.panel)
            ).apply {
                cornerRadius = dp(27).toFloat()
                setStroke(dp(1), palette.border)
            }
        }
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(0x667F8292)
                cornerRadius = dp(3).toFloat()
            }
        }
        root.addView(handle, LinearLayout.LayoutParams(dp(38), dp(5)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(15)
        })
        root.addView(text("ИСКЛЮЧЁННЫЕ СТРАНЫ", 18f, white, true))
        root.addView(text(
            "NOVA не выберет VPN-выход из отмеченной страны. Также трафик к её IP-адресам пойдёт напрямую. Страна выхода проверяется после запуска туннеля.",
            11f, muted
        ).apply { setPadding(0, dp(5), 0, dp(12)) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ExcludedCountryCatalog.countries.forEach { country ->
            val check = CheckBox(this).apply {
                text = "${country.flag}  ${country.title}"
                textSize = 14f
                setTextColor(white)
                isChecked = country.code in selected
                buttonTintList = ColorStateList.valueOf(if (isChecked) palette.success else muted)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(country.code) else selected.remove(country.code)
                    buttonTintList = ColorStateList.valueOf(if (checked) palette.success else muted)
                }
            }
            list.addView(check, LinearLayout.LayoutParams(-1, dp(46)))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val cancelButton = button("ОТМЕНА")
        val saveButton = button("СОХРАНИТЬ")
        actions.addView(cancelButton, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
            marginEnd = dp(5)
        })
        actions.addView(saveButton, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
            marginStart = dp(5)
        })
        root.addView(actions)
        cancelButton.setOnClickListener { dialog.dismiss() }
        saveButton.setOnClickListener {
            excludedCountries.clear()
            excludedCountries.addAll(selected)
            ExcludedCountryRoutingStore.save(this, excludedCountries)
            persistSettings()
            updateExcludedCountriesButton()
            dialog.dismiss()
            Toast.makeText(
                this,
                if (excludedCountries.isEmpty()) "Исключения стран очищены. Переподключение применит изменения."
                else "Стран исключено из VPN: ${excludedCountries.size}. Переподключи VPN для применения.",
                Toast.LENGTH_LONG
            ).show()
        }
        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            minOf((resources.displayMetrics.heightPixels * 0.82f).toInt(), dp(680))
        )
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.window?.setDimAmount(0.56f)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    private fun applySystemBars() {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val flags = if (palette.lightSystemBars) {
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                } else 0
        } else 0
        window.decorView.systemUiVisibility = flags
        NovaSystemUi.apply(this)
    }

    private fun choosePackageSet(
        title: String,
        current: Set<String>,
        onSaved: (Set<String>) -> Unit
    ) {
        val apps = InstalledAppsLoader.load(this)
        if (apps.isEmpty()) {
            Toast.makeText(this, "Не найдены приложения с иконкой запуска", Toast.LENGTH_LONG).show()
            return
        }
        val selected = current.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].packageName in selected }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                val packageName = apps[which].packageName
                if (isChecked) selected.add(packageName) else selected.remove(packageName)
            }
            .setPositiveButton("СОХРАНИТЬ") { _, _ -> onSaved(selected.toSet()) }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun updateBypassSummaries() {
        if (::russianAppsSummary.isInitialized) {
            russianAppsSummary.text = russianPackages.size.toString() + " приложений выбрано"
        }
        if (::bankingAppsSummary.isInitialized) {
            bankingAppsSummary.text = bankingPackages.size.toString() + " приложений выбрано"
        }
    }

    private fun addUserSubscription() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val nameInput = EditText(this).apply {
            hint = "Название (например, Мой сервер)"
            setTextColor(white)
            setHintTextColor(muted)
            isSingleLine = true
        }
        val urlInput = EditText(this).apply {
            hint = "https://example.com/sub"
            setTextColor(white)
            setHintTextColor(muted)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        val modeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val blacklistRadio = RadioButton(this).apply {
            id = View.generateViewId()
            text = "ЧС"
            setTextColor(white)
            isChecked = SubscriptionManager.loadMode(this@NetworkSettingsActivity) == SubscriptionMode.BLACKLIST
        }
        val whitelistRadio = RadioButton(this).apply {
            id = View.generateViewId()
            text = "БС"
            setTextColor(white)
            isChecked = !blacklistRadio.isChecked
        }
        modeGroup.addView(blacklistRadio)
        modeGroup.addView(whitelistRadio)
        box.addView(nameInput)
        box.addView(urlInput)
        box.addView(text("Добавить в режим:", 11f, muted).apply { setPadding(0, dp(7), 0, 0) })
        box.addView(modeGroup)
        AlertDialog.Builder(this)
            .setTitle("Новая подписка")
            .setView(box)
            .setPositiveButton("ДОБАВИТЬ") { _, _ ->
                val mode = if (whitelistRadio.isChecked) SubscriptionMode.WHITELIST else SubscriptionMode.BLACKLIST
                runCatching {
                    UserSubscriptionStore.add(
                        this,
                        nameInput.text.toString(),
                        urlInput.text.toString(),
                        mode
                    )
                }.onSuccess { added ->
                    updateSubscriptionSummary()
                    Toast.makeText(
                        this,
                        if (added) "Подписка добавлена. Нажми «Обновить» на главной."
                        else "Такая ссылка уже добавлена в этот режим.",
                        Toast.LENGTH_LONG
                    ).show()
                }.onFailure {
                    Toast.makeText(this, it.message ?: "Проверьте HTTPS-ссылку", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun manageUserSubscriptions() {
        val sources = UserSubscriptionStore.load(this)
        if (sources.isEmpty()) {
            Toast.makeText(this, "Пользовательские подписки ещё не добавлены.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = sources.map {
            it.name + "\n" + it.mode.shortTitle + " · " + it.url
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Мои подписки · удаление")
            .setItems(labels) { _, which ->
                val source = sources[which]
                AlertDialog.Builder(this)
                    .setTitle("Удалить подписку?")
                    .setMessage(source.name)
                    .setPositiveButton("УДАЛИТЬ") { _, _ ->
                        UserSubscriptionStore.remove(this, source.name)
                        updateSubscriptionSummary()
                        Toast.makeText(this, "Подписка удалена.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("ОТМЕНА", null)
                    .show()
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun updateSubscriptionSummary() {
        if (!::subscriptionsSummary.isInitialized) return
        val sources = UserSubscriptionStore.load(this)
        val blacklist = sources.count { it.mode == SubscriptionMode.BLACKLIST }
        val whitelist = sources.count { it.mode == SubscriptionMode.WHITELIST }
        subscriptionsSummary.text =
            "Всего: " + sources.size + " · ЧС: " + blacklist + " · БС: " + whitelist
    }

    private fun chooseApplications() {
        AppPickerDialog.show(this, selectedPackages) { saved ->
            selectedPackages.clear()
            selectedPackages.addAll(saved)
            selectedAppsText.text = "${selectedPackages.size} приложений выбрано"
            persistSettings()
        }
    }

    private fun chooseMode(current: RoutingMode, onSelected: (RoutingMode) -> Unit) {
        val choices = arrayOf(
            "Только выбранные через VPN",
            "Выбранные напрямую, остальные через VPN"
        )
        val currentIndex = if (current == RoutingMode.ONLY_SELECTED_VIA_VPN) 0 else 1
        AlertDialog.Builder(this)
            .setTitle("Режим маршрутизации")
            .setSingleChoiceItems(choices, currentIndex) { dialog, which ->
                onSelected(
                    if (which == 0) RoutingMode.ONLY_SELECTED_VIA_VPN
                    else RoutingMode.EXCLUDE_SELECTED_FROM_VPN
                )
                dialog.dismiss()
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun modeTitle(mode: RoutingMode): String =
        if (mode == RoutingMode.ONLY_SELECTED_VIA_VPN) {
            "Только выбранные через VPN"
        } else {
            "Выбранные напрямую, остальные через VPN"
        }

    private fun updateBackgroundStatus() {
        backgroundStatus.text = if (BackgroundAccessHelper.isBatteryExemptionGranted(this)) {
            "Ограничение оптимизации батареи для NOVA VPN отключено."
        } else {
            "Системное ограничение батареи активно. Разрешение может улучшить стабильность работы в фоне."
        }
    }

    private fun switchRow(title: String, checked: Boolean) =
        Switch(this).apply {
            text = title
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(white)
            isChecked = checked
            NovaGlass.decorateSwitch(this, palette)
            NovaAnimations.attachSwitch(this, muted, palette.success)
        }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = NovaGlass.panel(this@NetworkSettingsActivity, palette, 19f, panel)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = true
        }

    private fun button(value: String) =
        Button(this).apply {
            text = value
            textSize = 11f
            isAllCaps = false
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.015f
            backgroundTintList = null
            backgroundTintMode = null
            background = NovaGlass.button(this@NetworkSettingsActivity, palette, 13f)
            foreground = NovaGlass.rippleMask(this@NetworkSettingsActivity, palette, 13f)
            minHeight = dp(46)
            stateListAnimator = null
            NovaAnimations.attachPress(this)
        }

    private fun rounded(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun margin(bottom: Int = 0, top: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(bottom)
            topMargin = dp(top)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        applySystemBars()
        updateKillSwitchUi()
        updateBackgroundStatus()
    }

    override fun onPause() {
        if (uiReady) {
            handler.removeCallbacks(delayedDomainSave)
            handler.removeCallbacks(delayedConnectionSave)
            persistSettings()
        }
        super.onPause()
    }

    override fun onDestroy() {
        settingsWorker.shutdownNow()
        killSwitchColorAnimator?.cancel()
        killSwitchColorAnimator = null
        if (::killSwitchToggle.isInitialized) killSwitchToggle.animate().cancel()
        handler.removeCallbacks(delayedDomainSave)
        handler.removeCallbacks(delayedConnectionSave)
        super.onDestroy()
    }
}
