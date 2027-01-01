package com.nova.vpn

/**
 * Device-local presets. Matches are deliberately conservative for short labels
 * (VK, VTB, PSB), so unrelated apps are not automatically routed outside VPN.
 */
object RoutingPresetCatalog {
    private val russianTerms = listOf(
        "яндекс", "yandex", "вконтакте", "одноклассники", "ok.ru",
        "госуслуги", "почта россии", "почта mail", "mail.ru", "мой мир",
        "дзен", "dzen", "авито", "ozon", "озон", "wildberries", "вайлдберриз",
        "2гис", "2gis", "ростелеком", "мегафон", "билайн", "мтс", "теле2",
        "сбер", "тинькофф", "т-банк", "альфа-банк", "втб",
        "газпромбанк", "почта банк", "совкомбанк", "райффайзен"
    )

    private val bankingTerms = listOf(
        "сбер", "sber", "тинькофф", "т-банк", "t-bank", "tinkoff",
        "альфа-банк", "альфа банк", "alfa-bank", "втб", "vtb",
        "газпромбанк", "газпром банк", "гпб", "почта банк", "совкомбанк",
        "совком", "райффайзен", "raiffeisen", "россельхозбанк", "рсхб",
        "мкб", "московский кредитный банк", "озон банк", "юmoney", "юмани",
        "псб", "промсвязьбанк", "уралсиб"
    )

    private val shortExactTerms = setOf("вк", "vk", "втб", "vtb", "гпб", "рсхб", "мкб", "псб")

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

    private fun matches(label: String, terms: List<String>): Boolean {
        val normalized = label.trim().lowercase()
        val tokens = Regex("[\\p{L}\\p{N}.]+").findAll(normalized)
            .map { it.value }
            .toSet()
        return terms.any { term ->
            if (term in shortExactTerms || term.length <= 3) term in tokens
            else normalized.contains(term)
        }
    }

    fun detectDefaults(context: android.content.Context): Pair<Set<String>, Set<String>> {
        val installed = InstalledAppsLoader.load(context)
        val russian = installed.asSequence()
            .filter { app -> matches(app.label, russianTerms) }
            .mapTo(LinkedHashSet()) { it.packageName }
        val banking = installed.asSequence()
            .filter { app -> matches(app.label, bankingTerms) }
            .mapTo(LinkedHashSet()) { it.packageName }
        return russian to banking
    }

    fun detectRussianApps(context: android.content.Context): Set<String> =
        detectDefaults(context).first

    fun detectBankingApps(context: android.content.Context): Set<String> =
        detectDefaults(context).second
}
