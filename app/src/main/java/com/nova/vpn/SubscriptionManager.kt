package com.nova.vpn

import android.content.Context
import android.util.Base64
import android.util.Log
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class SubscriptionSource(val name: String, val url: String)
data class RefreshResult(
    val added: Int,
    val total: Int,
    val checkedSources: Int,
    val failedSources: List<String>,
    val errors: Int
)

object SubscriptionManager {
    private const val TAG = "NOVA-Subscriptions"
    private const val MAX_SOURCE_BYTES = 12 * 1024 * 1024

    val sources = listOf(
        SubscriptionSource("Pizduk sub", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/main/suB.auto2"),
        SubscriptionSource("VLESSFORU", "https://sub.vlessfo.ru/vlessforu/working_configs.txt"),
        SubscriptionSource("Pozor", "https://pozor.bond/sub/8ka8lwpfuf8r"),
        SubscriptionSource("Free Nodes", "https://raw.githubusercontent.com/free-nodes/v2rayfree/main/sub"),
        SubscriptionSource("Pizduk whitelist", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl"),
        SubscriptionSource("Pizduk whitelist auto2", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl.auto2"),
        SubscriptionSource("V2RayAggregator", "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt"),
        SubscriptionSource("NoMoreWalls", "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt"),
        SubscriptionSource("Ermaozi", "https://raw.githubusercontent.com/ermaozi/get_subscribe/main/subscribe/v2ray.txt"),
        SubscriptionSource("TS-SF Fly", "https://raw.githubusercontent.com/ts-sf/fly/main/v2"),
        SubscriptionSource("Leon406 SubCrawler", "https://raw.githubusercontent.com/Leon406/SubCrawler/main/sub/share/v2")
    )

    private data class DownloadedSource(
        val source: SubscriptionSource,
        val links: List<String>
    )

    fun refresh(context: Context): RefreshResult {
        val pool = Executors.newFixedThreadPool(8)
        val futures = try {
            pool.invokeAll(
                sources.map { source ->
                    Callable { DownloadedSource(source, decodeAndExtract(download(source.url))) }
                },
                18,
                TimeUnit.SECONDS
            )
        } finally {
            pool.shutdownNow()
        }

        var checked = 0
        var errors = 0
        val failed = mutableListOf<String>()
        val imports = ArrayList<ImportedConnectionInput>(8000)

        for (index in sources.indices) {
            val future = futures[index]
            if (future.isCancelled) {
                failed += sources[index].name
                continue
            }
            val downloaded = runCatching { future.get() }.getOrNull()
            if (downloaded == null || downloaded.links.isEmpty()) {
                failed += sources[index].name
                continue
            }
            checked++
            for (link in downloaded.links) {
                if (imports.size >= 8000) break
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
        if (checked > 0) {
            context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE)
                .edit().putLong("last_refresh", System.currentTimeMillis()).apply()
        }
        return RefreshResult(
            added = added,
            total = ConnectionStore.loadSubscriptionCandidates(context).size,
            checkedSources = checked,
            failedSources = failed,
            errors = errors
        )
    }

    fun lastRefresh(context: Context): Long =
        context.getSharedPreferences("nova_subscriptions", Context.MODE_PRIVATE)
            .getLong("last_refresh", 0L)

    private fun download(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 7_000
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

        val compact = raw.filterNot { it.isWhitespace() }
        val decoded = runCatching {
            val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
            String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: runCatching {
            val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
            String(Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrNull().orEmpty()

        return extractLinks(decoded)
    }

    private fun extractLinks(text: String): List<String> {
        val allowed = listOf("vless://", "vmess://", "trojan://", "ss://", "hysteria2://", "hy2://", "tuic://")
        return text.lineSequence()
            .map { it.trim().trim('"', '\'', ',', ';') }
            .filter { line -> allowed.any { line.startsWith(it, ignoreCase = true) } }
            .map { it.take(65_536) }
            .distinct()
            .take(5000)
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
    ): List<SavedConnection> {
        if (candidates.isEmpty()) return emptyList()

        val parsed = candidates.mapNotNull { candidate ->
            runCatching {
                candidate to ConnectionProfileParser.parse(candidate.link)
            }.getOrNull()
        }

        // Hysteria2 and TUIC are UDP-based. A TCP socket test falsely labels them
        // unreachable, so keep them in the candidate order without TCP filtering.
        val udpCandidates = parsed.filter {
            it.second.protocol == ConnectionProtocol.HYSTERIA2 ||
                it.second.protocol == ConnectionProtocol.TUIC
        }
        val tcpCandidates = parsed.filterNot {
            it.second.protocol == ConnectionProtocol.HYSTERIA2 ||
                it.second.protocol == ConnectionProtocol.TUIC
        }

        val pool = Executors.newFixedThreadPool(24)
        return try {
            val tasks: List<Callable<Pair<SavedConnection, Int>?>> = tcpCandidates.map { entry ->
                Callable<Pair<SavedConnection, Int>?> {
                    val candidate = entry.first
                    val profile = entry.second
                    var socket: Socket? = null
                    try {
                        socket = Socket()
                        if (protectSocket != null && !protectSocket(socket)) {
                            return@Callable null
                        }
                        val startedAt = System.nanoTime()
                        socket.connect(InetSocketAddress(profile.host, profile.port), 1800)
                        val elapsed = TimeUnit.NANOSECONDS
                            .toMillis(System.nanoTime() - startedAt)
                            .toInt()
                        candidate to elapsed
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { socket?.close() }
                    }
                }
            }

            val futures = pool.invokeAll(tasks, 5, TimeUnit.SECONDS)
            val reachable = futures.mapNotNull { future ->
                if (future.isCancelled) null else runCatching { future.get() }.getOrNull()
            }.sortedBy { it.second }

            val reachableIds = reachable.mapTo(HashSet()) { it.first.id }
            val unconfirmedTcp = tcpCandidates
                .asSequence()
                .map { it.first }
                .filterNot { it.id in reachableIds }
                .toList()

            // Reachable TCP nodes first, then UDP nodes, then TCP nodes whose
            // short reachability probe timed out. Every candidate remains eligible.
            reachable.map { it.first } +
                udpCandidates.map { it.first } +
                unconfirmedTcp
        } finally {
            pool.shutdownNow()
        }
    }
}
