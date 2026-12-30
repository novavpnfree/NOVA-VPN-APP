package com.nova.vpn

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

object InstalledAppsLoader {
    fun load(context: Context): List<InstalledApp> {
        val packageManager = context.packageManager
        val applications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstalledApplications(0)
        }
        val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        return applications.asSequence()
            .filter { it.packageName != context.packageName }
            .map { appInfo ->
                InstalledApp(
                    label = packageManager.getApplicationLabel(appInfo)
                        ?.toString()?.trim()?.ifEmpty { appInfo.packageName }
                        ?: appInfo.packageName,
                    packageName = appInfo.packageName,
                    isSystem = appInfo.flags and systemFlags != 0
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
