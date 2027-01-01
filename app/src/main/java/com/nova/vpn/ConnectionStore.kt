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
    private const val KEY_LAST_SUCCESSFUL_ID = "last_successful_id"
    private const val KEY_SELECTED_ID = "selected_connection_id"
    private const val KEY_AUTO_SELECTION_ENABLED = "auto_selection_enabled"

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
    fun loadSubscriptionCandidates(
        context: Context,
        mode: SubscriptionMode = SubscriptionManager.loadMode(context)
    ): List<SavedConnection> {
        // Keep both categories locally, but never mix their nodes during auto-selection.
        val userSources = UserSubscriptionStore.load(context)
        val allSources = (SubscriptionManager.allSources + userSources).mapTo(HashSet()) { it.name }
        val selectedSources = (SubscriptionManager.sourcesFor(mode) + userSources.filter { it.mode == mode })
            .mapTo(HashSet()) { it.name }
        val current = loadAll(context)
        val retained = current.filter { it.source == "manual" || it.source in allSources }
        if (retained.size != current.size) save(context, retained)
        return retained.filter { it.source == "manual" || it.source in selectedSources }
    }

    fun selectedId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_ID, null)

    fun select(context: Context, connectionId: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (connectionId.isNullOrBlank()) remove(KEY_SELECTED_ID)
            else putString(KEY_SELECTED_ID, connectionId)
            putBoolean(KEY_AUTO_SELECTION_ENABLED, connectionId.isNullOrBlank())
        }.apply()
    }

    fun autoSelectionEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_SELECTION_ENABLED, selectedId(context) == null)
    }

    fun setAutoSelectionEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_SELECTION_ENABLED, enabled)
            .apply()
    }

    fun lastSuccessfulId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SUCCESSFUL_ID, null)

    fun rememberSuccessful(context: Context, connectionId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_SUCCESSFUL_ID, connectionId)
            .apply()
    }

    @Synchronized
    fun addImportedBatch(context: Context, imports: List<ImportedConnectionInput>): Int {
        if (imports.isEmpty()) return 0
        val current = loadAll(context)
        val known = HashSet<String>(current.size + imports.size)
        current.forEach { known.add(fingerprint(it.link, sourceScope(it.source))) }
        val additions = ArrayList<SavedConnection>()

        for (input in imports) {
            val cleanLink = input.link.trim()
            if (cleanLink.isEmpty() || !known.add(fingerprint(cleanLink, sourceScope(input.source)))) continue
            additions += SavedConnection(
                id = UUID.randomUUID().toString(),
                name = input.displayName.ifBlank { "Импортированный сервер" },
                link = cleanLink,
                source = input.source
            )
        }
        if (additions.isNotEmpty()) save(context, current + additions)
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
        items.forEach { item ->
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

    private fun sourceScope(source: String): String = when {
        source.startsWith("ЧС ·") -> "ЧС"
        source.startsWith("БС ·") -> "БС"
        else -> source
    }

    private fun fingerprint(link: String, scope: String): String {
        val scopedValue = "$scope|${link.trim()}"
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(scopedValue.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
