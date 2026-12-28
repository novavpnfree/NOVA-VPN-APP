# NOVA VPN

Android VPN client powered by sing-box/libbox. It aggregates the configured public
feeds, parses VLESS, VMess, Shadowsocks, Trojan, Hysteria2 and TUIC links supported
by the embedded profile parsers, removes duplicate entries, then builds a sing-box
URL-test group.

## Automatic server selection

- Refreshes the configured feeds when connecting and caches parsed candidates.
- Runs sing-box URL tests against candidate outbounds using HTTPS connectivity checks.
- Retests the active URL-test group every minute and switches when another outbound
  is healthier/faster or the current outbound stops working.
- Refreshes the local subscription cache periodically (WorkManager, hourly target).
- A reachable TCP port alone is not treated as proof that a proxy works.

A public feed can contain stale, malformed or unsupported entries. Such entries are
skipped; a failure in one feed does not prevent the other feeds from being used.

## Sources

- Pizduk sub
- VLESSFORU
- Pozor
- Free Nodes
- Pizduk whitelist
- Pizduk whitelist auto2
- V2RayAggregator
- NoMoreWalls

The source URLs are defined in `SubscriptionRepository.kt`.

## Build

Requires JDK 17, Android SDK 36, and Gradle 8.13 or newer:

```bash
gradle --no-daemon testDebugUnitTest assembleRelease
```

The build uses the prebuilt Android libbox artifact from
[singbox-libbox/libbox-android](https://github.com/singbox-libbox/libbox-android).

## APK

The latest published build is in
[GitHub Releases](https://github.com/novavpnfree/NOVA-VPN-APP/releases/latest).

## License

GNU GPL v3 or later. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
