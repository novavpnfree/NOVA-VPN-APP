package com.nova.vpn

import android.content.Context

data class ServerPingSnapshot(
    val status: CandidateProbeStatus,
    val latencyMs: Long?,
    val testedAtMs: Long
)

object ServerPingStore {
    private const val PREFS = "nova_server_ping"
    private const val MAX_AGE_MS = 3L * 60L * 60L * 1000L

    fun save(
        context: Context,
        connectionId: String,
        status: CandidateProbeStatus,
        latencyMs: Long?
    ) {
        if (connectionId.isBlank()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("$connectionId.status", status.name)
            .putLong("$connectionId.latency", latencyMs ?: -1L)
            .putLong("$connectionId.time", System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context, connectionId: String): ServerPingSnapshot? {
        if (connectionId.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stateName = prefs.getString("$connectionId.status", null) ?: return null
        val testedAt = prefs.getLong("$connectionId.time", 0L)
        if (testedAt <= 0L || System.currentTimeMillis() - testedAt > MAX_AGE_MS) return null
        val status = runCatching { CandidateProbeStatus.valueOf(stateName) }.getOrNull() ?: return null
        val latency = prefs.getLong("$connectionId.latency", -1L)
        return ServerPingSnapshot(status, latency.takeIf { it >= 0L }, testedAt)
    }
}
