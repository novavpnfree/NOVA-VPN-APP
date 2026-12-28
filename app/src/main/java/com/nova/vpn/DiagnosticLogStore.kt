package com.nova.vpn

import android.content.Context
import android.util.Log

object DiagnosticLogStore {
    fun append(context: Context, message: String) { Log.i("NOVA VPN", message) }
    fun isDetailedEnabled(context: Context): Boolean = false
}
