# NOVA VPN

Android VPN client with automatic subscription import and server selection, powered by sing-box.

## What it does

- Imports only the eight subscription sources listed in `SubscriptionManager.kt`.
- Refreshes subscriptions in the background every hour through WorkManager.
- Decodes plain-text and Base64 subscription payloads.
- Parses VLESS, VMess, Trojan, Shadowsocks, Hysteria2 and TUIC links.
- Measures TCP connect latency, then verifies internet access through the VPN tunnel before declaring a server usable.
- Rechecks the tunnel every 60 seconds and tries another imported node after two consecutive failed health checks.
- Keeps subscription credentials in private app storage and disables Android backup.

A TCP handshake is only a preliminary latency check; it does not prove that proxy authentication works. The app therefore performs a separate tunnel connectivity check before reporting a successful connection.

## Included sources

1. Pizduk sub — https://raw.githubusercontent.com/PizdukMod/PizdukVPN/main/suB.auto2
2. VLESSFORU — https://sub.vlessfo.ru/vlessforu/working_configs.txt
3. Pozor — https://pozor.bond/sub/8ka8lwpfuf8r
4. Free Nodes — https://raw.githubusercontent.com/free-nodes/v2rayfree/main/sub
5. Pizduk whitelist — https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl
6. Pizduk whitelist auto2 — https://raw.githubusercontent.com/PizdukMod/PizdukVPN/refs/heads/main/wl.auto2
7. V2RayAggregator — https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt
8. NoMoreWalls — https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt

## Network settings

- IPv4 and IPv6 can be enabled independently; at least one family must stay enabled.
- App split tunneling: selected apps through VPN or selected apps direct.
- Domain split routing: selected domains through VPN or selected domains direct.
- The app requests notification permission and offers the Android battery-optimization exemption prompt for more reliable background operation.

## Build

Requires JDK 17, Android SDK Platform 36 and Gradle 9.5.0.

```bash
gradle :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Open-source notices

The protocol profile parsing, sing-box configuration construction and Android sing-box PlatformInterface service are adapted from [pingwin](https://github.com/scripchenko/pingwin), licensed under GPL-3.0-or-later. The upstream copyright and license terms are preserved in this repository. The sing-box Android library is provided by [singbox-libbox/libbox-android](https://github.com/singbox-libbox/libbox-android).

NOVA VPN is an independent project and is not affiliated with the upstream projects or with the providers of the subscription feeds.

## Privacy

NOVA VPN downloads the eight configured subscription URLs and performs connectivity checks against Cloudflare and Google connectivity-check endpoints. It does not send imported credentials to a NOVA VPN server. Subscription URLs themselves may return third-party server endpoints and credentials; only import subscriptions that you trust.
