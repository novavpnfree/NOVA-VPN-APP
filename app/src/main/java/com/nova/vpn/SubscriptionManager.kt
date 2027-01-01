package com.nova.vpn

import android.content.Context
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class SubscriptionMode(
    val preferenceValue: String,
    val shortTitle: String,
    val fullTitle: String
) {
    BLACKLIST("blacklist", "ЧС", "Чёрные списки"),
    WHITELIST("whitelist", "БС", "Белые списки")
}

data class SubscriptionSource(
    val name: String,
    val url: String,
    val mode: SubscriptionMode
)
data class RefreshResult(
    val added: Int,
    val total: Int,
    val checkedSources: Int,
    val failedSources: List<String>,
    val errors: Int
)

data class CandidatePingResult(
    val connection: SavedConnection,
    val latencyMs: Long
)

enum class CandidateProbeStatus {
    TCP_RESPONDED,
    TCP_NO_RESPONSE,
    UDP_UNVERIFIED,
    CORE_REJECTED,
    INVALID_PROFILE,
    NOT_CHECKED
}

data class CandidateProbeResult(
    val connection: SavedConnection,
    val status: CandidateProbeStatus,
    val latencyMs: Long? = null
)

object SubscriptionManager {
    private const val TAG = "NOVA-Subscriptions"
    private const val MAX_SOURCE_BYTES = 64 * 1024 * 1024

    private const val MODE_KEY = "restriction_mode"

    val blacklistSources = listOf(
        // Existing NOVA and community feeds are preserved.
        SubscriptionSource(
            "ЧС · Pizduk SUB",
            "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/sub",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · Pizduk AUTO2",
            "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/suB.auto2",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · VLESSFORU",
            "https://sub.vlessfo.ru/vlessforu/working_configs.txt",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · Bunker Premium",
            "https://hub.mos.ru/akelladejavu/bunker-premium/-/raw/main/pass_b64.txt",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · CryNet Systems VLESS ALL",
            "https://raw.githubusercontent.com/iseeyoou26-wq/CryNet-SysTems-VPN-vless/main/subscriptions/vless_all.txt",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · NOVA · Real",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/Real%20nova%20vpn",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · NOVA · AUTO JSON",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/%F0%9F%8E%84NOVA%20VPN%20AUTO%F0%9F%8E%84",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · SUB-AGGREGATOR",
            "https://raw.githubusercontent.com/Korol5028/sub-aggregator/main/output/xray.json#SUB-AGGREGATOR",
            SubscriptionMode.BLACKLIST
        ),
        SubscriptionSource(
            "ЧС · Hiddify VlessKeys",
            "https://raw.githubusercontent.com/terik21/HiddifySubs-VlessKeys/refs/heads/main/main",
            SubscriptionMode.BLACKLIST
        )
    )

    val whitelistSources = listOf(
        SubscriptionSource(
            "БС · VLESSFORU",
            "https://sub.vlessfo.ru/vlessforu/working_configs.txt",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · Pizduk WL",
            "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · Pizduk WL AUTO2",
            "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl.auto2",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · Pozor",
            "https://pozor.bond/sub/h4hzbsee53be",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · NOVA · BS",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/Nova%20vpn%20bs",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · NOVA · BS AUTO JSON",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/%F0%9F%8E%84NOVA%20VPN%20BS%20AUTO%F0%9F%8E%84",
            SubscriptionMode.WHITELIST
        ),
        SubscriptionSource(
            "БС · Zloy whitelist",
            "https://whitelist-free-zloy201107.apruxdomain.online/mix.txt",
            SubscriptionMode.WHITELIST
        )
    )

    val allSources: List<SubscriptionSource> = blacklistSources + whitelistSources
    val sources: List<SubscriptionSource> = allSources

    fun sourcesFor(mode: SubscriptionMode): List<SubscriptionSource> =
        if (mode == SubscriptionMode.BLACKLIST) blacklistSources else whitelistSources

