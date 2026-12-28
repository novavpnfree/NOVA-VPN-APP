package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class VpnNetworkSettings(
    val ipv4Enabled: Boolean = true,
    val ipv6Enabled: Boolean = true
)

object NetworkSettingsStore {
    private const val PREFS = "nova_network_settings"

    fun load(context: Context): VpnNetworkSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return VpnNetworkSettings(
            ipv4Enabled = prefs.getBoolean("ipv4_enabled", true),
            ipv6Enabled = prefs.getBoolean("ipv6_enabled", true)
        )
    }

    fun save(context: Context, settings: VpnNetworkSettings) {
        require(settings.ipv4Enabled || settings.ipv6Enabled) {
            "IPv4 или IPv6 должен оставаться включённым"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("ipv4_enabled", settings.ipv4Enabled)
            .putBoolean("ipv6_enabled", settings.ipv6Enabled)
            .apply()
    }
}

object NetworkConfigTransformer {
    private const val IPV4_TUN_ADDRESS = "172.19.0.1/30"
    private const val IPV6_TUN_ADDRESS = "fdfe:dcba:9876::1/126"

    fun apply(config: String, settings: VpnNetworkSettings): String {
        require(settings.ipv4Enabled || settings.ipv6Enabled) {
            "IPv4 или IPv6 должен оставаться включённым"
        }
        val root = JSONObject(config)
        val inbounds = root.optJSONArray("inbounds") ?: return config
        var updated = false
        for (index in 0 until inbounds.length()) {
            val inbound = inbounds.optJSONObject(index) ?: continue
            if (inbound.optString("type") != "tun") continue
            val addresses = JSONArray()
            if (settings.ipv4Enabled) addresses.put(IPV4_TUN_ADDRESS)
            if (settings.ipv6Enabled) addresses.put(IPV6_TUN_ADDRESS)
            inbound.put("address", addresses)
            updated = true
        }
        return if (updated) root.toString() else config
    }
}
