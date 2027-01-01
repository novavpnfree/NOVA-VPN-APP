package com.nova.vpn

import android.content.Context

data class ExcludedCountryOption(
    val code: String,
    val title: String
) {
    val flag: String
        get() = code.uppercase().map { character ->
            String(Character.toChars(0x1F1E6 + character.code - 'A'.code))
        }.joinToString("")
}

object ExcludedCountryCatalog {
    val countries = listOf(
        ExcludedCountryOption("US", "США"),
        ExcludedCountryOption("CA", "Канада"),
        ExcludedCountryOption("GB", "Великобритания"),
        ExcludedCountryOption("DE", "Германия"),
        ExcludedCountryOption("NL", "Нидерланды"),
        ExcludedCountryOption("FR", "Франция"),
        ExcludedCountryOption("SE", "Швеция"),
        ExcludedCountryOption("NO", "Норвегия"),
        ExcludedCountryOption("FI", "Финляндия"),
        ExcludedCountryOption("PL", "Польша"),
        ExcludedCountryOption("CZ", "Чехия"),
        ExcludedCountryOption("ES", "Испания"),
        ExcludedCountryOption("IT", "Италия"),
        ExcludedCountryOption("CH", "Швейцария"),
        ExcludedCountryOption("TR", "Турция"),
        ExcludedCountryOption("RU", "Россия"),
        ExcludedCountryOption("UA", "Украина"),
        ExcludedCountryOption("JP", "Япония"),
        ExcludedCountryOption("KR", "Южная Корея"),
        ExcludedCountryOption("SG", "Сингапур"),
        ExcludedCountryOption("IN", "Индия"),
        ExcludedCountryOption("CN", "Китай"),
        ExcludedCountryOption("AU", "Австралия"),
        ExcludedCountryOption("BR", "Бразилия"),
        ExcludedCountryOption("MX", "Мексика"),
        ExcludedCountryOption("AR", "Аргентина"),
        ExcludedCountryOption("CL", "Чили"),
        ExcludedCountryOption("CO", "Колумбия"),
        ExcludedCountryOption("IE", "Ирландия"),
        ExcludedCountryOption("IS", "Исландия"),
        ExcludedCountryOption("PT", "Португалия"),
        ExcludedCountryOption("BE", "Бельгия"),
        ExcludedCountryOption("LU", "Люксембург"),
        ExcludedCountryOption("AT", "Австрия"),
        ExcludedCountryOption("DK", "Дания"),
        ExcludedCountryOption("SK", "Словакия"),
        ExcludedCountryOption("HU", "Венгрия"),
        ExcludedCountryOption("RO", "Румыния"),
        ExcludedCountryOption("BG", "Болгария"),
        ExcludedCountryOption("GR", "Греция"),
        ExcludedCountryOption("HR", "Хорватия"),
        ExcludedCountryOption("SI", "Словения"),
        ExcludedCountryOption("RS", "Сербия"),
        ExcludedCountryOption("BA", "Босния и Герцеговина"),
        ExcludedCountryOption("AL", "Албания"),
        ExcludedCountryOption("EE", "Эстония"),
        ExcludedCountryOption("LV", "Латвия"),
        ExcludedCountryOption("LT", "Литва"),
        ExcludedCountryOption("CY", "Кипр"),
        ExcludedCountryOption("MT", "Мальта"),
        ExcludedCountryOption("GE", "Грузия"),
        ExcludedCountryOption("AM", "Армения"),
        ExcludedCountryOption("AZ", "Азербайджан"),
        ExcludedCountryOption("IL", "Израиль"),
        ExcludedCountryOption("AE", "ОАЭ"),
        ExcludedCountryOption("SA", "Саудовская Аравия"),
        ExcludedCountryOption("QA", "Катар"),
        ExcludedCountryOption("IR", "Иран"),
        ExcludedCountryOption("IQ", "Ирак"),
        ExcludedCountryOption("PK", "Пакистан"),
        ExcludedCountryOption("BD", "Бангладеш"),
        ExcludedCountryOption("TH", "Таиланд"),
        ExcludedCountryOption("VN", "Вьетнам"),
        ExcludedCountryOption("MY", "Малайзия"),
        ExcludedCountryOption("ID", "Индонезия"),
        ExcludedCountryOption("PH", "Филиппины"),
        ExcludedCountryOption("HK", "Гонконг"),
        ExcludedCountryOption("TW", "Тайвань"),
        ExcludedCountryOption("NZ", "Новая Зеландия"),
        ExcludedCountryOption("ZA", "ЮАР"),
        ExcludedCountryOption("EG", "Египет"),
        ExcludedCountryOption("MA", "Марокко"),
        ExcludedCountryOption("NG", "Нигерия"),
        ExcludedCountryOption("KE", "Кения"),
        ExcludedCountryOption("TN", "Тунис"),
        ExcludedCountryOption("GH", "Гана"),
        ExcludedCountryOption("KZ", "Казахстан"),
        ExcludedCountryOption("UZ", "Узбекистан")
    )

    val validCodes: Set<String> = countries.mapTo(LinkedHashSet()) { it.code }
}

object ExcludedCountryRoutingStore {
    private const val PREFS = "nova_country_routing"
    private const val KEY = "excluded_countries"

    fun load(context: Context): Set<String> {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet())
            .orEmpty()
        return stored.map { it.trim().uppercase() }
            .filter { it in ExcludedCountryCatalog.validCodes }
            .toCollection(LinkedHashSet())
    }

    fun save(context: Context, countries: Set<String>) {
        val normalized = countries.map { it.trim().uppercase() }
            .filter { it in ExcludedCountryCatalog.validCodes }
            .toSet()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY, normalized)
            .apply()
    }
}
