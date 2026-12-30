package com.nova.vpn

object SingBoxRoutingConfigBuilder {

    fun build(
        routing: RoutingSettings
    ): String {
        if (!routing.enabled) {
            return """
                {
                  "auto_detect_interface": true,
                  "default_domain_resolver": "dns-primary",
                  "rules": [
                    {
                      "inbound": ["healthcheck-in"],
                      "action": "route",
                      "outbound": "proxy"
                    },
                    {
                      "protocol": ["dns"],
                      "action": "hijack-dns"
                    }
                  ],
                  "final": "proxy"
                }
            """.trimIndent()
        }

        val packages =
            routing.packages
                .asSequence()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .sorted()
                .toList()

        val russianPackages = routing.russianPackages
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .sorted()
            .toList()

        val bankingPackages = routing.bankingPackages
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .sorted()
            .toList()

        val domains =
            routing.domains
                .asSequence()
                .map(::normalizeDomain)
                .filter(String::isNotEmpty)
                .distinct()
                .sorted()
                .toList()

        val excludedCountryCodes = routing.excludedCountries
            .map { it.trim().lowercase() }
            .filter { it.matches(Regex("[a-z]{2}")) }
            .distinct()
            .sorted()
        val countryRuleSetTags = excludedCountryCodes.map { "geoip-$it" }
        val countryRuleSets = excludedCountryCodes.joinToString(",\n") { code ->
            """
                {
                  "type": "remote",
                  "tag": "geoip-$code",
                  "format": "binary",
                  "url": "https://raw.githubusercontent.com/SagerNet/sing-geoip/rule-set/geoip-$code.srs",
                  "download_detour": "proxy"
                }
            """.trimIndent()
        }
        val ruleSetSection = if (countryRuleSets.isBlank()) "" else """
              "rule_set": [
$countryRuleSets
              ],
        """.trimIndent()

        val hasWhitelist =
            (
                routing.appEnabled &&
                    routing.appMode ==
                    RoutingMode.ONLY_SELECTED_VIA_VPN
            ) ||
                (
                    routing.siteEnabled &&
                        routing.siteMode ==
                        RoutingMode.ONLY_SELECTED_VIA_VPN
                )

        val finalOutbound =
            if (hasWhitelist) {
                "direct"
            } else {
                "proxy"
            }

        val rules =
            mutableListOf<String>()

        rules +=
            """
                {
                  "inbound": ["healthcheck-in"],
                  "action": "route",
                  "outbound": "proxy"
                }
            """.trimIndent()

        rules +=
            """
                {
                  "protocol": ["dns"],
                  "action": "hijack-dns"
                }
            """.trimIndent()

        rules +=
            """
                {
                  "ip_cidr": ["77.88.8.8/32", "77.88.8.1/32"],
                  "action": "route",
                  "outbound": "proxy"
                }
            """.trimIndent()

        if (countryRuleSetTags.isNotEmpty()) {
            val tags = countryRuleSetTags.joinToString(",\n") { "                    \"$it\"" }
            rules += """
                {
                  "rule_set": [
$tags
                  ],
                  "action": "route",
                  "outbound": "direct"
                }
            """.trimIndent()
        }

        if (routing.bypassRussianAppsEnabled && russianPackages.isNotEmpty()) {
            rules += packageRule(russianPackages, "direct")
        }

        if (routing.bypassBankingAppsEnabled && bankingPackages.isNotEmpty()) {
            rules += packageRule(bankingPackages, "direct")
        }

        if (routing.bypassBankingAppsEnabled) {
            rules += domainRule(RoutingPresetCatalog.bankingDomains.toList().sorted(), "direct")
        }

        if (routing.siteEnabled || routing.bypassBankingAppsEnabled) {
            rules +=
                """
                    {
                      "action": "sniff"
                    }
                """.trimIndent()
        }

        if (
            routing.appEnabled &&
            routing.appMode ==
                RoutingMode.EXCLUDE_SELECTED_FROM_VPN &&
            packages.isNotEmpty()
        ) {
            rules +=
                packageRule(
                    packages = packages,
                    outbound = "direct"
                )
        }

        if (
            routing.siteEnabled &&
            routing.siteMode ==
                RoutingMode.EXCLUDE_SELECTED_FROM_VPN &&
            domains.isNotEmpty()
        ) {
            rules +=
                domainRule(
                    domains = domains,
                    outbound = "direct"
                )
        }

        if (
            routing.appEnabled &&
            routing.appMode ==
                RoutingMode.ONLY_SELECTED_VIA_VPN &&
            packages.isNotEmpty()
        ) {
            rules +=
                packageRule(
                    packages = packages,
                    outbound = "proxy"
                )
        }

        if (
            routing.siteEnabled &&
            routing.siteMode ==
                RoutingMode.ONLY_SELECTED_VIA_VPN &&
            domains.isNotEmpty()
        ) {
            rules +=
                domainRule(
                    domains = domains,
                    outbound = "proxy"
                )
        }

        if (rules.isEmpty()) {
            return """
                {
                  "auto_detect_interface": true,
                  "final": "$finalOutbound"
                }
            """.trimIndent()
        }

        val rulesJson =
            rules.joinToString(",\n") {
                indentBlock(
                    it,
                    8
                )
            }

        return """
            {
              "auto_detect_interface": true,
              "default_domain_resolver": "dns-primary",
$ruleSetSection
              "rules": [
$rulesJson
              ],
              "final": "$finalOutbound"
            }
        """.trimIndent()
    }

    private fun packageRule(
        packages: List<String>,
        outbound: String
    ): String {
        val packageJson =
            jsonArrayLines(
                packages,
                18
            )

        return """
            {
              "package_name": [
$packageJson
              ],
              "action": "route",
              "outbound": "$outbound"
            }
        """.trimIndent()
    }

    private fun domainRule(
        domains: List<String>,
        outbound: String
    ): String {
        val domainJson =
            jsonArrayLines(
                domains,
                18
            )

        return """
            {
              "domain": [
$domainJson
              ],
              "domain_suffix": [
$domainJson
              ],
              "action": "route",
              "outbound": "$outbound"
            }
        """.trimIndent()
    }

    private fun jsonArrayLines(
        values: List<String>,
        spaces: Int
    ): String {
        val indent =
            " ".repeat(spaces)

        return values.joinToString(",\n") {
            """$indent"${jsonEscape(it)}""""
        }
    }

    private fun indentBlock(
        value: String,
        spaces: Int
    ): String {
        val indent =
            " ".repeat(spaces)

        return value
            .lineSequence()
            .joinToString("\n") {
                indent + it
            }
    }

    private fun normalizeDomain(
        value: String
    ): String =
        value
            .trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .removePrefix("*.")
            .removePrefix(".")
            .removeSuffix(".")

    private fun jsonEscape(
        value: String
    ): String =
        buildString {
            value.forEach { character ->
                when (character) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (character.code < 0x20) {
                            append(
                                "\\u%04x".format(
                                    character.code
                                )
                            )
                        } else {
                            append(character)
                        }
                    }
                }
            }
        }
}
