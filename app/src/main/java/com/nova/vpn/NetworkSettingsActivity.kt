package com.nova.vpn

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class NetworkSettingsActivity : Activity() {
    private val bg = 0xFF0B0715.toInt()
    private val panel = 0xFF19122B.toInt()
    private val white = 0xFFF8F6FF.toInt()
    private val muted = 0xFFB9B2CA.toInt()
    private val purple = 0xFF8B5CF6.toInt()

    private lateinit var ipv4Switch: Switch
    private lateinit var ipv6Switch: Switch
    private lateinit var appsSwitch: Switch
    private lateinit var sitesSwitch: Switch
    private lateinit var appModeButton: Button
    private lateinit var siteModeButton: Button
    private lateinit var selectedAppsText: TextView
    private lateinit var domainsInput: EditText
    private lateinit var backgroundStatus: TextView

    private var appMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private var siteMode = RoutingMode.ONLY_SELECTED_VIA_VPN
    private val selectedPackages = mutableSetOf<String>()
    private var initialRouting = RoutingSettings()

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
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(text("НАСТРОЙКИ СЕТИ", 25f, white, true))
        root.addView(text("Маршрутизация и раздельное туннелирование", 13f, muted).apply {
            setPadding(0, dp(6), 0, dp(18))
        })

        val ipCard = card()
        root.addView(ipCard, margin(bottom = 14))
        ipCard.addView(text("IP-ПРОТОКОЛЫ", 11f, muted, true))
        ipv4Switch = switchRow("IPv4", network.ipv4Enabled)
        ipv6Switch = switchRow("IPv6", network.ipv6Enabled)
        ipCard.addView(ipv4Switch, margin(top = 10))
        ipCard.addView(ipv6Switch, margin(top = 4))
        ipCard.addView(text(
            "Отключённая версия IP не будет добавляться в VPN-туннель. Оставьте включённым хотя бы один протокол.",
            12f, muted
        ).apply { setPadding(0, dp(10), 0, 0) })

        val appCard = card()
        root.addView(appCard, margin(bottom = 14))
        appCard.addView(text("РАЗДЕЛЬНОЕ ТУННЕЛИРОВАНИЕ ПРИЛОЖЕНИЙ", 11f, muted, true))
        appsSwitch = switchRow("Включить правила для приложений", initialRouting.appEnabled)
        appCard.addView(appsSwitch, margin(top = 10))
        appModeButton = button(modeTitle(appMode))
        appCard.addView(appModeButton, margin(top = 8))
        appModeButton.setOnClickListener {
            chooseMode(appMode) {
                appMode = it
                appModeButton.text = modeTitle(it)
            }
        }
        selectedAppsText = text(
            selectedPackages.size.toString() + " приложений выбрано",
            13f, white
        ).apply { setPadding(0, dp(10), 0, dp(6)) }
        appCard.addView(selectedAppsText)
        val appsButton = button("ВЫБРАТЬ ПРИЛОЖЕНИЯ")
        appCard.addView(appsButton)
        appsButton.setOnClickListener { chooseApplications() }

        val siteCard = card()
        root.addView(siteCard, margin(bottom = 14))
        siteCard.addView(text("РАЗДЕЛЬНАЯ МАРШРУТИЗАЦИЯ ДОМЕНОВ", 11f, muted, true))
        sitesSwitch = switchRow("Включить правила для сайтов", initialRouting.siteEnabled)
        siteCard.addView(sitesSwitch, margin(top = 10))
        siteModeButton = button(modeTitle(siteMode))
        siteCard.addView(siteModeButton, margin(top = 8))
        siteModeButton.setOnClickListener {
            chooseMode(siteMode) {
                siteMode = it
                siteModeButton.text = modeTitle(it)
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
            background = rounded(0xFF241B39.toInt(), 14)
            backgroundTintList = ColorStateList.valueOf(0xFF65518B.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        siteCard.addView(domainsInput, margin(top = 10))

        val backgroundCard = card()
        root.addView(backgroundCard, margin(bottom = 16))
        backgroundCard.addView(text("ФОНОВАЯ РАБОТА", 11f, muted, true))
        backgroundStatus = text("", 14f, white).apply {
            setPadding(0, dp(9), 0, dp(9))
        }
        backgroundCard.addView(backgroundStatus)
        val backgroundButton = button("ЗАПРОСИТЬ РАБОТУ В ФОНЕ")
        backgroundCard.addView(backgroundButton)
        backgroundButton.setOnClickListener {
            BackgroundAccessHelper.requestBatteryExemption(this)
        }

        val saveButton = button("СОХРАНИТЬ НАСТРОЙКИ", purple)
        root.addView(saveButton, margin(top = 4))
        saveButton.setOnClickListener { saveSettings() }

        root.addView(text(
            "После изменения IPv4/IPv6 и правил маршрутизации переподключите VPN. Сам автовыбор серверов и список подписок от этих настроек не меняются.",
            12f, muted
        ).apply { setPadding(0, dp(12), 0, 0) })
        updateBackgroundStatus()
    }

    private fun saveSettings() {
        if (!ipv4Switch.isChecked && !ipv6Switch.isChecked) {
            Toast.makeText(this, "Включи IPv4 или IPv6", Toast.LENGTH_LONG).show()
            return
        }
        val domains = domainsInput.text.toString()
            .split(Regex("[,;\\s]+"))
            .map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("*.").removePrefix(".") }
            .filter { it.isNotBlank() && it.contains(".") }
            .toSet()

        NetworkSettingsStore.save(
            this,
            VpnNetworkSettings(ipv4Enabled = ipv4Switch.isChecked, ipv6Enabled = ipv6Switch.isChecked)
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
        Toast.makeText(this, "Настройки сохранены. Переподключи VPN для применения.", Toast.LENGTH_LONG).show()
        setResult(Activity.RESULT_OK)
        finish()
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
                onSelected(if (which == 0) RoutingMode.ONLY_SELECTED_VIA_VPN else RoutingMode.EXCLUDE_SELECTED_FROM_VPN)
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
            "Оптимизация батареи отключена для NOVA VPN — фоновая работа разрешена."
        } else {
            "Системное ограничение батареи активно. Разрешение может улучшить работу VPN в фоне."
        }
    }

    private fun switchRow(title: String, checked: Boolean) =
        Switch(this).apply {
            text = title
            textSize = 15f
            setTextColor(white)
            isChecked = checked
        }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(panel, 20)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun button(value: String, color: Int = 0xFF302448.toInt()) =
        Button(this).apply {
            text = value
            textSize = 12f
            isAllCaps = false
            setTextColor(white)
            background = rounded(color, 14)
            minHeight = dp(48)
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
}
