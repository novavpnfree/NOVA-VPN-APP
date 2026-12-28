package com.nova.vpn

import android.content.Context
import android.net.VpnService

object RoutingSettingsStore {
    fun load(context: Context): RoutingSettings = RoutingSettings()
}

object AppRoutingConfigurator {
    fun apply(context: Context, builder: VpnService.Builder, settings: RoutingSettings) = Unit
}
