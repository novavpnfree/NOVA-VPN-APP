package com.nova.vpn

import android.content.Context
import android.util.Base64
import android.util.Log
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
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

data class CandidatePingResult(
    val connection: SavedConnection,
    val latencyMs: Long
)

object SubscriptionManager {
    private const val TAG = "NOVA-Subscriptions"
    private const val MAX_SOURCE_BYTES = 12 * 1024 * 1024

    // Every feed below is hosted in the NOVAVPNFREE-owned Nova-vpn repository.
    // Do not add third-party subscription URLs here.
    val sources = listOf(
        SubscriptionSource(
            "NOVA VPN · Real",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/Real%20nova%20vpn"
        ),
        SubscriptionSource(
            "NOVA VPN · BS",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/Nova%20vpn%20bs"
        ),
        SubscriptionSource(
            "NOVA VPN · Happ",
            "https://raw.githubusercontent.com/novavpnfree/Nova-vpn/main/happ.txt"
        )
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
    ): List<SavedConnection> =
        pingCandidates(candidates, protectSocket).map { it.connection }

    /**
     * Runs short TCP reachability checks concurrently and returns responding nodes
     * ordered by measured connect latency. UDP-only nodes are not discarded: callers
     * keep them in their fallback list because a TCP probe cannot validate UDP.
     */
    fun pingCandidates(
        candidates: List<SavedConnection>,
        protectSocket: ((Socket) -> Boolean)? = null,
        maxConcurrent: Int = 32,
        timeoutMs: Long = 2_600L
    ): List<CandidatePingResult> {
        if (candidates.isEmpty()) return emptyList()

        val workerCount = maxConcurrent.coerceAtLeast(1).coerceAtMost(candidates.size)
        val pool = Executors.newFixedThreadPool(workerCount)
        val completion = ExecutorCompletionService<CandidatePingResult?>(pool)
        val submitted = ArrayList<java.util.concurrent.Future<CandidatePingResult?>>(candidates.size)

        try {
            for (candidate in candidates) {
                submitted += completion.submit(Callable<CandidatePingResult?> {
                    val profile = runCatching {
                        ConnectionProfileParser.parse(candidate.link)
                    }.getOrNull() ?: return@Callable null

                    // A TCP handshake is not a valid health test for QUIC/UDP services.
                    if (profile.protocol == ConnectionProtocol.HYSTERIA2 ||
                        profile.protocol == ConnectionProtocol.TUIC
                    ) return@Callable null

                    var socket: Socket? = null
                    try {
                        socket = Socket()
                        if (protectSocket != null && !protectSocket(socket)) return@Callable null
                        val startedAt = System.nanoTime()
                        socket.connect(InetSocketAddress(profile.host, profile.port), 900)
                        CandidatePingResult(
                            connection = candidate,
                            latencyMs = TimeUnit.NANOSECONDS.toMillis(
                                System.nanoTime() - startedAt
                            )
                        )
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { socket?.close() }
                    }
                })
            }

            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            val results = ArrayList<CandidatePingResult>()
            var completed = 0
            while (completed < submitted.size) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) break
                val future = completion.poll(remaining, TimeUnit.NANOSECONDS) ?: break
                completed++
                runCatching { future.get() }.getOrNull()?.let(results::add)
            }
            return results.sortedBy { it.latencyMs }
        } finally {
            submitted.forEach { if (!it.isDone) it.cancel(true) }
            pool.shutdownNow()
        }
    }
}
