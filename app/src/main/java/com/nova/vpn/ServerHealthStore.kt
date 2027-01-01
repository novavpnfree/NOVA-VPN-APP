package com.nova.vpn

import android.content.Context

enum class ServerHealthState {
    CHECKING,
    VPN_READY,
    VPN_START_FAILED,
    INTERNET_FAILED,
    TELEGRAM_FAILED,
    INTERNET_AND_TELEGRAM_FAILED,
    CONFIG_INVALID,
    UNSUPPORTED,
    COUNTRY_EXCLUDED,
    COUNTRY_UNVERIFIED
}

data class ServerHealthSnapshot(
    val state: ServerHealthState,
    val detail: String,
    val testedAtMs: Long
)

object ServerHealthStore {
    private const val PREFS = "nova_server_health"
    private const val MAX_AGE_MS = 3L * 60L * 60L * 1000L

    fun save(context: Context, connectionId: String, state: ServerHealthState, detail: String) {
        if (connectionId.isBlank()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("$connectionId.state", state.name)
            .putString("$connectionId.detail", detail.take(240))
            .putLong("$connectionId.time", System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context, connectionId: String): ServerHealthSnapshot? {
        if (connectionId.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stateName = prefs.getString("$connectionId.state", null) ?: return null
        val testedAt = prefs.getLong("$connectionId.time", 0L)
        val age = System.currentTimeMillis() - testedAt
        if (testedAt <= 0L || age > MAX_AGE_MS) return null
        if (stateName == ServerHealthState.CHECKING.name && age > 120_000L) return null
        val state = runCatching { ServerHealthState.valueOf(stateName) }.getOrNull() ?: return null
        return ServerHealthSnapshot(
            state,
            prefs.getString("$connectionId.detail", "").orEmpty(),
            testedAt
        )
    }
}
