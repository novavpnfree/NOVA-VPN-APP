package com.nova.vpn

import android.content.Context

data class ExcludedCountryOption(
    val code: String,
    val title: String
)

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
        ExcludedCountryOption("BR", "Бразилия")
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
