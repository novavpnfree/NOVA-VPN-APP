package com.nova.vpn

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class TunnelConnectivityResult(
    val internetAvailable: Boolean,
    val telegramAvailable: Boolean,
    val elapsedMs: Long
) {
    // A working tunnel requires Internet. Telegram is reported separately because
    // Telegram endpoints can be blocked independently of general connectivity.
    val ready: Boolean
        get() = internetAvailable
}

object TunnelConnectivityChecker {
    private const val PROXY_HOST = "127.0.0.1"
    private const val PROXY_PORT = 20809

    private data class Probe(
        val url: String,
        val telegram: Boolean,
        val requireNoContent: Boolean = false,
        val acceptClientErrors: Boolean = false
    )

    private val probes = listOf(
        Probe("https://cp.cloudflare.com/generate_204", telegram = false, requireNoContent = true),
        Probe("https://connectivitycheck.gstatic.com/generate_204", telegram = false, requireNoContent = true),
        Probe("https://telegram.org/", telegram = true, acceptClientErrors = true),
        Probe("https://t.me/", telegram = true, acceptClientErrors = true),
        Probe("https://api.telegram.org/", telegram = true, acceptClientErrors = true)
    )

    fun check(
        isCancelled: () -> Boolean = { false },
        throughProxy: Boolean = true,
        timeoutMs: Long = 7_000L
    ): TunnelConnectivityResult {
        val startedAt = System.nanoTime()
        val deadline = startedAt + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val pool = Executors.newFixedThreadPool(probes.size)
        val completion = ExecutorCompletionService<Pair<Boolean, Boolean>>(pool)
        val futures = try {
            probes.map { probe ->
                completion.submit(Callable { probe.telegram to request(probe, throughProxy) })
            }
        } catch (_: Exception) {
            pool.shutdownNow()
            return TunnelConnectivityResult(false, false, elapsedMs(startedAt))
        }

        var internetAvailable = false
        var telegramResponses = 0
        val requiredTelegramResponses = minOf(2, probes.count { it.telegram })
        try {
            repeat(probes.size) {
                if (isCancelled()) return TunnelConnectivityResult(
                    internetAvailable,
                    telegramResponses >= requiredTelegramResponses,
                    elapsedMs(startedAt)
                )
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) return TunnelConnectivityResult(
                    internetAvailable,
                    telegramResponses >= requiredTelegramResponses,
                    elapsedMs(startedAt)
                )
                val future = completion.poll(remaining, TimeUnit.NANOSECONDS)
                    ?: return TunnelConnectivityResult(
                        internetAvailable,
                        telegramResponses >= requiredTelegramResponses,
                        elapsedMs(startedAt)
                    )
                val outcome = runCatching { future.get() }.getOrNull() ?: return@repeat
                if (outcome.first) {
                    if (outcome.second) telegramResponses++
                } else {
                    internetAvailable = internetAvailable || outcome.second
                }
                if (internetAvailable) {
                    return TunnelConnectivityResult(true, telegramResponses >= requiredTelegramResponses, elapsedMs(startedAt))
                }
            }
            return TunnelConnectivityResult(
                internetAvailable,
                telegramResponses >= requiredTelegramResponses,
                elapsedMs(startedAt)
            )
        } finally {
            futures.forEach { if (!it.isDone) it.cancel(true) }
            pool.shutdownNow()
        }
    }

    private fun request(probe: Probe, throughProxy: Boolean): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(probe.url)
            connection = (if (throughProxy) {
                url.openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress(PROXY_HOST, PROXY_PORT)))
            } else {
                url.openConnection(Proxy.NO_PROXY)
            } as HttpURLConnection).apply {
                connectTimeout = 2_500
                readTimeout = 2_500
                requestMethod = "GET"
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", "NOVA-VPN-Android/0.4")
                setRequestProperty("Accept", "text/html,application/json,*/*")
            }
            val code = connection.responseCode
            when {
                probe.requireNoContent -> code == HttpURLConnection.HTTP_NO_CONTENT
                probe.acceptClientErrors -> code in 200..499
                else -> code in 200..399
            }
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    private fun elapsedMs(startedAt: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
}
