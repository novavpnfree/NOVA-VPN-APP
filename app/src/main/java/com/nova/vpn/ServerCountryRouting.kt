package com.nova.vpn

import android.content.Context

data class ServerCountryOption(
    val code: String,
    val title: String
) {
    val flag: String
        get() = code.uppercase().map { character ->
            String(Character.toChars(0x1F1E6 + character.code - 'A'.code))
        }.joinToString("")
}

object ServerCountryCatalog {
    val countries = listOf(
        ServerCountryOption("US", "США"),
        ServerCountryOption("CA", "Канада"),
        ServerCountryOption("GB", "Великобритания"),
        ServerCountryOption("DE", "Германия"),
        ServerCountryOption("NL", "Нидерланды"),
        ServerCountryOption("FR", "Франция"),
        ServerCountryOption("SE", "Швеция"),
        ServerCountryOption("NO", "Норвегия"),
        ServerCountryOption("FI", "Финляндия"),
        ServerCountryOption("PL", "Польша"),
        ServerCountryOption("CZ", "Чехия"),
        ServerCountryOption("ES", "Испания"),
        ServerCountryOption("IT", "Италия"),
        ServerCountryOption("CH", "Швейцария"),
        ServerCountryOption("TR", "Турция"),
        ServerCountryOption("RU", "Россия"),
        ServerCountryOption("UA", "Украина"),
        ServerCountryOption("JP", "Япония"),
        ServerCountryOption("KR", "Южная Корея"),
        ServerCountryOption("SG", "Сингапур"),
        ServerCountryOption("IN", "Индия"),
        ServerCountryOption("CN", "Китай"),
        ServerCountryOption("AU", "Австралия"),
        ServerCountryOption("BR", "Бразилия"),
        ServerCountryOption("MX", "Мексика"),
        ServerCountryOption("AR", "Аргентина"),
        ServerCountryOption("CL", "Чили"),
        ServerCountryOption("CO", "Колумбия"),
        ServerCountryOption("IE", "Ирландия"),
        ServerCountryOption("IS", "Исландия"),
        ServerCountryOption("PT", "Португалия"),
        ServerCountryOption("BE", "Бельгия"),
        ServerCountryOption("LU", "Люксембург"),
        ServerCountryOption("AT", "Австрия"),
        ServerCountryOption("DK", "Дания"),
        ServerCountryOption("SK", "Словакия"),
        ServerCountryOption("HU", "Венгрия"),
        ServerCountryOption("RO", "Румыния"),
        ServerCountryOption("BG", "Болгария"),
        ServerCountryOption("GR", "Греция"),
        ServerCountryOption("HR", "Хорватия"),
        ServerCountryOption("SI", "Словения"),
        ServerCountryOption("RS", "Сербия"),
        ServerCountryOption("BA", "Босния и Герцеговина"),
        ServerCountryOption("AL", "Албания"),
        ServerCountryOption("EE", "Эстония"),
        ServerCountryOption("LV", "Латвия"),
        ServerCountryOption("LT", "Литва"),
        ServerCountryOption("CY", "Кипр"),
        ServerCountryOption("MT", "Мальта"),
        ServerCountryOption("GE", "Грузия"),
        ServerCountryOption("AM", "Армения"),
        ServerCountryOption("AZ", "Азербайджан"),
        ServerCountryOption("IL", "Израиль"),
        ServerCountryOption("AE", "ОАЭ"),
        ServerCountryOption("SA", "Саудовская Аравия"),
        ServerCountryOption("QA", "Катар"),
        ServerCountryOption("IR", "Иран"),
        ServerCountryOption("IQ", "Ирак"),
        ServerCountryOption("PK", "Пакистан"),
        ServerCountryOption("BD", "Бангладеш"),
        ServerCountryOption("TH", "Таиланд"),
        ServerCountryOption("VN", "Вьетнам"),
        ServerCountryOption("MY", "Малайзия"),
        ServerCountryOption("ID", "Индонезия"),
        ServerCountryOption("PH", "Филиппины"),
        ServerCountryOption("HK", "Гонконг"),
        ServerCountryOption("TW", "Тайвань"),
        ServerCountryOption("NZ", "Новая Зеландия"),
        ServerCountryOption("ZA", "ЮАР"),
        ServerCountryOption("EG", "Египет"),
        ServerCountryOption("MA", "Марокко"),
        ServerCountryOption("NG", "Нигерия"),
        ServerCountryOption("KE", "Кения"),
        ServerCountryOption("TN", "Тунис"),
        ServerCountryOption("GH", "Гана"),
        ServerCountryOption("KZ", "Казахстан"),
        ServerCountryOption("UZ", "Узбекистан")
    )

