package com.novavpn.app

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class SubscriptionSource(val name: String, val url: String)
data class NodeCandidate(val link: String, val name: String, val source: String)
data class SourceReport(val name: String, val count: Int, val error: String? = null)
data class SubscriptionSnapshot(
    val nodes: List<NodeCandidate>,
    val reports: List<SourceReport>,
    val updatedAt: Long
)

object SubscriptionRepository {
    private const val PREFS = "nova_subscriptions"
    private const val KEY_CACHE = "nodes"
    private const val KEY_UPDATED = "updated_at"
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    private const val MAX_NODES = 120

    val sources = listOf(
        SubscriptionSource("Pizduk sub", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/main/suB.auto2"),
        SubscriptionSource("VLESSFORU", "https://sub.vlessfo.ru/vlessforu/working_configs.txt"),
        SubscriptionSource("Pozor", "https://pozor.bond/sub/8ka8lwpfuf8r"),
        SubscriptionSource("Free Nodes", "https://raw.githubusercontent.com/free-nodes/v2rayfree/main/sub"),
        SubscriptionSource("Pizduk whitelist", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl"),
        SubscriptionSource("Pizduk whitelist auto2", "https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl.auto2"),
        SubscriptionSource("V2RayAggregator", "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt"),
        SubscriptionSource("NoMoreWalls", "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt")
    )

    suspend fun refresh(context: Context): SubscriptionSnapshot = withContext(Dispatchers.IO) {
        val fetched = coroutineScope {
            sources.map { source ->
                async {
                    runCatching {
                        val body = download(source.url)
                        val links = parsePayload(body, source.name)
                        SourceReport(source.name, links.size) to links
                    }.getOrElse { error ->
                        SourceReport(source.name, 0, error.message ?: "Не удалось загрузить источник") to emptyList()
                    }
                }
            }.awaitAll()
        }

        val reports = fetched.map { it.first }
        val perSource = fetched.map { it.second }
        val merged = fairMerge(perSource, MAX_NODES)

        if (merged.isNotEmpty()) {
            saveCache(context, merged)
            SubscriptionSnapshot(merged, reports, System.currentTimeMillis())
        } else {
            val cached = loadCache(context)
            SubscriptionSnapshot(
                nodes = cached,
                reports = reports,
                updatedAt = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_UPDATED, 0L)
            )
        }
    }

    fun loadCached(context: Context): SubscriptionSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SubscriptionSnapshot(
            nodes = loadCache(context),
            reports = emptyList(),
            updatedAt = prefs.getLong(KEY_UPDATED, 0L)
        )
    }

