package com.nova.vpn

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class NovaTheme(val preferenceValue: String, val title: String) {
    PURPLE("purple", "NOVA Purple"),
    DARK("dark", "AMOLED Black"),
    LIGHT("light", "Светлая")
}

data class NovaPalette(
    val background: Int, val gradientTop: Int, val gradientMiddle: Int, val gradientBottom: Int,
    val ambientTop: Int, val ambientMiddle: Int, val ambientBottom: Int,
    val panel: Int, val panelLight: Int, val text: Int, val muted: Int, val accent: Int,
    val border: Int, val strongBorder: Int, val ripple: Int,
    val selectedStart: Int, val selectedEnd: Int, val unselectedStart: Int, val unselectedEnd: Int,
    val cardStart: Int, val cardMiddle: Int, val cardEnd: Int,
    val buttonStart: Int, val buttonEnd: Int, val buttonStroke: Int,
    val orbBase: Int, val orbStart: Int, val orbMiddle: Int, val orbEnd: Int, val orbStroke: Int,
    val success: Int, val warning: Int, val lightSystemBars: Boolean
)

object NovaAppearance {
    private const val PREFS = "nova_appearance"
    private const val THEME_KEY = "selected_theme"

    fun selected(context: Context): NovaTheme {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(THEME_KEY, NovaTheme.PURPLE.preferenceValue)
        return NovaTheme.values().firstOrNull { it.preferenceValue == value } ?: NovaTheme.PURPLE
    }

    fun save(context: Context, theme: NovaTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(THEME_KEY, theme.preferenceValue).apply()
    }

    fun palette(context: Context): NovaPalette = when (selected(context)) {
        NovaTheme.PURPLE -> NovaPalette(
            0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF05040A.toInt(), 0xFF000000.toInt(),
            0xFF08050F.toInt(), 0xFF0A0714.toInt(), 0xFF030307.toInt(),
            0xFF08080D.toInt(), 0xFF101018.toInt(), 0xFFF6F4FF.toInt(), 0xFF9995A6.toInt(),
            0xFFB9A1FF.toInt(), 0x55483D61, 0xFF705C9A.toInt(), 0x558C79D8,
            0xFF211831.toInt(), 0xFF100D1A.toInt(), 0xF00A0910.toInt(), 0xF0050509.toInt(),
            0xEF09080F.toInt(), 0xEA06060B.toInt(), 0xE5080810.toInt(),
            0xFF332347.toInt(), 0xFF171020.toInt(), 0x887B69B2.toInt(),
            0xFF07070C.toInt(), 0xFFDACBFF.toInt(), 0xFFA48CE8.toInt(), 0xFF5E4A9F.toInt(),
            0xFFF2ECFF.toInt(), 0xFFB6ED76.toInt(), 0xFFFFCF71.toInt(), false
        )
        NovaTheme.DARK -> NovaPalette(
            0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF03070B.toInt(), 0xFF000000.toInt(),
            0xFF03090E.toInt(), 0xFF041019.toInt(), 0xFF020407.toInt(),
            0xFF070A0E.toInt(), 0xFF0C1118.toInt(), 0xFFF1F7FF.toInt(), 0xFF909EAE.toInt(),
            0xFF70D6F5.toInt(), 0x553B6172, 0xFF3F829B.toInt(), 0x5570D6F5,
            0xFF123A49.toInt(), 0xFF0A222C.toInt(), 0xF0060B10.toInt(), 0xF003060A.toInt(),
            0xEF070C12.toInt(), 0xEA04080D.toInt(), 0xE5060A10.toInt(),
            0xFF153C4C.toInt(), 0xFF0A2430.toInt(), 0x8860C5E6.toInt(),
            0xFF060A0F.toInt(), 0xFFB9F2FF.toInt(), 0xFF53BCD9.toInt(), 0xFF165A72.toInt(),
            0xFFE4FAFF.toInt(), 0xFF82D6A1.toInt(), 0xFFFFC77A.toInt(), false
        )
        NovaTheme.LIGHT -> NovaPalette(
            0xFFF2F4FA.toInt(), 0xFFF8F9FD.toInt(), 0xFFE9EDF6.toInt(), 0xFFF3F5FA.toInt(),
            0xFFE7E0FF.toInt(), 0xFFDCE7FA.toInt(), 0xFFF0E7FF.toInt(),
            0xFFFFFFFF.toInt(), 0xFFEEF1F8.toInt(), 0xFF202538.toInt(), 0xFF687086.toInt(),
            0xFF6552B8.toInt(), 0xFFD1D7E5.toInt(), 0xFF8A7AD0.toInt(), 0x336552B8,
            0xFFE7E1FF.toInt(), 0xFFDCD3FF.toInt(), 0xFFF8F9FD.toInt(), 0xFFEFF2F8.toInt(),
            0xFFFFFFFF.toInt(), 0xFFF7F8FC.toInt(), 0xFFEEF1F8.toInt(),
            0xFF806BDD.toInt(), 0xFF5E4AB7.toInt(), 0xFF8D7DD4.toInt(),
            0xFFE8E2FF.toInt(), 0xFF9C8AEF.toInt(), 0xFF806BDD.toInt(), 0xFF5E4AB7.toInt(),
            0xFFFFFFFF.toInt(), 0xFF287A4C.toInt(), 0xFF9B5A16.toInt(), true
        )
    }
}
