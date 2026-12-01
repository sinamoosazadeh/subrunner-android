# Build provenance

Everything that ends up inside the APK, and where it came from.

## Native engine

| Item | Value |
| --- | --- |
| Project | sing-box (`github.com/SagerNet/sing-box`) |
| Version | `v1.14.6` |
| Commit | `a713aee3058f97f3facc98e85244a3e73c82dca1` (verified in CI, build fails otherwise) |
| Go | `1.26.11` |
| gomobile / gobind | `v0.1.13` (as pinned by the upstream `Makefile` target `lib_install`) |
| NDK | r28 preferred, r29 accepted, whichever the runner provides (verified to exist) |
| `-androidapi` | 24 |
| Java package | `io.nekohasekai` (package `io.nekohasekai.libbox`) |
| Native library name | `box` (`libbox.so`) |
| ABIs | `arm64-v8a`, `armeabi-v7a` |
| Build tags | `with_gvisor,with_quic,with_wireguard,with_utls,with_clash_api,with_usbip,with_openvpn,with_openconnect,badlinkname,tfogo_checklinkname0,with_tailscale,ts_omit_{logtail,ssh,drive,taildrop,webclient,doctor,capture,kube,aws,synology,bird}` |
| Deliberately omitted | `with_naive_outbound` — NaiveProxy is rejected at parse time (`UNSUPPORTED_NAIVE`) and that tag is the only one that links the prebuilt C++ cronet blob (`libcronet.a`), which needs a newer LLVM than NDK r27 ships |
| Linker flags | `-X github.com/sagernet/sing-box/constant.Version=v1.14.6 -X runtime.godebugDefault=multipathtcp=0,tlssha1=1,tlsunsafeekm=1 -s -w -buildid= -checklinkname=0` |
| `go build` flags | `-trimpath`, `-buildvcs=false` (passed via `GOFLAGS`, never through `-ldflags`) |
| Output | `libbox.aar` (merged from per-ABI AARs with `cmd/internal/merge_aar`) |

The exact lock file is `native/libbox.lock`; the build script is `native/build-libbox.sh`; the CI
cache key is `hashFiles('native/libbox.lock', 'native/build-libbox.sh')`, so changing any pinned value
intentionally rebuilds the engine.

## AAR verification performed in CI

* `classes.jar` present
* `jni/arm64-v8a/libbox.so` and `jni/armeabi-v7a/libbox.so` present (sizes printed to the build log)
* `io/nekohasekai/libbox/Libbox.class` and `PlatformInterface.class` present
* the AAR is uploaded as the `libbox-aar` artifact, which the app job downloads into `app/libs/`

## Android build

| Item | Value |
| --- | --- |
| JDK | Temurin 17 |
| Gradle | 9.7.0 (wrapper, committed) |
| AGP | 9.3.1 |
| Kotlin | 2.4.10, KSP 2.3.10 |
| compileSdk | 37 (`platforms;android-37.1`, `compileSdkMinor = 1`) |
| targetSdk / minSdk | 36 / 26 |
| Application id | `ir.subrunner.app` |
| BuildConfig | `SING_BOX_VERSION`, `SING_BOX_COMMIT`, `BUILD_CHANNEL` |
| Outputs | `SubRunner-universal-release.apk`, `SubRunner-arm64-v8a-release.apk`, `SubRunner-armeabi-v7a-release.apk`, `SHA256SUMS.txt`, `BUILD_INFO.txt` |
| Signer | the owner keystore when its secrets exist, otherwise the Android debug identity — recorded in `BUILD_INFO.txt` with the certificate SHA-256 |

## Third-party Java/Kotlin dependencies

Resolved from Maven Central / Google Maven; the full set is in `gradle/libs.versions.toml` with
explicit versions (no dynamic versions). Licences are listed in `THIRD_PARTY_NOTICES.md`.

## Reproducibility notes

* Pinned: engine commit, Go version, gomobile version, Gradle wrapper, every dependency version.
* Not pinned: the runner image (Ubuntu 24.04 GitHub-hosted), the NDK patch level actually used (the
  chosen directory is printed in the build log), and the JDK patch level.
* The APK is not bit-for-bit reproducible; provenance is established by the commit + lock files + the
  build log attached to every run.
