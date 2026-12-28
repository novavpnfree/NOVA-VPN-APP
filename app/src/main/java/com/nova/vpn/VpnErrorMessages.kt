package com.nova.vpn

import android.content.Context

fun Throwable.localizedVpnMessage(context: Context): String = message ?: javaClass.simpleName.ifBlank { "Unknown error" }
