package com.novavpn.app

import org.json.JSONArray
import org.json.JSONObject

data class PreparedConfig(
    val json: String,
    val testedNodes: Int,
    val skippedNodes: Int
)

object AutoConfigBuilder {
    fun build(candidates: List<NodeCandidate>, maxNodes: Int = 100): PreparedConfig {
        require(candidates.isNotEmpty()) { "Нет загруженных серверов" }

        var template: JSONObject? = null
        val proxyOutbounds = JSONArray()
        val tags = JSONArray()
        var skipped = 0
        var added = 0

        candidates.take(maxNodes).forEachIndexed { index, candidate ->
            val parsed = runCatching {
                ConnectionProfileParser.parse(candidate.link)
            }.getOrNull()
            if (parsed == null) {
                skipped++
                return@forEachIndexed
            }

            val built = runCatching {
                JSONObject(ConnectionConfigBuilder.build(parsed))
            }.getOrNull()
            if (built == null) {
                skipped++
                return@forEachIndexed
            }

            val sourceOutbounds = built.optJSONArray("outbounds")
            val node = sourceOutbounds?.let { array ->
                (0 until array.length())
                    .mapNotNull { array.optJSONObject(it) }
                    .firstOrNull { it.optString("tag") == "proxy-out" }
            }
            if (node == null) {
                skipped++
                return@forEachIndexed
            }

            if (template == null) template = built
            val tag = "nova-node-$index"
            val cloned = JSONObject(node.toString()).put("tag", tag)
            proxyOutbounds.put(cloned)
            tags.put(tag)
            added++
        }

        require(added > 0) { "Не найдено ни одного поддерживаемого VPN-профиля" }

        val root = requireNotNull(template)
        val group = JSONObject()
            .put("type", "urltest")
            .put("tag", "proxy")
            .put("outbounds", tags)
            .put("url", "https://www.gstatic.com/generate_204")
            .put("interval", "1m")
            .put("tolerance", 50)
            .put("idle_timeout", "30m")
            .put("interrupt_exist_connections", true)

        val allOutbounds = JSONArray()
            .put(group)
        for (i in 0 until proxyOutbounds.length()) {
            allOutbounds.put(proxyOutbounds.getJSONObject(i))
        }
        allOutbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        root.put("outbounds", allOutbounds)

        val route = root.optJSONObject("route") ?: JSONObject()
        route.put("auto_detect_interface", true)
        route.put("final", "proxy")
        root.put("route", route)

        return PreparedConfig(root.toString(2), added, skipped)
    }
}
