package com.nova.vpn

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object KillSwitchManager {
    private const val PREFS = "nova_internal_kill_switch"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BLOCKING = "blocking"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
        if (!enabled) editor.putBoolean(KEY_BLOCKING, false)
        editor.apply()
    }

    fun isBlocking(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BLOCKING, false)

    fun setBlocking(context: Context, blocking: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_BLOCKING, blocking).apply()
    }

    /**
     * Keeps the existing TUN and proxy alive for NOVA's own recovery checks,
     * but drops every packet arriving from the device.
     */
    fun createBlockingConfig(sourceConfig: String): String {
        val root = JSONObject(sourceConfig)
        val inbounds = root.optJSONArray("inbounds") ?: JSONArray()
        val outbounds = root.optJSONArray("outbounds") ?: JSONArray()
        val hasHealthInbound = (0 until inbounds.length()).any { index ->
            inbounds.optJSONObject(index)?.optString("tag") == "healthcheck-in"
        }
        val hasProxy = (0 until outbounds.length()).any { index ->
            outbounds.optJSONObject(index)?.optString("tag") == "proxy"
        }

        val rules = JSONArray()
        if (hasHealthInbound && hasProxy) {
            rules.put(
                JSONObject()
                    .put("inbound", JSONArray().put("healthcheck-in"))
                    .put("action", "route")
                    .put("outbound", "proxy")
            )
        }
        rules.put(
            JSONObject()
                .put("action", "reject")
                .put("method", "drop")
        )

        val route = root.optJSONObject("route") ?: JSONObject()
        route.put("rules", rules)
        route.put("auto_detect_interface", true)
        route.put("final", if (hasProxy) "proxy" else "direct")
        root.put("route", route)
        return root.toString()
    }

    /**
     * Emergency blackhole TUN used when a working proxy config is unavailable.
     * It routes device traffic into sing-box and rejects the packets there.
     */
    fun createBlockingOnlyConfig(): String = """
        {
          "log": {
            "level": "error",
            "timestamp": true
          },
          "inbounds": [
            {
              "type": "tun",
              "tag": "tun-in",
              "address": [
                "172.19.0.1/30",
                "fdfe:dcba:9876::1/126"
              ],
              "auto_route": true,
              "strict_route": true,
              "stack": "gvisor"
            }
          ],
          "outbounds": [
            {
              "type": "direct",
              "tag": "direct"
            }
          ],
          "route": {
            "auto_detect_interface": true,
            "rules": [
              {
                "action": "reject",
                "method": "drop"
              }
            ],
            "final": "direct"
          }
        }
    """.trimIndent()
}
