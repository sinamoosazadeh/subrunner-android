# Test report

Status: **in progress**. This file is updated with real run ids and outcomes; nothing here is
predicted. A claim without a run id is not a claim of verification.

## What is verified automatically

| Gate | Command | Where | What it proves |
| --- | --- | --- | --- |
| Engine build | `native/build-libbox.sh` | `Android CI → Engine` | the pinned sing-box commit compiles into a working `libbox.aar` for arm64-v8a and armeabi-v7a |
| AAR provenance | python zip inspection | `Android CI → Engine` | `classes.jar`, both `libbox.so`, `Libbox.class`, `PlatformInterface.class` exist |
| JVM unit tests | `./gradlew testDebugUnitTest` | `Android CI → App` | parsers, config builder, redactor, URL policy, paging source behave as specified |
| APK build | `./gradlew assembleDebug assembleRelease` | `Android CI → App` | the app compiles, links the engine and signs |
| APK inspection | `aapt2 dump badging`, `apksigner verify`, `unzip -l` | `Android CI → App` | package id, sdk levels, signer, native libs present in the APK |
| Parser campaign | `scripts/generate_parser_corpus.py` + `ParserStressTest` | `Parser stress` | N synthetic hostile inputs are classified without a throw, deterministically |

## Unit test coverage (JVM, no device)

| Test file | Asserts |
| --- | --- |
| `ConfigBuilderTest` | probe config listens on loopback only; VPN config has a TUN inbound and no loopback listener; ≥2 candidates produce a `urltest` group; DNS remote resolver is pinned to the tunnel |
| `ParserTest` | VLESS+REALITY, VMess base64, SS2022, Hysteria2, TUIC v5, AnyTLS, Trojan parse; XHTTP/SSR/Juicity/Snell/Mieru/MTProto/Naive/TUIC-v4 rejected with their own codes; opt-in SOCKS gating; loopback/private/link-local endpoints blocked; identical servers deduplicate by fingerprint; sing-box JSON outbounds map; Xray JSON not imported |
| `ParserStressTest` | total, deterministic classification over the generated corpus; accepted nodes have a host, a port in 1..65535 and a 64-hex fingerprint |

## What is *not* verified

* **No physical-device run.** The agent has no Android device and no emulator with an arm64 image.
  Everything below marked "device" would need the owner.
* **No UI test.** Compose screens are not covered by instrumentation tests.
* **No tunnel test.** Bringing the TUN up, switching Wi-Fi↔cellular, and measuring real traffic
  requires hardware.
* **No probe against a real node.** The probe path is exercised only through the engine's config
  validation and the optional `EngineE2ETest` (skipped unless the owner supplies a URI on their own
  machine).
* **No OEM behaviour test.** Autostart/battery behaviour on HyperOS is documented, not observed.

## Manual check-list for the owner (10 minutes)

1. Install `SubRunner-*-arm64-v8a-release.apk`; the first screen must be the first-run notice.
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
| 46167777374 | ci-probe | success | verified Actions can build in this repository (workflow since removed) |
| 46168148150 | Android CI | failure | SDK step: `platforms;android-37` does not exist |
| 46168610470 | Android CI | failure | same SDK failure; build log published to `ci-logs` |
| 46168755529 | Android CI | failure | SDK fixed; NDK download died mid-extract |
| 46169105018 | Android CI | failure | engine link: `-buildvcs` passed inside `-ldflags` |
| 46169974166 | Android CI | failure | engine link: `libcronet.a` relocation needs newer LLVM (naive outbound) |
| (current) | Android CI | see below | compile + APK verification |

The "current" row is replaced with the concrete id and outcome as soon as the run finishes; the
conclusion at the top of this file always reflects the last known state.
