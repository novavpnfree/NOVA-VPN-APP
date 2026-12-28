package com.nova.vpn

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

object BackgroundAccessHelper {
    fun isBatteryExemptionGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestBatteryExemption(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || isBatteryExemptionGranted(activity)) return
        AlertDialog.Builder(activity)
            .setTitle("Разрешить работу в фоне?")
            .setMessage(
                "Android может ограничивать VPN при экономии заряда. Разрешение снизит риск остановки фонового подключения, но может немного увеличить расход батареи."
            )
            .setNegativeButton("Не сейчас", null)
            .setPositiveButton("Разрешить") { _, _ ->
                runCatching {
                    activity.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${activity.packageName}")
                        }
                    )
                }.onFailure {
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }.onFailure { error ->
                        Toast.makeText(activity, error.message ?: "Не удалось открыть настройки батареи", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .show()
    }

    fun requestNotificationPermission(activity: Activity, requestCode: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), requestCode)
        }
    }
}
