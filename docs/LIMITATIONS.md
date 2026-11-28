# Limitations

This list is deliberately blunt. Anything here is a real limitation of the current build, not a
TODO that will silently disappear.

## Behavioural limitations

1. **Testing is blocked while the tunnel is up.** The `:tester` process has no VPN permission, so its
   engine sockets cannot be `protect()`ed. Running probes while the device-wide tunnel is connected
   would route the probe traffic back into the tunnel. The UI refuses to start a run and says why.
2. **UDP is not verified.** The probe is HTTP(S) over TCP. A node whose TCP path works but whose UDP
   path is filtered will be marked PASSED and will pass UDP traffic poorly. `WARN_UDP_UNPROBED`
   exists in the reason-code set for this, but no UDP test is claimed.
3. **Throughput is a bounded sample, not a benchmark.** Confirmation downloads ≤256 KB through
   `speed.cloudflare.com`. `kbps` is a coarse ordering signal, not a measurement of peak speed.
4. **Failover is `urltest`, not a health daemon.** If every candidate dies, the tunnel stays up and
   traffic fails; the engine will not invent a working server. The UI reports the error.
5. **No split tunnelling UI.** `include_package`/`exclude_package` are supported by the config
   builder and the engine, but there is no per-app picker screen yet. The VPN process accepts an
   exclusion list in `VpnRuntimeOptions`, unused by the UI.
6. **One subscription export format.** Export/import is a JSON document of `rawUri` values (which
   contain credentials). Clash/YAML export is not implemented.
7. **Category/region tags come from the catalog, not from geolocation.** A node in an "IR" list is
   not verified to be in Iran.
8. **No ping/latency graph over time.** Each node keeps the last 10 test results; there is no
   long-term history screen.
9. **Language coverage is two locales.** Persian and English only; other locales fall back to
   English, and RTL is inherited from the locale.
10. **The diagnosis engine is rule-based.** It only reasons from facts the app observed (health
    report, engine state, failure codes). It cannot see router, ISP or server-side configuration.

## Platform limitations

11. **No root, no VPS, no desktop.** Nothing in the build path requires them; nothing in the app
    uses them either. Features that would need root (TProxy, per-UID routing outside `VpnService`)
    are absent by design.
12. **Always-on VPN is the user's decision.** SubRunner does not enable it silently; if the user
    enables it in Android settings, traffic is blocked while the tunnel is down (Android behaviour).
13. **Battery behaviour is not controllable from an app.** OEM autostart/battery managers can kill
    the tunnel; `PROFILES.md` documents the manual steps and `DeviceHealth` links to the settings
    screens.
14. **Emulators are not representative.** Network results on an emulator are labelled as such in the
    health report and are not evidence about a real device.

## Build limitations

15. **The APK is produced by CI, not by the agent's sandbox.** The agent's environment has no JDK,
    Go, Gradle or Android SDK, and cannot compile Kotlin. Compilation is verified only by the GitHub
    Actions runs recorded in `TEST_REPORT.md`.
16. **Release signing depends on owner-supplied secrets.** Without them the release variant is signed
    with the debug identity and is *not* publishable to a store (installable side-loaded, yes).
17. **A physical-device test has not been performed by the agent.** No claim of device validation is
    made; `TEST_REPORT.md` states exactly what is verified and how the owner can verify the rest.