    fun loadMode(context: Context): SubscriptionMode {
        val value = context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE)
            .getString(MODE_KEY, SubscriptionMode.BLACKLIST.preferenceValue)
        return if (value == SubscriptionMode.WHITELIST.preferenceValue) {
            SubscriptionMode.WHITELIST
        } else {
            SubscriptionMode.BLACKLIST
        }
    }

    fun saveMode(context: Context, mode: SubscriptionMode) {
        context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE)
            .edit().putString(MODE_KEY, mode.preferenceValue).apply()
    }

    private data class DownloadedSource(
        val source: SubscriptionSource,
        val links: List<String>
    )

    fun refresh(
        context: Context,
        mode: SubscriptionMode = loadMode(context)
    ): RefreshResult {
        // Fetch both lists together; source names retain their separate ЧС / БС scopes.
        val selectedSources = allSources + UserSubscriptionStore.load(context)
        val pool = Executors.newFixedThreadPool(8)
        val futures = try {
            pool.invokeAll(
                selectedSources.map { source ->
                    Callable { DownloadedSource(source, decodeAndExtract(download(source.url))) }
                },
                45,
                TimeUnit.SECONDS
            )
        } finally {
            pool.shutdownNow()
        }

        var checked = 0
        var errors = 0
        val checkedModes = linkedSetOf<SubscriptionMode>()
        val failed = mutableListOf<String>()
        val imports = ArrayList<ImportedConnectionInput>()

        for (index in selectedSources.indices) {
            val future = futures[index]
            if (future.isCancelled) {
                failed += selectedSources[index].name
                continue
            }
            val downloaded = runCatching { future.get() }.getOrNull()
            if (downloaded == null || downloaded.links.isEmpty()) {
                failed += selectedSources[index].name
                continue
            }
            checked++
            checkedModes += downloaded.source.mode
            for (link in downloaded.links) {
                try {
                    val profile = ConnectionProfileParser.parse(link)
                    if (isLocalEndpoint(profile.host)) {
                        errors++
                        continue
                    }
                    val nodeName = profile.name?.takeIf { it.isNotBlank() }
                        ?: "${profile.protocol.displayName} · ${profile.host}"
                    imports += ImportedConnectionInput(link, downloaded.source.name, nodeName)
                } catch (_: Exception) {
                    errors++
                }
            }
        }

        val added = ConnectionStore.addImportedBatch(context, imports)
        if (checkedModes.isNotEmpty()) {
            val edit = context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE).edit()
            checkedModes.forEach { checkedMode ->
                edit.putLong("last_refresh_${checkedMode.preferenceValue}", System.currentTimeMillis())
            }
            edit.apply()
        }
        return RefreshResult(
            added = added,
            total = ConnectionStore.loadSubscriptionCandidates(context, mode).size,
            checkedSources = checked,
            failedSources = failed,
            errors = errors
        )
    }

    fun lastRefresh(
        context: Context,
        mode: SubscriptionMode = loadMode(context)
    ): Long =
        context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE)
            .getLong("last_refresh_${mode.preferenceValue}", 0L)

    private fun download(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-VPN-Android/0.1")
            setRequestProperty("Accept", "text/plain,*/*")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_SOURCE_BYTES) throw IllegalStateException("Source too large")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeAndExtract(raw: String): List<String> {
        val direct = extractLinks(raw)
        if (direct.isNotEmpty()) return direct

        val jsonProfiles = extractV2RayVlessProfiles(raw)
        if (jsonProfiles.isNotEmpty()) return jsonProfiles

        val compact = raw.filterNot { it.isWhitespace() }
        val decoded = runCatching {
            val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
            String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: runCatching {
            val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
            String(Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrNull().orEmpty()

        val decodedLinks = extractLinks(decoded)
        if (decodedLinks.isNotEmpty()) return decodedLinks
        return extractV2RayVlessProfiles(decoded)
    }

    /**
     * The NOVA AUTO feeds are V2Ray JSON profiles rather than URI subscriptions.
     * Convert supported VLESS outbounds to the URI format already used by the importer.
     */
    private fun extractV2RayVlessProfiles(raw: String): List<String> = runCatching {
        val trimmed = raw.trimStart()
        val roots: List<JSONObject> = when {
            trimmed.startsWith("[") -> {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            }
            trimmed.startsWith("{") -> listOf(JSONObject(raw))
            else -> emptyList()
        }
        if (roots.isEmpty()) return@runCatching emptyList()

        val links = LinkedHashMap<String, String>()
        for (root in roots) {
            val outbounds = root.optJSONArray("outbounds") ?: continue
            for (outboundIndex in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(outboundIndex) ?: continue
            if (!outbound.optString("protocol").equals("vless", ignoreCase = true)) continue

            val settings = outbound.optJSONObject("settings") ?: continue
            val vnext = settings.optJSONArray("vnext") ?: continue
            val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
            val transport = stream.optString("network", "tcp").lowercase()
            if (transport !in setOf("tcp", "ws", "grpc", "httpupgrade", "http")) continue

            val security = stream.optString("security", "none").lowercase()
            if (security !in setOf("none", "tls", "reality")) continue

            for (serverIndex in 0 until vnext.length()) {
                val server = vnext.optJSONObject(serverIndex) ?: continue
                val address = server.optString("address").trim()
                val port = server.optInt("port", 0)
                if (address.isBlank() || port !in 1..65535) continue

                val users = server.optJSONArray("users") ?: continue
                for (userIndex in 0 until users.length()) {
                    val user = users.optJSONObject(userIndex) ?: continue
                    val uuid = user.optString("id").trim()
                    if (uuid.isBlank()) continue

                    val params = LinkedHashMap<String, String>()
                    params["encryption"] = user.optString("encryption")
                        .takeIf { it.isNotBlank() && it != "null" } ?: "none"
                    user.optString("flow").takeIf { it.isNotBlank() && it != "null" }
                        ?.let { params["flow"] = it }

                    if (security != "none") params["security"] = security
                    when (security) {
                        "tls" -> {
                            val tls = stream.optJSONObject("tlsSettings") ?: JSONObject()
                            tls.optString("serverName").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["sni"] = it }
                            tls.optString("fingerprint").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["fp"] = it }
                            tls.optJSONArray("alpn")?.let { alpn ->
                                val values = (0 until alpn.length()).mapNotNull { index ->
                                    alpn.optString(index).takeIf { it.isNotBlank() && it != "null" }
                                }
                                if (values.isNotEmpty()) params["alpn"] = values.joinToString(",")
                            }
                        }
                        "reality" -> {
                            val reality = stream.optJSONObject("realitySettings") ?: JSONObject()
                            reality.optString("serverName").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["sni"] = it }
                            reality.optString("fingerprint").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["fp"] = it }
                            reality.optString("publicKey").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["pbk"] = it }
                            reality.optString("shortId").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["sid"] = it }
                            reality.optString("spiderX").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["spx"] = it }
                        }
                    }

                    if (transport != "tcp") params["type"] = transport
                    when (transport) {
                        "ws" -> {
                            val ws = stream.optJSONObject("wsSettings") ?: JSONObject()
                            ws.optString("path").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["path"] = it }
                            ws.optJSONObject("headers")?.optString("Host")
                                ?.takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["host"] = it }
                        }
                        "grpc" -> {
                            val grpc = stream.optJSONObject("grpcSettings") ?: JSONObject()
                            grpc.optString("serviceName").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["serviceName"] = it }
                        }
                        "httpupgrade" -> {
                            val httpUpgrade = stream.optJSONObject("httpupgradeSettings") ?: JSONObject()
                            httpUpgrade.optString("path").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["path"] = it }
                            httpUpgrade.optString("host").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["host"] = it }
                        }
                        "http" -> {
                            val http = stream.optJSONObject("httpSettings") ?: JSONObject()
                            http.optString("path").takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["path"] = it }
                            http.optJSONArray("host")?.optString(0)
                                ?.takeIf { it.isNotBlank() && it != "null" }
                                ?.let { params["host"] = it }
                        }
                    }

                    val safeAddress = if (address.contains(':') && !address.startsWith("[")) {
                        "[$address]"
                    } else {
                        address
                    }
                    val query = params.entries.joinToString("&") { (key, value) ->
                        "$key=${encodeUriValue(value)}"
                    }
                    val tag = outbound.optString("tag").takeIf { it.isNotBlank() && it != "null" }
                        ?: "NOVA AUTO · $address"
                    val fullLink = "vless://$uuid@$safeAddress:$port?$query#${encodeUriValue(tag)}"
                    links.putIfAbsent(fullLink.substringBefore('#'), fullLink)
                }
            }
        }
        }
        links.values.toList()
    }.getOrDefault(emptyList())

    private fun encodeUriValue(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun extractLinks(text: String): List<String> {
        val allowed = listOf("vless://", "vmess://", "trojan://", "ss://", "hysteria2://", "hy2://", "tuic://")
        return text.lineSequence()
            .map { it.trim().trim('"', '\'', ',', ';') }
            .filter { line -> allowed.any { line.startsWith(it, ignoreCase = true) } }
            .distinct()
            .toList()
    }

    private fun isLocalEndpoint(host: String): Boolean {
        val value = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (value == "localhost" || value.endsWith(".localhost") ||
            value == "::1" || value == "0.0.0.0" || value == "::"
        ) return true
        if (value.startsWith("127.") || value.startsWith("10.") ||
            value.startsWith("192.168.") || value.startsWith("169.254.")
        ) return true
        val match = Regex("^172\\.(\\d+)\\.").find(value)
        val second = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        return second != null && second in 16..31
    }

    fun rankCandidates(
        candidates: List<SavedConnection>,
        protectSocket: ((Socket) -> Boolean)? = null
    ): List<SavedConnection> =
        pingCandidates(candidates, protectSocket).map { it.connection }

    /** Preflight the profile with the installed sing-box core, then probe TCP where applicable. */
    fun probeCandidates(
        candidates: List<SavedConnection>,
        protectSocket: ((Socket) -> Boolean)? = null,
        maxConcurrent: Int = 48,
        timeoutMs: Long = 8_000L,
        connectTimeoutMs: Int = 1_600,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null,
        context: Context? = null
    ): List<CandidateProbeResult> {
        if (candidates.isEmpty()) return emptyList()
        val completedById = LinkedHashMap<String, CandidateProbeResult>(candidates.size)
        val tcpCandidates = ArrayList<Pair<SavedConnection, ConnectionProfile>>()
        candidates.forEach { candidate ->
            val profile = runCatching { ConnectionProfileParser.parse(candidate.link) }.getOrNull()
            val initialResult = when {
                profile == null ->
                    CandidateProbeResult(candidate, CandidateProbeStatus.INVALID_PROFILE)
                context != null && !isAcceptedByCurrentCore(context, profile) ->
                    CandidateProbeResult(candidate, CandidateProbeStatus.CORE_REJECTED)
                profile.protocol == ConnectionProtocol.HYSTERIA2 ||
                    profile.protocol == ConnectionProtocol.TUIC ->
                    CandidateProbeResult(candidate, CandidateProbeStatus.UDP_UNVERIFIED)
                else -> null
            }
            if (initialResult != null) completedById[candidate.id] = initialResult
            else if (profile != null) tcpCandidates += candidate to profile
        }
        val fixedCompleted = completedById.size
        if (tcpCandidates.isEmpty()) {
            onProgress?.invoke(candidates.size, candidates.size)
            return candidates.map { completedById[it.id] ?: CandidateProbeResult(it, CandidateProbeStatus.NOT_CHECKED) }
        }
        onProgress?.invoke(fixedCompleted, candidates.size)

        val workers = maxConcurrent.coerceAtLeast(1).coerceAtMost(tcpCandidates.size)
        val pool = Executors.newFixedThreadPool(workers)
        val completion = ExecutorCompletionService<CandidateProbeResult>(pool)
        val futures = ArrayList<java.util.concurrent.Future<CandidateProbeResult>>(tcpCandidates.size)
        try {
            tcpCandidates.forEach { (candidate, profile) ->
                futures += completion.submit(Callable<CandidateProbeResult> {
                    var socket: Socket? = null
                    try {
                        socket = Socket()
                        if (protectSocket != null && !protectSocket(socket)) {
                            return@Callable CandidateProbeResult(candidate, CandidateProbeStatus.NOT_CHECKED)
                        }
                        val started = System.nanoTime()
                        socket.connect(InetSocketAddress(profile.host, profile.port), connectTimeoutMs.coerceAtLeast(300))
                        CandidateProbeResult(candidate, CandidateProbeStatus.TCP_RESPONDED,
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
                    } catch (_: Exception) {
                        CandidateProbeResult(candidate, CandidateProbeStatus.TCP_NO_RESPONSE)
                    } finally {
                        runCatching { socket?.close() }
                    }
                })
            }
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(500L))
            var completed = 0
            while (completed < futures.size) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) break
                val future = completion.poll(remaining, TimeUnit.NANOSECONDS) ?: break
                completed++
                runCatching { future.get() }.getOrNull()?.let { completedById[it.connection.id] = it }
                onProgress?.invoke(fixedCompleted + completed, candidates.size)
            }
            return candidates.map { candidate ->
                completedById[candidate.id] ?: CandidateProbeResult(candidate, CandidateProbeStatus.NOT_CHECKED)
            }
        } finally {
            futures.forEach { if (!it.isDone) it.cancel(true) }
            pool.shutdownNow()
        }
    }

    private fun isAcceptedByCurrentCore(context: Context, profile: ConnectionProfile): Boolean =
        runCatching {
            if (profile is VlessProfile && profile.network?.equals("xhttp", ignoreCase = true) == true) {
                false
            } else {
                val routing = RoutingSettingsStore.load(context).copy(
                    excludedCountries = ExcludedCountryRoutingStore.load(context)
                )
                val rawConfig = ConnectionConfigBuilder.build(profile, routing)
                val networkConfig = NetworkConfigTransformer.apply(rawConfig, NetworkSettingsStore.load(context))
                val config = ConnectionPreferencesTransformer.apply(
                    networkConfig, ConnectionPreferencesStore.load(context)
                )
                LibboxValidator.validate(config).isSuccess
            }
        }.getOrDefault(false)

    /** Backward-compatible latency-only API for existing failover callers. */
    fun pingCandidates(
        candidates: List<SavedConnection>,
        protectSocket: ((Socket) -> Boolean)? = null,
        maxConcurrent: Int = 12,
        timeoutMs: Long = 4_500L,
        connectTimeoutMs: Int = 1_500
    ): List<CandidatePingResult> =
        probeCandidates(candidates, protectSocket, maxConcurrent, timeoutMs, connectTimeoutMs)
            .asSequence()
            .filter { it.status == CandidateProbeStatus.TCP_RESPONDED }
            .mapNotNull { it.latencyMs?.let { latency -> CandidatePingResult(it.connection, latency) } }
            .sortedBy { it.latencyMs }
            .toList()

}
