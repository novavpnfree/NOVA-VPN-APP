package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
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
    private val bg = 0xFF080D19.toInt()
    private val panel = 0xFF111C2F.toInt()
    private val panelLight = 0xFF182741.toInt()
    private val white = 0xFFF3F7FF.toInt()
    private val muted = 0xFF9EACC2.toInt()
    private val ice = 0xFF9BC9F5.toInt()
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
    private lateinit var savedStatus: TextView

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
        window.statusBarColor = bg
        window.navigationBarColor = bg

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
        root.addView(text("❄  ЗИМНЯЯ СЕРИЯ  ·  СЕТЬ И МАРШРУТИЗАЦИЯ", 9f, ice, true).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(5), 0, dp(20))
        })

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
            backgroundTintList = ColorStateList.valueOf(0xFF344D6B.toInt())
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

        savedStatus = text(
            "Изменения сохраняются автоматически.",
            11f, ice, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        root.addView(savedStatus, margin(top = 2))

        root.addView(text(
            "Параметры сохраняются сразу после изменения. Новые правила применятся при следующем подключении или после переподключения VPN.",
            11f, muted
        ).apply { setPadding(0, dp(8), 0, 0) })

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
            savedStatus.text = "✓  Сохранено автоматически"
        }.onFailure {
            savedStatus.text = "Не удалось сохранить: ${it.message ?: "ошибка"}"
        }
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
            setStroke(dp(1), 0xFF263A55.toInt())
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
                setStroke(dp(1), 0xFF344D6B.toInt())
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
