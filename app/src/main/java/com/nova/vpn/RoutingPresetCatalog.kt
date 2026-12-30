package com.nova.vpn

/**
 * Device-local app presets. Only applications actually installed on this device
 * are selected; labels are used because package names vary between store builds.
 */
object RoutingPresetCatalog {
    private val russianTerms = listOf(
        "яндекс", "yandex", "вконтакте", "вк", "vk", "одноклассники", "ok.ru",
        "госуслуги", "госуслуг", "почта россии", "почта mail", "mail.ru",
        "мой мир", "дзен", "dzen", "авито", "ozon", "озон", "wildberries",
        "вайлдберриз", "2гис", "2gis", "ростелеком", "мегафон", "билайн",
        "мтс", "теле2", "сбер", "тинькофф", "т-банк", "альфа-банк", "втб",
        "газпромбанк", "почта банк", "совкомбанк", "райффайзен"
    )

    private val bankingTerms = listOf(
        "сбер", "sber", "тинькофф", "т-банк", "t-bank", "tinkoff",
        "альфа-банк", "альфа банк", "alfa-bank", "альфа", "втб", "vtb",
        "газпромбанк", "газпром банк", "гпб", "почта банк", "совкомбанк",
        "совком", "райффайзен", "raiffeisen", "россельхозбанк", "рсхб",
        "мкб", "московский кредитный банк", "озон банк", "озон",
        "юmoney", "юмани", "юмани", "псб", "промсвязьбанк", "уралсиб"
    )

    val bankingDomains: Set<String> = setOf(
        "sberbank.ru", "sber.ru", "online.sberbank.ru",
        "tbank.ru", "tinkoff.ru",
        "alfabank.ru", "alfabank.com",
        "vtb.ru", "online.vtb.ru",
        "gazprombank.ru", "gpb.ru",
        "raiffeisen.ru", "rshb.ru",
        "psbank.ru", "mkb.ru", "sovcombank.ru",
        "pochtabank.ru", "ubrr.ru", "uralsib.ru",
        "ozon.ru", "finance.ozon.ru", "yoomoney.ru"
    )

    fun detectRussianApps(context: android.content.Context): Set<String> =
        InstalledAppsLoader.load(context)
            .filter { app -> russianTerms.any { term -> app.label.lowercase().contains(term) } }
            .mapTo(LinkedHashSet()) { it.packageName }

    fun detectBankingApps(context: android.content.Context): Set<String> =
        InstalledAppsLoader.load(context)
            .filter { app -> bankingTerms.any { term -> app.label.lowercase().contains(term) } }
            .mapTo(LinkedHashSet()) { it.packageName }
}
