package com.nova.vpn

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class NovaTheme(val preferenceValue: String, val title: String) {
    PURPLE("purple", "NOVA Purple"),
    DARK("dark", "Тёмная"),
    LIGHT("light", "Светлая")
}

data class NovaPalette(
    val background: Int, val gradientTop: Int, val gradientMiddle: Int, val gradientBottom: Int,
    val ambientTop: Int, val ambientMiddle: Int, val ambientBottom: Int,
    val panel: Int, val panelLight: Int, val text: Int, val muted: Int, val accent: Int,
    val border: Int, val strongBorder: Int, val ripple: Int,
    val selectedStart: Int, val selectedEnd: Int, val unselectedStart: Int, val unselectedEnd: Int,
    val cardStart: Int, val cardMiddle: Int, val cardEnd: Int,
    val buttonStart: Int, val buttonEnd: Int, val buttonStroke: Int,
    val orbBase: Int, val orbStart: Int, val orbMiddle: Int, val orbEnd: Int, val orbStroke: Int,
    val success: Int, val warning: Int, val lightSystemBars: Boolean
)

object NovaAppearance {
    private const val PREFS = "nova_appearance"
    private const val THEME_KEY = "selected_theme"

    fun selected(context: Context): NovaTheme {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(THEME_KEY, NovaTheme.PURPLE.preferenceValue)
        return NovaTheme.values().firstOrNull { it.preferenceValue == value } ?: NovaTheme.PURPLE
    }

    fun save(context: Context, theme: NovaTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(THEME_KEY, theme.preferenceValue).apply()
    }

    fun palette(context: Context): NovaPalette = when (selected(context)) {
        NovaTheme.PURPLE -> NovaPalette(
            0xFF0A0816.toInt(), 0xFF0A0816.toInt(), 0xFF17102D.toInt(), 0xFF0D0A1C.toInt(),
            0xFF251A4C.toInt(), 0xFF29245A.toInt(), 0xFF321B50.toInt(),
            0xFF17132A.toInt(), 0xFF211A3A.toInt(), 0xFFF4F0FF.toInt(), 0xFFA89EBB.toInt(),
            0xFFB99BFF.toInt(), 0x665B4B81.toInt(), 0xFF8065C8.toInt(), 0x557F6CE2,
            0xFF46317C.toInt(), 0xFF2B2050.toInt(), 0xE51B1730.toInt(), 0xD5151128.toInt(),
            0xE51B1730.toInt(), 0xD5151128.toInt(), 0xDB20183B.toInt(),
            0xE52C2050.toInt(), 0xD0191430.toInt(), 0x778B70D0,
            0xFF17102D.toInt(), 0xFFD6C3FF.toInt(), 0xFF9271E9.toInt(), 0xFF4F35A2.toInt(),
            0xFFEFE7FF.toInt(), 0xFFB6ED76.toInt(), 0xFFFFCF71.toInt(), false
        )
        NovaTheme.DARK -> NovaPalette(
            0xFF080B12.toInt(), 0xFF080B12.toInt(), 0xFF111827.toInt(), 0xFF090D16.toInt(),
            0xFF17283C.toInt(), 0xFF1B3048.toInt(), 0xFF142A3B.toInt(),
            0xFF111826.toInt(), 0xFF1B2637.toInt(), 0xFFEAF1FA.toInt(), 0xFF91A0B5.toInt(),
            0xFF72C9F3.toInt(), 0x663C526B, 0xFF437B9B.toInt(), 0x5572C9F3,
            0xFF17415A.toInt(), 0xFF102A3C.toInt(), 0xFF172131.toInt(), 0xFF111A28.toInt(),
            0xFF121D2C.toInt(), 0xFF101A28.toInt(), 0xFF172235.toInt(),
            0xFF205273.toInt(), 0xFF17364F.toInt(), 0xFF477F9F.toInt(),
            0xFF102033.toInt(), 0xFF9BE3FF.toInt(), 0xFF4EACD8.toInt(), 0xFF1E648D.toInt(),
            0xFFD9F5FF.toInt(), 0xFF82D6A1.toInt(), 0xFFFFC77A.toInt(), false
        )
        NovaTheme.LIGHT -> NovaPalette(
            0xFFF2F4FA.toInt(), 0xFFF8F9FD.toInt(), 0xFFE9EDF6.toInt(), 0xFFF3F5FA.toInt(),
            0xFFE7E0FF.toInt(), 0xFFDCE7FA.toInt(), 0xFFF0E7FF.toInt(),
            0xFFFFFFFF.toInt(), 0xFFEEF1F8.toInt(), 0xFF202538.toInt(), 0xFF687086.toInt(),
            0xFF6552B8.toInt(), 0xFFD1D7E5.toInt(), 0xFF8A7AD0.toInt(), 0x336552B8,
            0xFFE7E1FF.toInt(), 0xFFDCD3FF.toInt(), 0xFFF8F9FD.toInt(), 0xFFEFF2F8.toInt(),
            0xFFFFFFFF.toInt(), 0xFFF7F8FC.toInt(), 0xFFEEF1F8.toInt(),
            0xFF806BDD.toInt(), 0xFF5E4AB7.toInt(), 0xFF8D7DD4.toInt(),
            0xFFE8E2FF.toInt(), 0xFF9C8AEF.toInt(), 0xFF806BDD.toInt(), 0xFF5E4AB7.toInt(),
            0xFFFFFFFF.toInt(), 0xFF287A4C.toInt(), 0xFF9B5A16.toInt(), true
        )
    }
}

