package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.Intent
import android.net.Uri
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class NetworkSettingsActivity : Activity() {
    private val palette: NovaPalette get() = NovaAppearance.palette(this)
    private val bg: Int get() = palette.background
    private val panel: Int get() = palette.panel
    private val panelLight: Int get() = palette.panelLight
    private val white: Int get() = palette.text
    private val muted: Int get() = palette.muted
    private val ice: Int get() = palette.accent
    private val bg = 0xFF0A0816.toInt()
    private val panel = 0xFF17132A.toInt()
    private val panelLight = 0xFF211A3A.toInt()
    private val white = 0xFFF4F0FF.toInt()
    private val muted = 0xFFA89EBB.toInt()
    private val ice = 0xFFB99BFF.toInt()
    private val HAPP_CHS_LINK = "happ://crypt5/fzvdrZMp9JgoiO9hAOQqC4PH10uKJC8MEQHAzceiVEid4gcSpXJf5GDUj+XBtCR1ulwbE0B8jmSlv9j2kla3fmkZgnTyN8uhIzsKV5F+utNHcLewF01iTTyCWyYHs8TwLgw47M23rqQ=dHHg8QJhwimT2FEgv3/tMe5Lq8iR81TuPWfA0kC5d+eT/z+Pvo9picKjf/CCuaJAY78ig74wJ1kWHdtLt5+7BU85deR1lug+DE18U4uvNYex7WnLGMwylAIBcljxRGRSFtuZfnQnh0Yp0hzRuvj2zJ6JcjjFQ8OEj1uYS6KNU4xrvLDNV71JSQTwUJQQisIqcD8Y1K6lrcTlNCadA3k78WyBP2lz7Pfb2TWnUNVp2/y7JBqVVqz2EgurDcucsxyFiOFQ25tqmwlkYZz6tQjxbyUPFRzBQcBlgWhCZ6s6Lfc/LJCovOOPLthiYLHVUlDWSWmG+MpgsImWHQmCjGLOTBkkBXa1UMR44UbbNHC1RvG6qx5LFqn2/6+renF9RCJVsUAyBs1nyKYzCNaNXbDr5MfszqpOz92TN9UlO+wWn5o6ev0LcptdHJ+y2Yvs9ryJsMXR9c93ZG+Rya4uh1wOiI91Xv2fsS0wlOzw2SpfcdNgdsTo/00CPa5IJtx8owCsX+faoSDPhx36LujFWUXPw6YF5HiD/pFu22XL8cvdJT0ymWV3GUoXoY7Mwh6IdLs6pjqVNFLsragYMfyA5zci0DcherCFJw9MWUjvfQQc7vdIopRIXm/dq1CxeQoUUfg4VrZkUMlqCj09mORGfLtq/r8h+Llxl583fwyvT49ofoo=ff"
    private val handler = Handler(Looper.getMainLooper())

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
    private lateinit var themeSummary: TextView
    private lateinit var excludedCountriesSummary: TextView

    private var appMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private var siteMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private val selectedPackages = mutableSetOf<String>()
    private var initialRouting = RoutingSettings()
    private var uiReady = false

    private val delayedDomainSave = Runnable {
        if (uiReady) persistSettings()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars()

        val network = NetworkSettingsStore.load(this)
        initialRouting = RoutingSettingsStore.load(this)
        appMode = initialRouting.appMode
        siteMode = initialRouting.siteMode
        selectedPackages += initialRouting.packages

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(text("НАСТРОЙКИ NOVA", 25f, white, true))
        root.addView(text("СЕТЬ И МАРШРУТИЗАЦИЯ", 10f, ice, true).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(5), 0, dp(20))
        })

        val appearanceCard = card()
        root.addView(appearanceCard, margin(bottom = 13))
        appearanceCard.addView(text("ТЕМА ПРИЛОЖЕНИЯ", 10f, ice, true))
        themeSummary = text(NovaAppearance.selected(this).title, 13f, white, true).apply {
            setPadding(0, dp(8), 0, dp(9))
        }
        appearanceCard.addView(themeSummary)
        val chooseThemeButton = button("ВЫБРАТЬ ТЕМУ")
        appearanceCard.addView(chooseThemeButton)
        chooseThemeButton.setOnClickListener { chooseTheme() }

        val killSwitchCard = card()
        root.addView(killSwitchCard, margin(bottom = 13))
        val killSwitchHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        killSwitchHeader.addView(
            text("NOVA KILL SWITCH", 15f, white, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        killSwitchToggle = Switch(this).apply {
            isChecked = KillSwitchManager.isEnabled(this@NetworkSettingsActivity)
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
                updateKillSwitchUi()
                if (enabled) {
                    Toast.makeText(this, "NOVA Kill Switch включён.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        updateKillSwitchUi()

        if (SubscriptionManager.loadMode(this) == SubscriptionMode.BLACKLIST) {
            val happCard = card()
            root.addView(happCard, margin(bottom = 13))
            happCard.addView(text("ЗАЩИЩЁННАЯ ПОДПИСКА · HAPP", 10f, ice, true))
            happCard.addView(text(
                "Ссылка crypt5 открывается в Happ. NOVA не расшифровывает эту защищённую подписку.",
                11f, muted
            ).apply { setPadding(0, dp(7), 0, dp(9)) })
            val openHappButton = button("ОТКРЫТЬ В HAPP")
            happCard.addView(openHappButton)
            openHappButton.setOnClickListener { openHappSubscription() }
        }



        val countryCard = card()
        root.addView(countryCard, margin(bottom = 13))
        countryCard.addView(text("ИСКЛЮЧЁННЫЕ СТРАНЫ", 10f, ice, true))
        excludedCountriesSummary = text("", 12f, white).apply {
            setPadding(0, dp(8), 0, dp(9))
        }
        countryCard.addView(excludedCountriesSummary)
        countryCard.addView(text(
            "Перед выбором узла NOVA определяет страну IP-адреса VPN-сервера. " +
                "Серверы из выбранных стран и адреса без подтверждённой геолокации не используются.",
            11f, muted
        ).apply { setPadding(0, 0, 0, dp(9)) })
        val chooseCountriesButton = button("ВЫБРАТЬ СТРАНЫ")
        countryCard.addView(chooseCountriesButton)
        chooseCountriesButton.setOnClickListener { chooseExcludedCountries() }
        updateExcludedCountriesSummary()

        val ipCard = card()
        root.addView(ipCard, margin(bottom = 13))
        ipCard.addView(text("IP-ПРОТОКОЛЫ", 10f, ice, true))
        ipv4Switch = switchRow("IPv4", network.ipv4Enabled)
        ipv6Switch = switchRow("IPv6", network.ipv6Enabled)
        ipCard.addView(ipv4Switch, margin(top = 9))
        ipCard.addView(ipv6Switch, margin(top = 3))
        ipCard.addView(text(
            "Отключённый протокол не будет направляться в VPN. Хотя бы один из двух должен оставаться включённым.",
            11f, muted
        ).apply { setPadding(0, dp(10), 0, 0) })

        val appCard = card()
        root.addView(appCard, margin(bottom = 13))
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
        root.addView(siteCard, margin(bottom = 13))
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
        root.addView(backgroundCard, margin(bottom = 13))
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

        root.addView(text(
            "Для применения новых правил переподключите VPN.",
            11f, muted
        ).apply { setPadding(0, dp(10), 0, 0) })

        attachAutoSave()
        uiReady = true
        updateBackgroundStatus()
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
            RoutingSettingsStore.save(
                this,
                RoutingSettings(
                    siteEnabled = sitesSwitch.isChecked,
                    siteMode = siteMode,
                    domains = domains,
                    appEnabled = appsSwitch.isChecked,
                    appMode = appMode,
                    packages = selectedPackages.toSet()
                )
            )
        }.onFailure {
            android.util.Log.e("NOVASettings", "Не удалось сохранить настройки", it)
        }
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

    private fun openHappSubscription() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(HAPP_CHS_LINK))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        if (intent.resolveActivity(packageManager) != null) {
            runCatching { startActivity(intent) }.onFailure {
                Toast.makeText(this, "Не удалось открыть ссылку в Happ.", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(
                this,
                "Для этой crypt5-ссылки требуется установленное приложение Happ.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun chooseTheme() {
        val themes = NovaTheme.values()
        val selectedIndex = themes.indexOf(NovaAppearance.selected(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Тема NOVA VPN")
            .setSingleChoiceItems(themes.map { it.title }.toTypedArray(), selectedIndex) { dialog, which ->
                val selected = themes[which]
                NovaAppearance.save(this, selected)
                themeSummary.text = selected.title
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun chooseExcludedCountries() {
        val options = ExcludedCountryStore.availableCountries()
        val selected = ExcludedCountryStore.load(this).toMutableSet()
        val checked = BooleanArray(options.size) { options[it].code in selected }
        AlertDialog.Builder(this)
            .setTitle("Исключить страны")
            .setMultiChoiceItems(options.map { it.title }.toTypedArray(), checked) { _, which, isChecked ->
                val code = options[which].code
                if (isChecked) selected.add(code) else selected.remove(code)
            }
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                ExcludedCountryStore.save(this, selected)
                updateExcludedCountriesSummary()
                Toast.makeText(
                    this,
                    "Список стран сохранён. Переподключите VPN для применения.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNeutralButton("СБРОСИТЬ") { _, _ ->
                ExcludedCountryStore.save(this, emptySet())
                updateExcludedCountriesSummary()
                Toast.makeText(this, "Исключение стран отключено.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun updateExcludedCountriesSummary() {
        if (!::excludedCountriesSummary.isInitialized) return
        val selected = ExcludedCountryStore.load(this)
        val names = ExcludedCountryStore.availableCountries()
            .filter { it.code in selected }
            .map { it.name }
        excludedCountriesSummary.text = when {
            names.isEmpty() -> "Не выбраны · фильтр выключен"
            names.size <= 3 -> names.joinToString(", ")
            else -> names.take(3).joinToString(", ") + " и ещё " + (names.size - 3)
        }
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
    }

    private fun chooseApplications() {
        val apps = InstalledAppsLoader.load(this)
        if (apps.isEmpty()) {
            Toast.makeText(this, "Не найдено приложений с иконкой запуска", Toast.LENGTH_LONG).show()
            return
        }
        val checked = BooleanArray(apps.size) { apps[it].packageName in selectedPackages }
        val names = apps.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Приложения для маршрутизации")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                val packageName = apps[which].packageName
                if (isChecked) selectedPackages.add(packageName) else selectedPackages.remove(packageName)
                selectedAppsText.text = "${selectedPackages.size} приложений выбрано"
                persistSettings()
            }
            .setPositiveButton("ГОТОВО", null)
            .show()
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
            setTextColor(white)
            isChecked = checked
        }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(panel)
            cornerRadius = dp(19).toFloat()
            setStroke(dp(1), palette.border)
        }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun button(value: String) =
        Button(this).apply {
            text = value
            textSize = 11f
            isAllCaps = false
            setTextColor(white)
            background = GradientDrawable().apply {
                setColor(panelLight)
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), palette.strongBorder)
            }
            minHeight = dp(46)
            stateListAnimator = null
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
            persistSettings()
        }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(delayedDomainSave)
        super.onDestroy()
    }
}
