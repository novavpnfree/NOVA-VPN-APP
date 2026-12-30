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
    LIGHT("light", "Светлая"),
    OCEAN("ocean", "Ocean Blue"),
    EMERALD("emerald", "Emerald Green"),
    ROSE("rose", "Rose Pink")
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
        NovaTheme.OCEAN -> darkPaletteBase().copy(
            gradientTop = 0xFF03121C.toInt(), gradientMiddle = 0xFF06131D.toInt(),
            ambientTop = 0xFF082638.toInt(), ambientMiddle = 0xFF071B2A.toInt(),
            panel = 0xFF07131B.toInt(), panelLight = 0xFF0C1C28.toInt(),
            accent = 0xFF62C8F4.toInt(), border = 0x55519BBC,
            strongBorder = 0xFF3D8EAF.toInt(), ripple = 0x5562C8F4,
            selectedStart = 0xFF123B50.toInt(), selectedEnd = 0xFF0A2635.toInt(),
            unselectedStart = 0xF006121B.toInt(), unselectedEnd = 0xF0040B12.toInt(),
            cardStart = 0xEF071720.toInt(), cardMiddle = 0xEA06121A.toInt(),
            cardEnd = 0xE5071018.toInt(), buttonStart = 0xFF16506B.toInt(),
            buttonEnd = 0xFF0A2A3A.toInt(), buttonStroke = 0x8862C8F4.toInt(),
            orbBase = 0xFF06121B.toInt(), orbStart = 0xFFB9EDFF.toInt(),
            orbMiddle = 0xFF62C8F4.toInt(), orbEnd = 0xFF145B79.toInt(),
            orbStroke = 0xFFEAF9FF.toInt(), success = 0xFF82D6A1.toInt(),
            warning = 0xFFFFC77A.toInt()
        )
        NovaTheme.EMERALD -> darkPaletteBase().copy(
            gradientTop = 0xFF03140F.toInt(), gradientMiddle = 0xFF06120E.toInt(),
            ambientTop = 0xFF0B2A1E.toInt(), ambientMiddle = 0xFF0A2118.toInt(),
            panel = 0xFF07130E.toInt(), panelLight = 0xFF102018.toInt(),
            accent = 0xFF7DE0B1.toInt(), border = 0x5551A17D,
            strongBorder = 0xFF448C6A.toInt(), ripple = 0x557DE0B1,
            selectedStart = 0xFF164331.toInt(), selectedEnd = 0xFF0A2B1E.toInt(),
            unselectedStart = 0xF008140E.toInt(), unselectedEnd = 0xF0050D09.toInt(),
            cardStart = 0xEF091A12.toInt(), cardMiddle = 0xEA07140E.toInt(),
            cardEnd = 0xE508100B.toInt(), buttonStart = 0xFF1E6546.toInt(),
            buttonEnd = 0xFF0C3928.toInt(), buttonStroke = 0x887DE0B1.toInt(),
            orbBase = 0xFF07130E.toInt(), orbStart = 0xFFC7FFE4.toInt(),
            orbMiddle = 0xFF7DE0B1.toInt(), orbEnd = 0xFF176B49.toInt(),
            orbStroke = 0xFFE9FFF4.toInt(), success = 0xFF7DE0B1.toInt(),
            warning = 0xFFFFC77A.toInt()
        )
        NovaTheme.ROSE -> darkPaletteBase().copy(
            gradientTop = 0xFF1A0812.toInt(), gradientMiddle = 0xFF12070D.toInt(),
            ambientTop = 0xFF341326.toInt(), ambientMiddle = 0xFF24101C.toInt(),
            panel = 0xFF150B12.toInt(), panelLight = 0xFF21101B.toInt(),
            accent = 0xFFF0A0C4.toInt(), border = 0x556E4260,
            strongBorder = 0xFF995D7C.toInt(), ripple = 0x55F0A0C4,
            selectedStart = 0xFF54243F.toInt(), selectedEnd = 0xFF321527.toInt(),
            unselectedStart = 0xF0140911.toInt(), unselectedEnd = 0xF00D070C.toInt(),
            cardStart = 0xEF1A0C15.toInt(), cardMiddle = 0xEA120910.toInt(),
            cardEnd = 0xE50D080D.toInt(), buttonStart = 0xFF74334F.toInt(),
            buttonEnd = 0xFF3B1929.toInt(), buttonStroke = 0x88F0A0C4.toInt(),
            orbBase = 0xFF150B12.toInt(), orbStart = 0xFFFFD7E9.toInt(),
            orbMiddle = 0xFFF0A0C4.toInt(), orbEnd = 0xFF8B4266.toInt(),
            orbStroke = 0xFFFFF0F6.toInt(), success = 0xFF91D6AD.toInt(),
            warning = 0xFFFFC77A.toInt()
        )
    }

    private fun darkPaletteBase() = NovaPalette(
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
}
