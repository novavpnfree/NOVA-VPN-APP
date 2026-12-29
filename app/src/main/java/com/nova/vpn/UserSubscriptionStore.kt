package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

object UserSubscriptionStore {
    private const val PREFS = "nova_user_subscriptions"
    private const val KEY = "feeds"

    fun load(context: Context): List<SubscriptionSource> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val mode = runCatching {
                        SubscriptionMode.valueOf(item.optString("mode"))
                    }.getOrNull() ?: continue
                    val name = item.optString("name").trim()
                    val url = item.optString("url").trim()
                    if (name.isNotBlank() && isHttpsUrl(url)) {
                        add(SubscriptionSource(name, url, mode))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, name: String, url: String, mode: SubscriptionMode): Boolean {
        val cleanName = name.trim().ifBlank { "Моя подписка" }.take(60)
        val cleanUrl = url.trim()
        require(isHttpsUrl(cleanUrl)) { "Нужна корректная HTTPS-ссылка" }
        val existing = load(context)
        if (existing.any { it.url.equals(cleanUrl, true) && it.mode == mode }) return false
        val suffix = cleanUrl.hashCode().toUInt().toString(16)
        val source = SubscriptionSource(
            name = "Пользователь · $cleanName · $suffix",
            url = cleanUrl,
            mode = mode
        )
        save(context, existing + source)
        return true
    }

    fun remove(context: Context, name: String) {
        save(context, load(context).filterNot { it.name == name })
    }

    private fun save(context: Context, sources: List<SubscriptionSource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(
                JSONObject()
                    .put("name", source.name)
                    .put("url", source.url)
                    .put("mode", source.mode.name)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    private fun isHttpsUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)
}
