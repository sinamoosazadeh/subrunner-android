# Assumptions

Every assumption that shaped the implementation, and what would falsify it.

## Product

1. **Public subscription lists are the primary source.** The owner has no server, so the app is
   built around importing third-party lists, not around a single trusted server. *Falsified if* the
   owner later supplies their own subscription: nothing breaks, it is just one more source.
2. **The owner wants a measurement, not a ranking service.** `PASSED` is stored per node with a TTL
   and re-measured; there is no global score derived from other users' measurements, because there
   is no server to collect them.
3. **Persian is the primary language.** `values-fa` is complete; `values` (English) is the fallback.
   The language switch uses per-app locales, so it changes only SubRunner.
4. **The reference device is a POCO X6 Pro on Android 16.** OEM guidance therefore includes
   MIUI/HyperOS first, but no behaviour is hard-coded to that device.

## Technical

5. **sing-box `v1.14.6` is the baseline** (`a713aee3058f97f3facc98e85244a3e73c82dca1`). The pinned
   commit, gomobile version (`v0.1.13`, as pinned by the upstream `Makefile` target `lib_install`,
   which supersedes the `v0.1.12` in `go.mod`) and build tags are in `native/libbox.lock`.
   *Falsified if* upstream yanks the tag: the build then fails loudly on the commit check.
6. **gomobile requires JDK 17** and refuses to run otherwise; CI pins Temurin 17 for that reason and
   not because the app itself needs it (the app targets JVM 17).
7. **The runner image ships NDKs.** Downloading NDK r28 in CI repeatedly died mid-extraction, so the
   build uses an installed NDK (r27.3 preferred, r28 if preinstalled) and verifies the directory
   exists before exporting `ANDROID_NDK_HOME`. The app module contains no native sources, so AGP
   does not need a specific `ndkVersion`.
8. **`-buildvcs` is a `go build` flag, not a linker flag.** It is passed through `GOFLAGS`; putting it
   in `-ldflags` makes the Go linker exit with "flag provided but not defined: -buildvcs".
9. **Android 16 platform packages are versioned** (`platforms;android-37.1`, `-37.0`, `-37.2`).
   `platforms;android-37` does not exist; `compileSdkMinor` carries the minor version.
10. **TUN DNS hijack with an empty `dns_address` works** because sing-box answers on its own tun
    addresses (`protocol/tun/inbound.go`, 1.14.6). The Android builder additionally advertises
    `1.1.1.1` so the platform sends DNS into the tunnel instead of to the physical resolver.
11. **Engine sockets must be protected** (`VpnService.protect`) or the tunnel loops. The tester
    process has no VPN permission, so it relies on being outside any tunnel; the UI blocks starting a
    test while a tunnel is connected.
12. **A `urltest` outbound is acceptable failover.** It measures candidates inside the engine, which
    is both more accurate and cheaper than a UI-level retry loop.

## Data

13. **Free lists are hostile input.** Parsing is total (never throws), hosts are validated, private
    and loopback endpoints are rejected, and insecure-TLS nodes are stored but not tested unless the
    owner opts in.
14. **`Reality` and `insecure` are different things.** `insecure` (`allowInsecure=1`) is a downgrade
    and is badged; Reality with `pbk`/`sid` is normal and is not badged.
15. **UDP-based protocols cannot be probed by a TCP pre-check.** Hysteria2/TUIC skip stage 1 and go
    straight to an engine probe.

## Not assumed (explicitly)

* It is **not** assumed that any specific public source still exists tomorrow. Sources are seeded,
  enabled by region, and quarantined after repeated failures; the catalog snapshot date is recorded.
* It is **not** assumed that the owner's real configuration was ever available to the agent. The
  integration test that needs it is marked optional and skipped when the secret is absent.
* It is **not** assumed that an APK built with the debug identity is a release build. CI labels that
  are signed with the Android debug identity (`BUILD_INFO.txt` in the artifact names the signer),
  and `RELEASE.md` explains what is missing.