    private fun download(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-VPN-Android/1.0")
            setRequestProperty("Accept", "text/plain, application/json, */*")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) error("HTTP $status")
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) error("Источник больше 2 МБ")
                    output.write(buffer, 0, count)
                }
            }
            return output.toString(Charsets.UTF_8.name()).trim()
        } finally {
            connection.disconnect()
        }
    }

    private fun parsePayload(raw: String, sourceName: String): List<NodeCandidate> {
        val trimmed = raw.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return emptyList()

        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val jsonLinks = parseJson(trimmed)
            if (jsonLinks.isNotEmpty()) return jsonLinks.map { NodeCandidate(it.first, it.second, sourceName) }
        }

        val links = parseLines(trimmed)
        if (links.isNotEmpty()) return links.map { NodeCandidate(it, displayName(it), sourceName) }

        val decoded = decodeBase64(trimmed)
        if (decoded != null && decoded != trimmed) {
            return parsePayload(decoded, sourceName)
        }
        return emptyList()
    }

    private fun parseLines(text: String): List<String> {
        val direct = text.lineSequence()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { line ->
                line.startsWith("vless://", true) ||
                    line.startsWith("vmess://", true) ||
                    line.startsWith("ss://", true) ||
                    line.startsWith("trojan://", true) ||
                    line.startsWith("hysteria2://", true) ||
                    line.startsWith("hy2://", true) ||
                    line.startsWith("tuic://", true)
            }
            .toList()
        if (direct.isNotEmpty()) return direct

        // A few aggregators publish the entire URI list as one Base64 string.
        val decoded = decodeBase64(text.trim())
        return if (decoded != null && decoded != text) parseLines(decoded) else emptyList()
    }

    private fun parseJson(text: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        runCatching {
            if (text.trimStart().startsWith("[")) {
                val array = JSONArray(text)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    parseXrayDocument(item, result)
                }
            } else {
                val obj = JSONObject(text)
                parseXrayDocument(obj, result)
            }
        }
        return result
    }

    private fun parseXrayDocument(document: JSONObject, output: MutableList<Pair<String, String>>) {
        val outbounds = document.optJSONArray("outbounds") ?: return
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            val protocol = outbound.optString("protocol", outbound.optString("type")).lowercase()
            val tag = outbound.optString("tag").takeIf { it.isNotBlank() } ?: "NOVA node"
            val settings = outbound.optJSONObject("settings") ?: continue

            when (protocol) {
                "vless" -> {
                    val servers = settings.optJSONArray("vnext") ?: continue
                    val server = servers.optJSONObject(0) ?: continue
                    val host = server.optString("address").takeIf { it.isNotBlank() } ?: continue
                    val port = server.optInt("port", 0).takeIf { it in 1..65535 } ?: continue
                    val users = server.optJSONArray("users") ?: continue
                    val user = users.optJSONObject(0) ?: continue
                    val uuid = user.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
                    val network = stream.optString("network", "tcp").lowercase()
                    val security = stream.optString("security", "none").lowercase()
                    val tls = stream.optJSONObject("tlsSettings") ?: JSONObject()
                    val reality = stream.optJSONObject("realitySettings") ?: JSONObject()
                    val params = linkedMapOf<String, String>()
                    params["encryption"] = "none"
                    if (network != "tcp") params["type"] = network
                    if (security != "none") params["security"] = security
                    val sni = reality.optString("serverName").ifBlank { tls.optString("serverName") }
                    if (sni.isNotBlank()) params["sni"] = sni
                    val fp = reality.optString("fingerprint").ifBlank {
                        tls.optJSONObject("fingerprint")?.optString("fingerprint").orEmpty()
                    }
                    if (fp.isNotBlank()) params["fp"] = fp
                    val pbk = reality.optString("publicKey")
                    if (pbk.isNotBlank()) params["pbk"] = pbk
                    val sid = reality.optString("shortId")
                    if (sid.isNotBlank()) params["sid"] = sid
                    val flow = user.optString("flow")
                    if (flow.isNotBlank()) params["flow"] = flow

                    when (network) {
                        "ws" -> {
                            val ws = stream.optJSONObject("wsSettings") ?: JSONObject()
                            val path = ws.optString("path")
                            if (path.isNotBlank()) params["path"] = path
                            val hostHeader = ws.optJSONObject("headers")?.optString("Host").orEmpty()
                            if (hostHeader.isNotBlank()) params["host"] = hostHeader
                        }
                        "grpc" -> {
                            val grpc = stream.optJSONObject("grpcSettings") ?: JSONObject()
                            val service = grpc.optString("serviceName")
                            if (service.isNotBlank()) params["serviceName"] = service
                        }
                        "httpupgrade" -> {
                            val upgrade = stream.optJSONObject("httpupgradeSettings") ?: JSONObject()
                            val path = upgrade.optString("path")
                            if (path.isNotBlank()) params["path"] = path
                            val hostHeader = upgrade.optString("host")
                            if (hostHeader.isNotBlank()) params["host"] = hostHeader
                        }
                    }
                    val query = params.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
                    val link = "vless://${encode(uuid)}@${host}:$port?$query#${encode(tag)}"
                    output += link to tag
                }
                "shadowsocks" -> {
                    val servers = settings.optJSONArray("servers") ?: continue
                    val server = servers.optJSONObject(0) ?: continue
                    val host = server.optString("address").takeIf { it.isNotBlank() } ?: continue
                    val port = server.optInt("port", 0).takeIf { it in 1..65535 } ?: continue
                    val method = server.optString("method").takeIf { it.isNotBlank() } ?: continue
                    val password = server.optString("password").takeIf { it.isNotBlank() } ?: continue
                    val credentials = Base64.encodeToString(
                        "$method:$password".toByteArray(Charsets.UTF_8),
                        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                    )
                    val link = "ss://$credentials@${host}:$port#${encode(tag)}"
                    output += link to tag
                }
            }
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun decodeBase64(value: String): String? {
        val compact = value.trim().replace("\\s".toRegex(), "")
        if (compact.length < 40 || compact.length % 4 == 1) return null
        val variants = listOf(
            Base64.DEFAULT,
            Base64.NO_WRAP,
            Base64.URL_SAFE or Base64.NO_WRAP
        )
        for (flag in variants) {
            val decoded = runCatching {
                val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
                String(Base64.decode(padded, flag), Charsets.UTF_8)
            }.getOrNull() ?: continue
            if (decoded.contains("://") || decoded.trimStart().startsWith("[") || decoded.contains("outbounds")) {
                return decoded.trim()
            }
        }
        return null
    }

    private fun displayName(link: String): String =
        runCatching {
            link.substringAfter("#").takeIf { it.isNotBlank() }?.let {
                java.net.URLDecoder.decode(it, "UTF-8")
            }
        }.getOrNull() ?: runCatching {
            ConnectionProfileParser.parse(link).let { "${it.protocol.displayName} · ${it.host}" }
        }.getOrDefault("VPN server")

    private fun fairMerge(perSource: List<List<NodeCandidate>>, limit: Int): List<NodeCandidate> {
        val result = LinkedHashMap<String, NodeCandidate>()
        val indexes = IntArray(perSource.size)
        var added = true
        while (result.size < limit && added) {
            added = false
            for (i in perSource.indices) {
                val list = perSource[i]
                if (indexes[i] >= list.size) continue
                val node = list[indexes[i]++]
                added = true
                val canonical = runCatching {
                    val profile = ConnectionProfileParser.parse(node.link)
                    "${profile.protocol}|${profile.host.lowercase()}|${profile.port}|${node.link.substringBefore('#')}"
                }.getOrNull() ?: node.link.substringBefore('#')
                result.putIfAbsent(canonical, node)
                if (result.size >= limit) break
            }
        }
        return result.values.toList()
    }

    private fun saveCache(context: Context, nodes: List<NodeCandidate>) {
        val array = JSONArray()
        nodes.forEach { node ->
            array.put(JSONObject().put("link", node.link).put("name", node.name).put("source", node.source))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CACHE, array.toString())
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    private fun loadCache(context: Context): List<NodeCandidate> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CACHE, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val link = item.getString("link")
                    runCatching { ConnectionProfileParser.parse(link) }.getOrNull() ?: continue
                    add(NodeCandidate(link, item.optString("name", "VPN server"), item.optString("source", "Cache")))
                }
            }
        }.getOrDefault(emptyList())
    }
}
