package com.nova.vpn

object SingBoxBaseConfigBuilder {

    fun build(
        proxyOutbound: String,
        routing: RoutingSettings = RoutingSettings(),
        detailedLogging: Boolean = false
    ): String {
        val logLevel =
            if (detailedLogging) {
                "debug"
            } else {
                "info"
            }

        val outbound =
            indentBlock(
                proxyOutbound,
                4
            )
        val countryCacheConfig = if (routing.excludedCountries.isNotEmpty()) """
              ,
              "experimental": {
                "cache_file": {
                  "enabled": true
                }
              }
        """ else ""

        return """
            {
              "log": {
                "level": "$logLevel",
                "timestamp": true
              },
              "dns": {
                "servers": [
                  {
                    "type": "udp",
                    "tag": "dns-primary",
                    "server": "77.88.8.8",
                    "server_port": 53,
                    "detour": "proxy-out"
                  },
                  {
                    "type": "udp",
                    "tag": "dns-secondary",
                    "server": "77.88.8.1",
                    "server_port": 53,
                    "detour": "proxy-out"
                  }
                ],
                "final": "dns-primary",
                "strategy": "prefer_ipv4"
              },
              "inbounds": [
                {
                  "type": "tun",
                  "tag": "tun-in",
                  "address": [
                    "172.19.0.1/30"
                  ],
                  "auto_route": true,
                  "strict_route": true,
                  "stack": "gvisor"
                },
                {
                  "type": "socks",
                  "tag": "healthcheck-in",
                  "listen": "127.0.0.1",
                  "listen_port": 20809
                }
              ],
              "outbounds": [
                {
                  "type": "selector",
                  "tag": "proxy",
                  "outbounds": [
                    "proxy-out"
                  ],
                  "default": "proxy-out"
                },
$outbound,
                {
                  "type": "direct",
                  "tag": "direct"
                }
              ],
              "route": ${SingBoxRoutingConfigBuilder.build(routing)}
$countryCacheConfig
            }
        """.trimIndent()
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
}
