package com.nova.vpn

import android.content.Context
import android.provider.Settings

data class KillSwitchState(
    val alwaysOnForNova: Boolean?,
    val lockdownEnabled: Boolean?
) {
    val isFullyEnabled: Boolean
        get() = alwaysOnForNova == true && lockdownEnabled == true

    fun summary(): String = when {
        isFullyEnabled -> "АКТИВЕН · Android блокирует трафик вне VPN"
        alwaysOnForNova == true && lockdownEnabled == false ->
            "Постоянная VPN включена · включи блокировку трафика"
        alwaysOnForNova == false ->
            "Не настроен · включается в настройках Android"
        else -> "Статус не подтверждён · проверь настройки Android"
    }
}

object KillSwitchManager {
    private const val ALWAYS_ON_VPN_APP = "always_on_vpn_app"
    private const val ALWAYS_ON_VPN_LOCKDOWN = "always_on_vpn_lockdown"

    fun read(context: Context): KillSwitchState {
        val alwaysOnResult = runCatching {
            Settings.Secure.getString(context.contentResolver, ALWAYS_ON_VPN_APP)
        }
        val lockdownResult = runCatching {
            Settings.Secure.getInt(context.contentResolver, ALWAYS_ON_VPN_LOCKDOWN, 0) == 1
        }

        val alwaysOn = if (alwaysOnResult.isSuccess) {
            alwaysOnResult.getOrNull() == context.packageName
        } else {
            null
        }
        val lockdown = lockdownResult.getOrNull()
        return KillSwitchState(alwaysOn, lockdown)
    }
}
