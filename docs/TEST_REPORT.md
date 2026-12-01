# Test report

Status: **verified through run `46601715890`** (commit `261986c`, `Android CI`, Engine + App +
Publish logs all green; `Parser stress` `46601715728` green). Every statement below is backed by a run id or by a file in this
repository; nothing is predicted. Claims that were not executed are collected in
[What is *not* verified](#what-is-not-verified).

## What is verified automatically

| Gate | Command | Where | What it proves | Last green |
| --- | --- | --- | --- | --- |
| Engine build | `native/build-libbox.sh` | `Android CI → Engine` | the pinned sing-box `v1.14.6` commit compiles into `libbox.aar` for arm64-v8a and armeabi-v7a | `46601715890` |
| AAR provenance | python zip inspection | `Android CI → Engine` | `classes.jar`, both `libbox.so`, `Libbox.class`, `PlatformInterface.class`, 210 `io/nekohasekai/libbox/*` classes exist | `46601715890` |
| Engine strip | `llvm-strip --strip-unneeded` + `llvm-nm -D` | `Android CI → Engine` | stripping does not remove the JNI entry points (1260 `Java_io_nekohasekai_libbox_*` symbols kept) | `46601715890` |
| JVM unit tests | `./gradlew testDebugUnitTest` | `Android CI → App` | 20 tests, 0 failures, 0 errors, 0 skipped | `46601715890` |
| APK build | `./gradlew assembleDebug assembleRelease` | `Android CI → App` | the app compiles, links the engine and signs | `46601715890` |
| APK inspection | `aapt2 dump badging`, `apksigner verify`, `unzip -l` | `Android CI → App` | `ir.subrunner.app`, minSdk 26, targetSdk 36, compiled against SDK 37, APK Signature Scheme v2 verified, `lib/*/libbox.so` present | `46601715890` |
| Release set | `Collect artifacts` | `Android CI → App` | `dist/` contains exactly `SubRunner-universal-release.apk`, `SubRunner-arm64-v8a-release.apk`, `SubRunner-armeabi-v7a-release.apk`, `SHA256SUMS.txt`, `BUILD_INFO.txt`; the step fails if any of the three is missing | `46601715890` |
| Parser campaign | `scripts/generate_parser_corpus.py` + `ParserStressTest` | `Parser stress` | 250,000 generated hostile inputs are classified deterministically without a throw | `46601715728` |

## Evidence from the last green App run

`ci-logs` branch, `log-app.log` of run `46601715890`:

```
=== unit test summary ===
tests=20 failures=0 errors=0 skipped=0
RESULT: PASS
=== dist ===
-rw-r--r--   1504 BUILD_INFO.txt
-rw-r--r--    296 SHA256SUMS.txt
-rw-r--r-- 73033700 SubRunner-arm64-v8a-release.apk
-rw-r--r-- 68476258 SubRunner-armeabi-v7a-release.apk
-rw-r--r--139175611 SubRunner-universal-release.apk
```

SHA-256 (same run, from `SHA256SUMS.txt`):

```
de26c616a81ac8d5a12bd7fd0d323e051f27bf28c8ee8fa13256e1bc028f2bce  SubRunner-arm64-v8a-release.apk
dbf6a171e63bb9d148dcb23be4273ec68ad33895e29ca0fa4b8c15a81c6cab64  SubRunner-armeabi-v7a-release.apk
1f09e6b85c95d94d9359c07e76289ccdd85ecc53417814cdbc6127a9e32375e5  SubRunner-universal-release.apk
```

`BUILD_INFO.txt` of the same run names the signer, which is what makes the signing status auditable
instead of implied:

```
signing: false (false = Android debug identity, replace with an owner keystore)
V2 Signer: certificate DN: C=US, O=Android, CN=Android Debug
V2 Signer: certificate SHA-256 digest: 2b5f06778eb7eb0543fe8e75d6c1f26f1c98ea4801bd6741f56a5557b651a18d
```

These hashes are of *that* commit's binaries; each new build produces its own
`SHA256SUMS.txt`, which is authoritative for its own run.

## Unit test coverage (JVM, no device)

| Test file | Asserts |
| --- | --- |
| `ConfigBuilderTest` | probe config listens on loopback only; VPN config has a TUN inbound and no loopback listener; ≥2 candidates produce a `urltest` group; a single candidate produces no `urltest`; outbound/FQDN/DNS detour tags are the node fingerprint tag; the remote resolver is pinned to the tunnel |
| `ParserTest` | VLESS+REALITY (32-byte X25519 key), VMess base64, SS2022 (32-byte PSK), Hysteria2, TUIC v5, AnyTLS, Trojan parse; XHTTP/SSR/Juicity/Snell/Mieru/MTProto/Naive/TUIC-v4 rejected with their own codes; opt-in SOCKS gating; loopback/private/link-local endpoints blocked; identical servers deduplicate by fingerprint; sing-box JSON outbounds map; Xray JSON not imported |
| `ParserStressTest` | total, deterministic classification over the generated corpus; accepted nodes have a host, a port in 1..65535 and a 64-hex fingerprint |

Five fixtures were corrected on 2026-11-28 after the first real test run (`46596601845`) failed them:
the REALITY sample carried a 34-byte public key, the SS2022 sample a 16-byte PSK for
`2022-blake3-aes-256-gcm` (needs 32), and the host-blocking samples used a non-UUID credential, so
they were rejected for the credential before the host gate ran. The parser was right; the fixtures
were wrong. At the same time `ConfigBuilder` was moved from positional `node-N` tags to stable
fingerprint tags, which is what `probeConfig` already used.

## What is *not* verified

* **No physical-device run.** The agent has no Android device and no arm64 emulator. Everything
  below marked "device" needs the owner.
* **No UI test.** Compose screens are not covered by instrumentation tests.
* **No tunnel test.** Bringing the TUN up, switching Wi-Fi↔cellular, routing real traffic and
  measuring throughput require hardware.
* **No probe against a real node.** PASSED is produced by a genuine HTTPS probe through the engine,
  but no probe has been executed against a real server: no configuration was ever supplied, and the
  probe path is exercised only through config validation plus the optional `EngineE2ETest`
  (skipped unless the owner passes `-Pandroid.testInstrumentationRunnerArguments.subrunner.e2e.uri`).
* **No OEM behaviour test.** Autostart/battery behaviour on HyperOS 2 / Android 16 is documented from
  vendor instructions, not observed.

## Manual check-list for the owner (10 minutes)

1. Install `SubRunner-arm64-v8a-release.apk`; the first screen must be the first-run notice.
2. Accept, open **Import**, press **Start import**. Progress must advance and the summary must show
   non-zero `unique`/`supported` and a list of rejection reasons.
3. Open **PASSED**. It will be empty before a test run — that is correct.
4. Open **Home**, press **Test untested**. Watch `tested/passed/confirmed` advance. Nodes only become
   PASSED if the real probe succeeded; if your network blocks everything, you get failure codes
   instead, which is the honest outcome.
5. Connect from **Home**. Android shows the VPN consent dialog; accept it. The notification appears.
6. Open a browser; traffic should flow. Open **Connection** and confirm the node label, candidate
   count and traffic counters move.
7. Switch Wi-Fi off (or on) and confirm the tunnel reconnects (`Reconnecting…` → `Connected`).
8. Press **Disconnect**; the notification disappears and traffic returns to the normal network.
9. Open **Health** and confirm the device fields match your phone and the OEM steps are shown.
10. Settings → **Export catalog** writes a file; **Import catalog** reads it back.

If step 4 produces zero PASSED nodes and the failure breakdown is dominated by `TCP_TIMEOUT`, that is
a network/list problem, not an app bug — the diagnosis screen says so.

## Run log

| Run | Workflow | Result | Notes |
| --- | --- | --- | --- |
| 46167777374 | ci-probe | success | proved Actions can build in this repository (workflow since removed) |
| 46168148150 | Android CI | failure | SDK step: `platforms;android-37` does not exist |
| 46168610470 | Android CI | failure | same SDK failure; build log published to `ci-logs` |
| 46168755529 | Android CI | failure | SDK fixed; NDK download died mid-extract |
| 46169105018 | Android CI | failure | engine link: `-buildvcs` passed inside `-ldflags` |
| 46169974166 | Android CI | failure | engine link: `libcronet.a` relocation needs newer LLVM (naive outbound) |
| 46170737918 | Android CI | partial | Engine green (libbox builds, provenance verified); App still failing |
| 46171155673 | Android CI | failure | 55 Kotlin compile errors |
| 46171786589 | Android CI | failure | 4 remaining compile errors in `ParserTest` |
| 46172052582 | Android CI | failure | main + test sources compile; test JVM died on a Maven Central `429` for Robolectric's native runtime (Robolectric removed, tests are pure JVM) |
| 46596601845 | Android CI | failure | tests executed for the first time: 20 run, 5 failed (fixtures + tag scheme, fixed above) |
| 46597213071 | Android CI | **success** | Engine + App + logs green: 20/20 tests, 6 signed release APKs, `SHA256SUMS.txt` |
| 46599343905 | Android CI | **success** | adds libbox strip + JNI symbol assertion; dist listing and SHA-256 now published into the log |
| 46600563265 | Android CI | **success** | dist reduced to the three spec-named APKs + `SHA256SUMS.txt` + `BUILD_INFO.txt` |
| 46600563334 | Parser stress | **success** | 250,000-case campaign green |
