package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

object ConnectionStore {
    private const val PREFS = "nova_connections"
    private const val KEY = "items"

    fun loadAll(context: Context): List<SavedConnection> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(
                        SavedConnection(
                            id = item.getString("id"),
                            name = item.getString("name"),
                            link = item.getString("link"),
                            source = item.optString("source", "manual")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun loadSubscriptionCandidates(context: Context): List<SavedConnection> =
        loadAll(context).filter { it.source != "manual" }

    fun addImported(context: Context, link: String, source: String, displayName: String): Boolean {
        val profile = ConnectionProfileParser.parse(link)
        val cleanLink = link.trim()
        val fingerprint = fingerprint(cleanLink)
        val current = loadAll(context)
        if (current.any { fingerprint(it.link) == fingerprint }) return false

        val item = SavedConnection(
            id = UUID.randomUUID().toString(),
            name = displayName.ifBlank { profile.name?.ifBlank { null } ?: "${profile.protocol.displayName} · ${profile.host}" },
            link = cleanLink,
            source = source
        )
        save(context, current + item)
        return true
    }

    fun addManual(context: Context, link: String, name: String = "Импортированный сервер"): SavedConnection {
        val profile = ConnectionProfileParser.parse(link)
        val item = SavedConnection(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { profile.name ?: profile.host },
            link = link.trim(),
            source = "manual"
        )
        save(context, loadAll(context) + item)
        return item
    }

    fun remove(context: Context, id: String) {
        save(context, loadAll(context).filterNot { it.id == id })
    }

    fun find(context: Context, id: String): SavedConnection? =
        loadAll(context).firstOrNull { it.id == id }

    private fun save(context: Context, items: List<SavedConnection>) {
        val json = JSONArray()
        items.takeLast(2500).forEach { item ->
            json.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("link", item.link)
                    .put("source", item.source)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, json.toString()).apply()
    }

    private fun fingerprint(link: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(link.trim().toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
