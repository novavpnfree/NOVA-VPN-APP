package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress

data class ConnectionPreferences(
    val dnsServers: List<String> = listOf("77.88.8.8", "77.88.8.1"),
    val optimizeUnstableNetworks: Boolean = false,
    val preferIpv6: Boolean = false,
    val tlsFingerprintMasking: Boolean = false,
    val tlsFingerprint: String = "chrome"
)

object TlsFingerprintCatalog {
    val values = listOf(
        "chrome", "firefox", "edge", "safari", "360", "qq",
        "ios", "android", "random", "randomized"
    )

    private val titles = mapOf(
        "chrome" to "Chrome",
        "firefox" to "Firefox",
        "edge" to "Microsoft Edge",
        "safari" to "Safari",
        "360" to "360 Browser",
        "qq" to "QQ Browser",
        "ios" to "iOS",
        "android" to "Android",
        "random" to "Случайный профиль",
        "randomized" to "Случайный ClientHello"
    )

    fun normalize(value: String?): String =
        value?.lowercase()?.takeIf { it in values } ?: "chrome"

    fun title(value: String?): String = titles[normalize(value)] ?: "Chrome"
}

object ConnectionPreferencesStore {
    private const val PREFS = "nova_connection_preferences"
    private const val DEFAULT_DNS = "77.88.8.8\n77.88.8.1"

    fun load(context: Context): ConnectionPreferences {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dns = prefs.getString("dns_servers", DEFAULT_DNS).orEmpty()
            .split(Regex("[,;\\s]+"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .filter(::isIpAddress)
            .distinct()
            .take(2)
            .ifEmpty { listOf("77.88.8.8", "77.88.8.1") }
        return ConnectionPreferences(
            dnsServers = dns,
            optimizeUnstableNetworks = prefs.getBoolean("optimize_unstable", false),
            preferIpv6 = prefs.getBoolean("prefer_ipv6", false),
            tlsFingerprintMasking = prefs.getBoolean("tls_fingerprint_masking", false),
            tlsFingerprint = TlsFingerprintCatalog.normalize(prefs.getString("tls_fingerprint", "chrome"))
        )
    }

    fun save(context: Context, settings: ConnectionPreferences) {
        require(settings.dnsServers.isNotEmpty() && settings.dnsServers.size <= 2)
        require(settings.dnsServers.all(::isIpAddress))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("dns_servers", settings.dnsServers.joinToString("\n"))
            .putBoolean("optimize_unstable", settings.optimizeUnstableNetworks)
            .putBoolean("prefer_ipv6", settings.preferIpv6)
            .putBoolean("tls_fingerprint_masking", settings.tlsFingerprintMasking)
            .putString("tls_fingerprint", TlsFingerprintCatalog.normalize(settings.tlsFingerprint))
            .apply()
    }

    fun parseDnsInput(raw: String): List<String> {
        val values = raw.split(Regex("[,;\\s]+"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
        require(values.isNotEmpty()) { "Укажите хотя бы один DNS IP-адрес" }
        require(values.size <= 2) { "Можно указать не более двух DNS-серверов" }
        require(values.all(::isIpAddress)) { "DNS должен быть IPv4- или IPv6-адресом" }
        return values
    }

    private fun isIpAddress(value: String): Boolean {
        val ip = value.trim()
        if (ip.isEmpty() || ip.any { it.isWhitespace() } || ip.contains('/')) return false
        return if (ip.contains(':')) {
            runCatching { InetAddress.getByName(ip) }.getOrNull()?.address?.size == 16
        } else {
            val parts = ip.split('.')
            parts.size == 4 && parts.all { part ->
                val number = part.toIntOrNull()
                part.isNotEmpty() && part.length <= 3 &&
                    part.all(Char::isDigit) && number != null && number in 0..255
            }
        }
    }
}

object ConnectionPreferencesTransformer {
    fun apply(config: String, settings: ConnectionPreferences): String {
        val root = JSONObject(config)
        val dns = root.optJSONObject("dns") ?: JSONObject().also { root.put("dns", it) }
        val servers = JSONArray()
        settings.dnsServers.forEachIndexed { index, address ->
            servers.put(
                JSONObject()
                    .put("type", "udp")
                    .put("tag", if (index == 0) "dns-primary" else "dns-secondary")
                    .put("server", address)
                    .put("server_port", 53)
                    .put("detour", "proxy-out")
            )
        }
        dns.put("servers", servers)
        dns.put("final", "dns-primary")
        dns.put("strategy", if (settings.preferIpv6) "prefer_ipv6" else "prefer_ipv4")

        val outbounds = root.optJSONArray("outbounds") ?: JSONArray()
        for (index in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(index) ?: continue
            val type = outbound.optString("type")
            if (type in setOf("selector", "direct", "block", "dns")) continue

            if (settings.optimizeUnstableNetworks) {
                outbound.put("tcp_keep_alive", "45s")
                outbound.put("tcp_keep_alive_interval", "15s")
            }

            if (settings.tlsFingerprintMasking) {
                val tls = outbound.optJSONObject("tls") ?: continue
                if (!tls.optBoolean("enabled", false)) continue
                val utls = tls.optJSONObject("utls") ?: JSONObject()
                utls.put("enabled", true)
                utls.put("fingerprint", TlsFingerprintCatalog.normalize(settings.tlsFingerprint))
                tls.put("utls", utls)
            }
        }
        return root.toString()
    }
}
