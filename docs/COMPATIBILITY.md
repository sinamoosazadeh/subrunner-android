# Compatibility

## Reference device

| Property | Value |
| --- | --- |
| Device | POCO X6 Pro `23122PCD1G` |
| OS | Android 16 (API 36), HyperOS/MIUI skin |
| CPU | arm64-v8a |
| Root | none |
| Expected artefacts | `SubRunner-arm64-v8a-release.apk` (preferred) or `SubRunner-universal-release.apk` |

## Android versions

* `minSdk 26` (Android 8.0) — required because the app uses `VpnService` + foreground service types and
  `NetworkInterface` statistics.
* `targetSdk 36` / `compileSdk 37.1`. Building against 37 requires the versioned platform package
  `platforms;android-37.1`.
* Where platform behaviour differs (foreground service types on 34+, `excludeRoute` on 33+), the code
  branches and the older path is implemented, not stubbed.

## CPU architectures

`arm64-v8a` and `armeabi-v7a` only. The native engine is not built for x86/x86_64, so emulators on
x86 hosts cannot run the app; `DeviceHealth` reports `unsupported_abi` instead of failing silently.

## Protocols

| Protocol | Import | Probe | Tunnel | Notes |
| --- | --- | --- | --- | --- |
| VLESS (+REALITY, WS, gRPC, HTTP, HTTPUpgrade) | yes | yes | yes | flow `xtls-rprx-vision` validated |
| VMess (incl. base64 JSON, WS, gRPC, HTTP) | yes | yes | yes | `alterId`/security preserved |
| Trojan (+TLS/REALITY, WS, gRPC) | yes | yes | yes | |
| Shadowsocks (incl. 2022 ciphers) | yes | yes | yes | plugin `obfs-local`/`v2ray-plugin` mapped |
| Hysteria2 | yes | yes | yes | QUIC: stage 1 skipped |
| TUIC v5 | yes | yes | yes | TUIC v4 (`token=`) rejected with `UNSUPPORTED_TUIC_V4` |
| AnyTLS | yes | yes | yes | |
| SOCKS5 / HTTP proxy | opt-in only | yes | yes | disabled by default (`OPT_IN_PROTOCOL_DISABLED`) |
| XHTTP, SSR, Juicity, Snell, Mieru, MTProto, WireGuard, Hysteria v1, NaiveProxy | rejected | — | — | each with its own reason code |

## Import formats

* Plain URI lists (one per line, `#` comments allowed)
* Base64-wrapped URI lists (nested base64 handled, bounded)
* Clash / Clash.Meta YAML (`proxies:` with `type` mapping)
* sing-box JSON (`outbounds:` array, or a bare array)
* Meta-source markdown (GitHub README style): a dry-run classifies extracted URLs into auto-allowed,
  consent-required and blocked before anything is fetched
* Xray-core JSON is detected and **not** imported (`UNSUPPORTED_FORMAT`) — its `settings` schema is
  not sing-box's.

## Known vendor quirks

* MIUI/HyperOS can stop a foreground service unless autostart and "no battery restrictions" are set;
  see `PROFILES.md`.
* Some carriers block plain DNS to arbitrary resolvers; `PRIVATE_DNS` and `DNS_FAIL` diagnoses cover
  the two common symptoms.
* Captive portals return 200 with HTML for `generate_204`; classified as `PROBE_CAPTIVE`.
