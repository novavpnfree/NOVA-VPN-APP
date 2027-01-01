package com.nova.vpn

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ServerLocationLookup {
    fun cachedUserLocation(context: Context): ServerGeoLocation? {
        val raw = context.getSharedPreferences("nova_server_geo", Context.MODE_PRIVATE)
            .getString("user_location", null) ?: return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val savedAt = json.optLong("saved_at", 0L)
        if (System.currentTimeMillis() - savedAt > 30L * 24L * 60L * 60L * 1000L) return null
        return parseResponse(json, includeCity = true)
    }


    /**
     * Resolve the public VPN egress using NOVA's local SOCKS inbound.
     * Never use the device's direct route for this country verification.
     */
    fun lookupVpnExit(
        context: Context,
        forceRefresh: Boolean = true
    ): ServerGeoLocation? {
        if (VpnStatus.state.value != VpnConnectionState.VERIFYING &&
            VpnStatus.state.value != VpnConnectionState.CONNECTED
        ) return null

        val proxy = java.net.Proxy(
            java.net.Proxy.Type.SOCKS,
            java.net.InetSocketAddress("127.0.0.1", 20809)
        )
        val connection = (URL(
            "https://ipwho.is/?fields=success,country,country_code,city,latitude,longitude"
        ).openConnection(proxy) as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = if (forceRefresh) 5_000 else 3_500
            readTimeout = if (forceRefresh) 5_000 else 3_500
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", "${context.applicationContext.packageName}/NOVA-VPN")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            return parseResponse(json, includeCity = true)
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    fun lookupUser(context: Context, forceRefresh: Boolean = false): ServerGeoLocation? {
        if (!forceRefresh) cachedUserLocation(context)?.let { return it }
        val connection = (URL(
            "https://ipwho.is/?fields=success,country,country_code,city,latitude,longitude"
        ).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-VPN-Android/0.3.9")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val result = parseResponse(json, includeCity = true) ?: return null
            context.getSharedPreferences("nova_server_geo", Context.MODE_PRIVATE)
                .edit()
                .putString("user_location", json.put("saved_at", System.currentTimeMillis()).toString())
                .apply()
            return result
        } catch (_: Exception) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    fun knownFromLabel(label: String): ServerGeoLocation? {
        val value = label.lowercase()
        val entries = listOf(
            Pair(listOf("netherlands", "nederland", "нидерланд", "амстердам", "🇳🇱", " nl "), ServerGeoLocation("Нидерланды", "NL", 52.1326, 5.2913)),
            Pair(listOf("germany", "deutschland", "германи", "германия", "франкфурт", "🇩🇪", " de "), ServerGeoLocation("Германия", "DE", 51.1657, 10.4515)),
            Pair(listOf("latvia", "латви", "латвия", "рига", "🇱🇻", " lv "), ServerGeoLocation("Латвия", "LV", 56.8796, 24.6032)),
            Pair(listOf("france", "франци", "франция", "париж", "🇫🇷", " fr "), ServerGeoLocation("Франция", "FR", 46.2276, 2.2137)),
            Pair(listOf("finland", "финлян", "финляндия", "хельсинки", "🇫🇮", " fi "), ServerGeoLocation("Финляндия", "FI", 61.9241, 25.7482)),
            Pair(listOf("sweden", "швеци", "швеция", "стокгольм", "🇸🇪", " se "), ServerGeoLocation("Швеция", "SE", 60.1282, 18.6435)),
            Pair(listOf("poland", "польш", "варшав", "🇵🇱", " pl "), ServerGeoLocation("Польша", "PL", 51.9194, 19.1451)),
            Pair(listOf("united kingdom", "great britain", "англи", "лондон", "🇬🇧", " gb "), ServerGeoLocation("Великобритания", "GB", 55.3781, -3.4360)),
            Pair(listOf("united states", "usa", "сша", "🇺🇸", " us "), ServerGeoLocation("США", "US", 39.8283, -98.5795)),
            Pair(listOf("russia", "росси", "россия", "москва", "🇷🇺", " ru "), ServerGeoLocation("Россия", "RU", 55.7558, 37.6173)),
            Pair(listOf("turkey", "турци", "турция", "🇹🇷", " tr "), ServerGeoLocation("Турция", "TR", 38.9637, 35.2433)),
            Pair(listOf("switzerland", "швейцар", "🇨🇭", " ch "), ServerGeoLocation("Швейцария", "CH", 46.8182, 8.2275)),
            Pair(listOf("japan", "япони", "токио", "🇯🇵", " jp "), ServerGeoLocation("Япония", "JP", 36.2048, 138.2529)),
            Pair(listOf("singapore", "сингапур", "🇸🇬", " sg "), ServerGeoLocation("Сингапур", "SG", 1.3521, 103.8198)),
            Pair(listOf("brazil", "бразил", "сан-паулу", "🇧🇷", " br "), ServerGeoLocation("Бразилия", "BR", -14.2350, -51.9253)),
            Pair(listOf("spain", "испания", "мадрид", "🇪🇸", " es "), ServerGeoLocation("Испания", "ES", 40.4637, -3.7492)),
            Pair(listOf("italy", "италия", "рим", "🇮🇹", " it "), ServerGeoLocation("Италия", "IT", 41.8719, 12.5674)),
            Pair(listOf("czech", "чех", "прага", "🇨🇿", " cz "), ServerGeoLocation("Чехия", "CZ", 49.8175, 15.4730)),
            Pair(listOf("austria", "австри", "вена", "🇦🇹", " at "), ServerGeoLocation("Австрия", "AT", 47.5162, 14.5501)),
            Pair(listOf("estonia", "эстони", "таллин", "🇪🇪", " ee "), ServerGeoLocation("Эстония", "EE", 58.5953, 25.0136)),
            Pair(listOf("belgium", "бельги", "брюссель", "🇧🇪", " be "), ServerGeoLocation("Бельгия", "BE", 50.5039, 4.4699)),
            Pair(listOf("romania", "румыни", "бухарест", "🇷🇴", " ro "), ServerGeoLocation("Румыния", "RO", 45.9432, 24.9668))
        )
        val padded = " $value "
        return entries.firstOrNull { entry ->
            entry.first.any { token -> padded.contains(token) }
        }?.second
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
                val cachedGeo = cache?.let { parseResponse(it) }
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

    private fun parseResponse(json: JSONObject, includeCity: Boolean = false): ServerGeoLocation? {
        if (!json.optBoolean("success", false)) return null
        val country = json.optString("country").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val code = json.optString("country_code").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val city = json.optString("city").takeIf { it.isNotBlank() && it != "null" }
        val latitude = json.optDouble("latitude", Double.NaN)
        val longitude = json.optDouble("longitude", Double.NaN)
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        val display = if (includeCity && city != null) "$city, $country" else country
        return ServerGeoLocation(display, code, latitude, longitude)
    }
}
