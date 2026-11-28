# Third-party notices

SubRunner is licensed GPL-3.0-or-later (see `LICENSE`).

## Native engine — sing-box

* Project: sing-box — https://github.com/SagerNet/sing-box
* Version: v1.14.6, commit `a713aee3058f97f3facc98e85244a3e73c82dca1`
* Licence: GPL-3.0-or-later, **plus** an additional clause by the copyright holder forbidding any
  suggestion that a derivative is the official client or is endorsed by the project.
* How it is used here: compiled to `libbox.aar` in CI from the pinned source and consumed as a library
  through the generated `io.nekohasekai.libbox` bindings. SubRunner is an independent application: it
  uses no sing-box name, logo or icon, and presents itself as "powered by the sing-box engine" only in
  factual provenance text.
* Corresponding source: sing-box is fetched from its public repository at the exact commit above; the
  build script that produces the AAR is `native/build-libbox.sh` in this repository.

Because the engine is GPL-3.0-or-later, the combined work is distributed under the same licence, and
this repository is the complete corresponding source for the Android application part.

## Go dependencies of the engine

The AAR statically links the engine's Go dependencies (gvisor, quic-go, wireguard-go, utls,
tailscale, sing-tun, sing-quic, sing-mux, sing-shadowsocks, sing-vmess, sing-trojan, sing-anytls,
sing-hysteria2, sing-tuic, etc.). Their licences are the ones declared in the sing-box `go.mod`
(mostly GPL-3.0-or-later, MIT, BSD-3-Clause and Apache-2.0). They are not vendored in this repository;
they are resolved by Go at build time from the pinned module graph.

## Java / Kotlin libraries

| Library | Licence |
| --- | --- |
| AndroidX Core, AppCompat, Activity, Lifecycle, Navigation, Room, WorkManager, DataStore, Paging | Apache-2.0 |
| Jetpack Compose (UI, Material 3, Material Icons Extended) | Apache-2.0 |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Apache-2.0 |
| OkHttp | Apache-2.0 |
| ZXing core (`com.google.zxing`) | Apache-2.0 |
| SnakeYAML | Apache-2.0 |
| JUnit 4, Robolectric, AndroidX Test | EPL-1.0 / Apache-2.0 |

## Data and references

* OEM battery guidance is paraphrased from vendor documentation and https://dontkillmyapp.com; the
  per-profile `sources` field records the page each profile was derived from.
* Probe endpoints (`cp.cloudflare.com`, `www.gstatic.com`, `speed.cloudflare.com`) are operated by
  Cloudflare and Google respectively; SubRunner sends only the requests described in `PRIVACY.md`.
* The bundled catalog references third-party repositories; SubRunner claims no rights over their
  contents and does not redistribute them.

## Fonts and images

No custom fonts or images are bundled. The launcher and notification icons are vector drawables
authored for this project.
