package com.nova.vpn

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ServerLocationLookup {
    fun knownFromLabel(label: String): ServerGeoLocation? {
        val value = label.lowercase()
        val entries = listOf(
            Triple(listOf("netherlands", "nederland", "нидерланд", "амстердам", "🇳🇱", " nl "), ServerGeoLocation("Нидерланды", "NL", 52.1326, 5.2913)),
            Triple(listOf("germany", "deutschland", "германи", "германия", "франкфурт", "🇩🇪", " de "), ServerGeoLocation("Германия", "DE", 51.1657, 10.4515)),
            Triple(listOf("latvia", "латви", "латвия", "рига", "🇱🇻", " lv "), ServerGeoLocation("Латвия", "LV", 56.8796, 24.6032)),
            Triple(listOf("france", "франци", "франция", "париж", "🇫🇷", " fr "), ServerGeoLocation("Франция", "FR", 46.2276, 2.2137)),
            Triple(listOf("finland", "финлян", "финляндия", "хельсинки", "🇫🇮", " fi "), ServerGeoLocation("Финляндия", "FI", 61.9241, 25.7482)),
            Triple(listOf("sweden", "швеци", "швеция", "стокгольм", "🇸🇪", " se "), ServerGeoLocation("Швеция", "SE", 60.1282, 18.6435)),
            Triple(listOf("poland", "польш", "варшав", "🇵🇱", " pl "), ServerGeoLocation("Польша", "PL", 51.9194, 19.1451)),
            Triple(listOf("united kingdom", "great britain", "англи", "лондон", "🇬🇧", " gb "), ServerGeoLocation("Великобритания", "GB", 55.3781, -3.4360)),
            Triple(listOf("united states", "usa", "сша", "🇺🇸", " us "), ServerGeoLocation("США", "US", 39.8283, -98.5795)),
            Triple(listOf("russia", "росси", "россия", "москва", "🇷🇺", " ru "), ServerGeoLocation("Россия", "RU", 55.7558, 37.6173)),
            Triple(listOf("turkey", "турци", "турция", "🇹🇷", " tr "), ServerGeoLocation("Турция", "TR", 38.9637, 35.2433)),
            Triple(listOf("switzerland", "швейцар", "🇨🇭", " ch "), ServerGeoLocation("Швейцария", "CH", 46.8182, 8.2275)),
            Triple(listOf("japan", "япони", "токио", "🇯🇵", " jp "), ServerGeoLocation("Япония", "JP", 36.2048, 138.2529)),
            Triple(listOf("singapore", "сингапур", "🇸🇬", " sg "), ServerGeoLocation("Сингапур", "SG", 1.3521, 103.8198))
        )
        val padded = " $value "
        return entries.firstOrNull { entry ->
            entry.first.any { token -> padded.contains(token) }
        }?.third
    }

    fun lookup(context: Context, host: String): ServerGeoLocation? {
        val cleanHost = host.trim().removePrefix("[").removeSuffix("]")
        if (cleanHost.isBlank()) return null

        val prefs = context.getSharedPreferences("nova_server_geo", Context.MODE_PRIVATE)
        val cacheKey = "geo_" + cleanHost.hashCode().toUInt().toString(16)
        val cached = prefs.getString(cacheKey, null)
        if (!cached.isNullOrBlank()) {
            val cache = runCatching { JSONObject(cached) }.getOrNull()
            val savedAt = cache?.optLong("saved_at", 0L) ?: 0L
            if (System.currentTimeMillis() - savedAt < 7L * 24L * 60L * 60L * 1000L) {
                val cachedGeo = cache?.let(::parseResponse)
                if (cachedGeo != null) return cachedGeo
            }
        }

        val encoded = URLEncoder.encode(cleanHost, Charsets.UTF_8.name())
        val connection = (URL("https://ipwho.is/$encoded?fields=success,country,country_code,latitude,longitude")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4_000
            readTimeout = 4_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-VPN-Android/0.3.5")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            val result = parseResponse(json) ?: return null
            prefs.edit().putString(
                cacheKey,
                json.put("saved_at", System.currentTimeMillis()).toString()
            ).apply()
            return result
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun parseResponse(json: JSONObject): ServerGeoLocation? {
        if (!json.optBoolean("success", false)) return null
        val country = json.optString("country").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val code = json.optString("country_code").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val latitude = json.optDouble("latitude", Double.NaN)
        val longitude = json.optDouble("longitude", Double.NaN)
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        return ServerGeoLocation(country, code, latitude, longitude)
    }
}
