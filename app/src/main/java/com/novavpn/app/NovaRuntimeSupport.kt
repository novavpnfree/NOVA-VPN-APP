package com.novavpn.app

import android.content.Context
import android.net.VpnService
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VpnConnectionState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

object VpnStatus {
    private val mutableState = MutableStateFlow(VpnConnectionState.DISCONNECTED)
    val state: StateFlow<VpnConnectionState> = mutableState.asStateFlow()
    @Volatile var activeConnectionId: String? = null
        private set

    fun set(value: VpnConnectionState) { mutableState.value = value }
    fun setActiveConnectionId(value: String?) { activeConnectionId = value }
}

object VpnLifecyclePolicy {
    fun canStart(hasCommandServer: Boolean, isStarting: Boolean) = !hasCommandServer && !isStarting
    fun isStaleStop(expectedSessionStartId: Int?, currentSessionStartId: Int) =
        expectedSessionStartId != null && expectedSessionStartId != currentSessionStartId
}

object AppVisibility {
    @Volatile private var foreground = false
    fun setForeground(value: Boolean) { foreground = value }
    fun isForeground(): Boolean = foreground
}

object LauncherIconManager {
    fun showBlue(context: Context) = Unit
    fun showGreen(context: Context) = Unit
}

object DiagnosticLogStore {
    fun append(context: Context, message: String) {
        Log.i("NOVA-VPN", message.take(300))
    }
}

class SingBoxLogClient(context: Context) {
    fun start() = Unit
    fun stop() = Unit
}

object AppRoutingConfigurator {
    fun apply(context: Context, builder: VpnService.Builder, routing: RoutingSettings) = Unit
}

object RoutingSettingsStore {
    fun load(context: Context): RoutingSettings = RoutingSettings()
}

fun Throwable.localizedVpnMessage(context: Context): String =
    localizedMessage?.take(240) ?: context.getString(android.R.string.unknownName)
