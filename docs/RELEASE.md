# Release

## What CI produces

| Artifact | Contents | Size (run 46601715890) |
| --- | --- | --- |
| `SubRunner-universal-release.apk` | both ABIs in one APK | 139,175,611 B |
| `SubRunner-arm64-v8a-release.apk` | POCO X6 Pro / any arm64 device | 73,033,700 B |
| `SubRunner-armeabi-v7a-release.apk` | 32-bit ARM devices | 68,476,258 B |
| `SHA256SUMS.txt` | checksums of the three APKs above | — |
| `BUILD_INFO.txt` | commit, run id, signer DN and certificate SHA-256 | — |

All five are attached to the workflow run as the `subrunner-apks` artifact; on a `workflow_dispatch`
run with `publish_release: true` they are also attached to a GitHub Release.

The signing block of the last verified run (`46601715890`, commit `261986c`) is
`signing: false`, i.e. the three APKs are signed with the **Android debug identity**:
`CN=Android Debug`, certificate SHA-256
`2b5f06778eb7eb0543fe8e75d6c1f26f1c98ea4801bd6741f56a5557b651a18d`. They install
and run, but they are not store-quality and cannot be upgraded in place by a build signed with a
different key. Set the four secrets below and re-run to get owner-signed APKs.

The Engine job runs `llvm-strip --strip-unneeded` over `jni/*/libbox.so` and then asserts that the
JNI symbol table survived (`Java_io_nekohasekai_libbox_*`, 1260 symbols). Measured effect on arm64:
70,588,384 B before and after — the gomobile output carries no debug sections, so the ~70 MB engine
binary is as small as this toolchain produces. That single library is why the arm64 APK is 73 MB.

## Signing

| Situation | Signer | Suitable for |
| --- | --- | --- |
| `SUBRUNNER_KEYSTORE_BASE64` + passwords are set | **your** key | store-quality releases, stable updates |
| secrets absent | Android debug identity | side-loading on your own device only |

`BUILD_INFO.txt` inside the artifact states which identity was used and prints the signer
certificate SHA-256, so the filename never has to be trusted.

### Creating the release key (once, on any machine that has a JDK)

```bash
keytool -genkeypair -v \
  -keystore subrunner-release.p12 -storetype PKCS12 \
  -alias subrunner -keyalg RSA -keysize 4096 -validity 10950 \
  -dname "CN=SubRunner Owner"
base64 -w0 subrunner-release.p12 > subrunner-release.b64
```

Then add four repository secrets (`Settings → Secrets and variables → Actions`):

| Secret | Value |
| --- | --- |
| `SUBRUNNER_KEYSTORE_BASE64` | contents of `subrunner-release.b64` |
| `SUBRUNNER_KEYSTORE_PASSWORD` | keystore password |
| `SUBRUNNER_KEY_ALIAS` | `subrunner` |
| `SUBRUNNER_KEY_PASSWORD` | key password (same as keystore for PKCS12) |

Rules the workflow enforces:

* signing secrets are **ignored on `pull_request` events** (a fork cannot exfiltrate them),
* the keystore is written to `$RUNNER_TEMP` with `umask 077`,
* nothing is committed and nothing is printed,
* the keystore file is never uploaded as an artifact.

**Keep the keystore and its passwords somewhere safe (password manager + offline copy).** Losing it
means future builds cannot update an installed app without uninstalling it first.

## Versioning

`gradle.properties`:

```properties
subrunner.versionCode=1
subrunner.versionName=1.0.0
```

Bump `versionCode` for every build you install; Android refuses a downgrade.

## Installing on the phone

1. Download the APK on the phone (Actions → run → Artifacts, or the Release page).
2. Verify the checksum if you can:
   `sha256sum SubRunner-1.0.0-arm64-v8a-release.apk` and compare with `SHA256SUMS.txt`.
3. Open the file; allow "install unknown apps" for the app that opened it.
4. If an older SubRunner with a **different** signer is installed, uninstall it first.

## Optional end-to-end test with your own server

`app/src/androidTest/java/ir/subrunner/EngineE2ETest.kt` runs the **real** engine against **your**
configuration, on your own phone, and is skipped unless you pass the URI:

```bash
# phone connected over USB with debugging enabled; the URI never enters the repository
./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.subrunner.e2e.uri='vless://…'
```

It builds the probe config with the same `ConfigBuilder.probeConfig` path the tester uses, starts
libbox, performs the HTTPS probe and asserts the result. Only the status code, TTFB and fail code are
logged — never the URI. It is **not** part of CI: CI has no emulator and no access to your server, so
no claim is made that this test has been executed.

## What is deliberately not automated

* Publishing to Google Play (no account, no policy review, and public proxy lists are not
  Play-policy-friendly).
* Automatic updates: there is no update server. New versions are new APKs.
