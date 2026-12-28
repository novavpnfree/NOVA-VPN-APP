package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

data class ImportedConnectionInput(
    val link: String,
    val source: String,
    val displayName: String
)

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

    @Synchronized
    fun loadSubscriptionCandidates(context: Context): List<SavedConnection> {
        val allowedSources = SubscriptionManager.sources.mapTo(HashSet()) { it.name }
        val all = loadAll(context)
        val retained = all.filter { it.source == "manual" || it.source in allowedSources }
        if (retained.size != all.size) save(context, retained)
        return retained.filter { it.source in allowedSources }
    }

    @Synchronized
    fun addImportedBatch(context: Context, imports: List<ImportedConnectionInput>): Int {
        val allowedSources = SubscriptionManager.sources.mapTo(HashSet()) { it.name }
        val all = loadAll(context)
        val current = all
            .filter { it.source == "manual" || it.source in allowedSources }
            .takeLast(6000)
        if (imports.isEmpty()) {
            if (current.size != all.size) save(context, current)
            return 0
        }
        val known = HashSet<String>(current.size + imports.size)
        current.forEach { known.add(fingerprint(it.link)) }
        val additions = ArrayList<SavedConnection>()

        for (input in imports) {
            val cleanLink = input.link.trim()
            if (cleanLink.isEmpty() || !known.add(fingerprint(cleanLink))) continue
            additions += SavedConnection(
                id = UUID.randomUUID().toString(),
                name = input.displayName.ifBlank { "Импортированный сервер" },
                link = cleanLink,
                source = input.source
            )
        }
        if (additions.isNotEmpty()) save(context, (current + additions).takeLast(6000))
        return additions.size
    }

    fun addImported(context: Context, link: String, source: String, displayName: String): Boolean {
        val profile = ConnectionProfileParser.parse(link)
        val name = displayName.ifBlank {
            profile.name?.ifBlank { null } ?: "${profile.protocol.displayName} · ${profile.host}"
        }
        return addImportedBatch(context, listOf(ImportedConnectionInput(link, source, name))) > 0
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
        items.takeLast(6000).forEach { item ->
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