data class ExcludedCountryOption(val code: String, val name: String) {
    val title: String get() = "$name ($code)"
}

object ExcludedCountryStore {
    private const val PREFS = "nova_excluded_countries"
    private const val KEY = "country_codes"

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet())
            ?.mapNotNull { value ->
                value.trim().uppercase(Locale.ROOT).takeIf { it.isNotBlank() }
            }?.toSet() ?: emptySet()

    fun save(context: Context, codes: Set<String>) {
        val valid = codes.map { it.trim().uppercase(Locale.ROOT) }
            .filter { it.matches(Regex("^[A-Z]{2}$")) }.toSet()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, valid).apply()
    }

    fun availableCountries(): List<ExcludedCountryOption> {
        val russian = Locale("ru")
        return Locale.getISOCountries().mapNotNull { code ->
            val name = Locale("", code).getDisplayCountry(russian)
            if (name.isBlank()) null else ExcludedCountryOption(code, name)
        }.sortedBy { it.name.lowercase(russian) }
    }
}

data class CountryFilterResult(
    val allowed: List<SavedConnection>,
    val verified: Int,
    val excluded: Int,
    val unknown: Int,
    val lookupLimitReached: Boolean
)

private data class CountryRecord(
    val ip: String, val code: String, val name: String, val checkedAt: Long
)

private data class CountryCheckItem(
    val connection: SavedConnection, val country: CountryRecord?
)

object ServerCountryVerifier {
    private const val CACHE_PREFS = "nova_country_ip_cache"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val MAX_NEW_LOOKUPS_PER_RUN = 450
    private const val CONNECT_TIMEOUT_MS = 3_500
    private const val READ_TIMEOUT_MS = 3_500
    private const val TOTAL_TIMEOUT_MS = 45_000L

