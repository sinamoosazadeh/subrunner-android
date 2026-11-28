# Pre-implementation spikes

Each spike was a real question that had to be answered before writing code. The answer is what the
code now relies on.

## 1. Which engine, and how is it packaged?

**Question.** Ship a prebuilt third-party AAR, or build the official one from source?

**Finding.** `libbox.aar` is produced by the upstream `build.yml` with gomobile against
`experimental/libbox`, and merged per-ABI with `cmd/internal/merge_aar`. The Go module pins Go
`1.26.0` while the `Makefile` installs gomobile/gobind `v0.1.13`; the module's own `go.mod` mentions
`v0.1.12`. The Makefile wins because that is what upstream CI runs.

**Decision.** Build from the pinned commit in CI, verify the commit after `git clone`, verify the AAR
contents, and cache the result. No third-party prebuilt binary ever enters the build.

## 2. What API does libbox 1.14 actually expose?

**Question.** gRPC server or the old in-process API?

**Finding.** 1.14 is command-server based: `CommandServer(handler, platformInterface).start()`,
`startOrReloadService(config, OverrideOptions)`, `closeService()`, plus a `CommandClient` for status.
`OverrideOptions` exposes `autoRedirect`, `includePackage`, `excludePackage`.
`daemon/started_service.go` performs a full teardown/rebuild on reload, so a reload is a legitimate
"apply new config" primitive.

**Decision.** One `CommandServer` per process. The tester uses one per concurrent session; the VPN
uses exactly one.

## 3. How does DNS work on Android with a TUN inbound?

**Finding.** `dns_mode: hijack` with an empty `dns_address` makes the tun inbound answer DNS on its
own Inet4/Inet6 addresses. Android still needs a resolver advertised by `VpnService.Builder`, or
`getprop`-level resolution falls back to the physical network.

**Decision.** `dns_mode: hijack` in the config; the builder additionally advertises `1.1.1.1`
(and `2606:4700:4700::1111` when IPv6 is on) so queries enter the tunnel and are hijacked.

## 4. Does `VpnService.Builder` need a specific NDK / native code in the app?

**Finding.** No. The platform interface passes the TUN fd from `establish()` to libbox; the app module
contains no C/C++ sources, so AGP never invokes the NDK. That removed the `ndkVersion` pin from
`app/build.gradle.kts` and made the "NDK download dies mid-extract" CI failure irrelevant.

## 5. What exactly fails when gomobile binds?

Three real failures were found and fixed in CI, in order:

1. `platforms;android-37` does not exist — Android 16 platforms are versioned
   (`platforms;android-37.0/.1/.2`). Fixed with `compileSdkMinor`.
2. `-buildvcs=false` passed inside `-ldflags` makes the Go **linker** exit with
   "flag provided but not defined: -buildvcs". It is a `go build` flag: moved to `GOFLAGS`.
3. `with_naive_outbound` links a prebuilt C++ `libcronet.a` that needs a newer LLVM than NDK r27
   (`ld.lld: unknown relocation (315)`). Removed, since NaiveProxy is rejected by the parser anyway.

## 6. Can the agent verify a build locally?

**Answer: no.** The sandbox has no JDK, Go, Gradle or Android SDK, 2 vCPUs and 3 GB of RAM, and no
network access to Maven or the Android SDK repository. `gh run view --log` also fails there
(`EOF`), which is why the workflow publishes its build log to a dedicated `ci-logs` branch that can be
fetched with git.

Consequence: every compilation claim in this repository comes from a GitHub Actions run, and
`TEST_REPORT.md` records those runs by id.

## 7. Is there a public list worth shipping?

**Finding.** Yes, but volatile: of the 31 sources finally shipped, several documented paths had moved
and three repositories no longer exist. Every shipped URL was resolved through the GitHub API on
2026-11-28 (`CATALOG_AUDIT.md`), and four files were legitimately empty at that moment.

**Decision.** Ship only resolvable sources, seed them by region, disable regional groups by default,
and let the importer quarantine what stops working.
