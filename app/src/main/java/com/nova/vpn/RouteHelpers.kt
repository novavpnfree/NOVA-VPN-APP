package com.nova.vpn

import android.content.Context
import android.net.VpnService

object RoutingSettingsStore {
    private const val PREFS = "nova_routing"

    fun load(context: Context): RoutingSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return RoutingSettings(
            siteEnabled = prefs.getBoolean("site_enabled", false),
            siteMode = parseMode(prefs.getString("site_mode", null)),
            domains = prefs.getStringSet("domains", emptySet())?.toSet() ?: emptySet(),
            appEnabled = prefs.getBoolean("app_enabled", false),
            appMode = parseMode(prefs.getString("app_mode", null)),
            packages = prefs.getStringSet("packages", emptySet())?.toSet() ?: emptySet(),
            bypassRussianAppsEnabled = prefs.getBoolean("bypass_russian_apps_enabled", false),
            russianPackages = prefs.getStringSet("russian_packages", emptySet())?.toSet() ?: emptySet(),
            bypassBankingAppsEnabled = prefs.getBoolean("bypass_banking_apps_enabled", false),
            bankingPackages = prefs.getStringSet("banking_packages", emptySet())?.toSet() ?: emptySet(),
            excludedCountries = ExcludedCountryRoutingStore.load(context)
        )
    }

    fun save(context: Context, settings: RoutingSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("site_enabled", settings.siteEnabled)
            .putString("site_mode", settings.siteMode.name)
            .putStringSet("domains", settings.domains.toSet())
            .putBoolean("app_enabled", settings.appEnabled)
            .putString("app_mode", settings.appMode.name)
            .putStringSet("packages", settings.packages.toSet())
            .putBoolean("bypass_russian_apps_enabled", settings.bypassRussianAppsEnabled)
            .putStringSet("russian_packages", settings.russianPackages.toSet())
            .putBoolean("bypass_banking_apps_enabled", settings.bypassBankingAppsEnabled)
            .putStringSet("banking_packages", settings.bankingPackages.toSet())
            .apply()
        ExcludedCountryRoutingStore.save(context, settings.excludedCountries)
    }

    private fun parseMode(value: String?): RoutingMode =
        runCatching { RoutingMode.valueOf(value ?: "") }
            .getOrDefault(RoutingMode.ONLY_SELECTED_VIA_VPN)
}

/**
 * Keep every app in the TUN. sing-box applies package_name routes, so app rules
 * and domain rules can be combined without Android allow/disallow conflicts.
 */
object AppRoutingConfigurator {
    fun apply(context: Context, builder: VpnService.Builder, routing: RoutingSettings) = Unit
}