    fun filterCandidates(
        context: Context,
        candidates: List<SavedConnection>,
        allowNetworkLookup: Boolean = true,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): CountryFilterResult {
        val excludedCountries = ExcludedCountryStore.load(context)
        if (excludedCountries.isEmpty() || candidates.isEmpty()) {
            return CountryFilterResult(candidates, 0, 0, 0, false)
        }
        val newLookups = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(12)
        val completion = ExecutorCompletionService<CountryCheckItem>(pool)
        val futures = ArrayList<java.util.concurrent.Future<CountryCheckItem>>(candidates.size)
        val countriesById = HashMap<String, CountryRecord>()
        var completed = 0
        try {
            candidates.forEach { candidate ->
                futures += completion.submit(Callable {
                    val profile = runCatching {
                        ConnectionProfileParser.parse(candidate.link)
                    }.getOrNull()
                    val country = profile?.let {
                        countryForHost(context, it.host, allowNetworkLookup, newLookups)
                    }
                    CountryCheckItem(candidate, country)
                })
            }
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TOTAL_TIMEOUT_MS)
            while (completed < futures.size) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) break
                val future = completion.poll(remaining, TimeUnit.NANOSECONDS) ?: break
                completed++
                val item = runCatching { future.get() }.getOrNull()
                if (item?.country != null) countriesById[item.connection.id] = item.country
                if (completed % 20 == 0 || completed == futures.size) {
                    onProgress(completed, futures.size)
                }
            }
        } finally {
            futures.forEach { if (!it.isDone) it.cancel(true) }
            pool.shutdownNow()
        }

        var excluded = 0
        val allowed = candidates.filter { candidate ->
            val country = countriesById[candidate.id]
            when {
                country == null -> false
                country.code in excludedCountries -> { excluded++; false }
                else -> true
            }
        }
        val verified = countriesById.size
        return CountryFilterResult(
            allowed = allowed,
            verified = verified,
            excluded = excluded,
            unknown = (candidates.size - verified).coerceAtLeast(0),
            lookupLimitReached = newLookups.get() >= MAX_NEW_LOOKUPS_PER_RUN
        )
    }

    private fun countryForHost(
        context: Context,
        host: String,
        allowNetworkLookup: Boolean,
        newLookups: AtomicInteger
    ): CountryRecord? {
        val normalizedHost = host.trim().trim('[', ']').lowercase(Locale.ROOT)
        if (normalizedHost.isBlank()) return null
        readHostCache(context, normalizedHost)?.let { return it }
        if (!allowNetworkLookup) return null
        if (newLookups.incrementAndGet() > MAX_NEW_LOOKUPS_PER_RUN) return null

        val address = runCatching {
            InetAddress.getAllByName(normalizedHost).firstOrNull { isPublicAddress(it) }
        }.getOrNull() ?: return null
        val ip = address.hostAddress.substringBefore('%')
        val encodedIp = URLEncoder.encode(ip, Charsets.UTF_8.name())
        var connection: HttpURLConnection? = null
        return try {
            val opened = (URL("https://ipwho.is/$encodedIp?fields=success,country,country_code")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "NOVA-VPN-Android/0.3")
            }
            connection = opened
            if (opened.responseCode !in 200..299) return null
            val json = opened.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val response = JSONObject(json)
            if (!response.optBoolean("success", false)) return null
            val code = response.optString("country_code").trim().uppercase(Locale.ROOT)
            val name = response.optString("country").trim()
            if (!code.matches(Regex("^[A-Z]{2}$")) || name.isBlank()) return null
            CountryRecord(ip, code, name, System.currentTimeMillis()).also {
                writeHostCache(context, normalizedHost, it)
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun readHostCache(context: Context, host: String): CountryRecord? {
        val key = "host_" + hash(host)
        val raw = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        val record = runCatching {
            val json = JSONObject(raw)
            CountryRecord(
                json.optString("ip"), json.optString("code"), json.optString("name"),
                json.optLong("checked_at")
            )
        }.getOrNull() ?: return null
        if (record.checkedAt <= 0L ||
            System.currentTimeMillis() - record.checkedAt > CACHE_TTL_MS ||
            !record.code.matches(Regex("^[A-Z]{2}$")) || record.name.isBlank()
        ) return null
        return record
    }

    private fun writeHostCache(context: Context, host: String, record: CountryRecord) {
        val json = JSONObject()
            .put("ip", record.ip)
            .put("code", record.code)
            .put("name", record.name)
            .put("checked_at", record.checkedAt)
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString("host_" + hash(host), json.toString()).apply()
    }

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun isPublicAddress(address: InetAddress): Boolean =
        !address.isAnyLocalAddress &&
            !address.isLoopbackAddress &&
            !address.isLinkLocalAddress &&
            !address.isSiteLocalAddress &&
            !address.isMulticastAddress
}