    val validCodes: Set<String> = countries.mapTo(LinkedHashSet()) { it.code }

    fun detect(label: String): ServerCountryOption? {
        val raw = label.lowercase()
        val value = " ${raw.replace(Regex("[^\\p{L}\\p{N}]+"), " ")} "
        val aliases = mapOf(
            "DE" to listOf("germany", "deutschland", "германи", "германия", "франкфурт"),
            "NL" to listOf("netherlands", "nederland", "нидерланд", "амстердам", "holland"),
            "US" to listOf("united states", "usa", "america", "сша", "америк"),
            "GB" to listOf("united kingdom", "great britain", "england", "англи", "лондон"),
            "FR" to listOf("france", "франци", "франция", "париж"),
            "PL" to listOf("poland", "польш", "варшав"),
            "ES" to listOf("spain", "испания", "мадрид"),
            "IT" to listOf("italy", "италия", "рим"),
            "SE" to listOf("sweden", "швеци", "швеция", "стокгольм"),
            "FI" to listOf("finland", "финлян", "финляндия", "хельсинки"),
            "NO" to listOf("norway", "норвег"),
            "CA" to listOf("canada", "канада"),
            "CH" to listOf("switzerland", "швейцар"),
            "CZ" to listOf("czech", "чех", "прага"),
            "AT" to listOf("austria", "австри", "вена"),
            "BE" to listOf("belgium", "бельги", "брюссел"),
            "IE" to listOf("ireland", "ирланд"),
            "PT" to listOf("portugal", "португал"),
            "RO" to listOf("romania", "румыни", "бухарест"),
            "EE" to listOf("estonia", "эстони", "таллин"),
            "LV" to listOf("latvia", "латви", "рига"),
            "LT" to listOf("lithuania", "литв"),
            "DK" to listOf("denmark", "дания", "копенгаген"),
            "IS" to listOf("iceland", "исланд"),
            "RU" to listOf("russia", "росси", "москва"),
            "TR" to listOf("turkey", "турци", "турция"),
            "JP" to listOf("japan", "япони", "токио"),
            "SG" to listOf("singapore", "сингапур"),
            "BR" to listOf("brazil", "бразил"),
            "AU" to listOf("australia", "австрали"),
            "KR" to listOf("south korea", "коре")
        )
        return countries.firstOrNull { country ->
            val codeToken = " ${country.code.lowercase()} "
            value.contains(codeToken) ||
                raw.contains(country.flag) ||
                value.contains(country.title.lowercase()) ||
                aliases[country.code].orEmpty().any { value.contains(it) }
        }
    }

    fun filterByCountry(
        candidates: List<SavedConnection>,
        countryCode: String
    ): List<SavedConnection> {
        val normalizedCode = countryCode.trim().uppercase()
        if (normalizedCode !in validCodes) return emptyList()
        return candidates.filter { candidate ->
            detect(candidate.name + " " + candidate.source)?.code == normalizedCode
        }
    }
}

object ServerCountryRoutingStore {
    private const val PREFS = "nova_server_country"
    private const val KEY = "selected_country"

    fun load(context: Context): String? {
        val code = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)?.trim()?.uppercase()
        return code?.takeIf { it in ServerCountryCatalog.validCodes }
    }

    fun save(context: Context, countryCode: String?) {
        val code = countryCode?.trim()?.uppercase()
            ?.takeIf { it in ServerCountryCatalog.validCodes }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, code)
            .apply()
    }
}

