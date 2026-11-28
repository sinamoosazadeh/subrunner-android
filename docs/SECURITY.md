# Security

## What SubRunner protects

| Asset | Protection |
| --- | --- |
| Subscription credentials (UUIDs, passwords, tokens) | stored only in the app-private Room database; subscription URLs are additionally encrypted with an AndroidKeyStore AES-256-GCM key (`enc:v1:` envelope) |
| Logs | every entry passes `Redactor` before the insert: proxy URIs, UUIDs, 32+ char hex/base64 tokens, `key=value` secrets and IPv4 literals are masked |
| Backup / device transfer | the database and DataStore are excluded in `data_extraction_rules.xml` and `backup_rules.xml`; `allowBackup=false` |
| Cross-process traffic control | only bound `Messenger` channels between UI / `:vpn` / `:tester`; both services are `android:exported="false"` |
| Engine configuration integrity | every generated document is validated by the engine itself (`Libbox.checkConfig`) before it is started |
| Subscription fetching | HTTPS only, no custom ports, no IP literals, redirects re-validated per hop, DNS answers validated against private ranges (SSRF guard), 25 MB cap |

## Threat model

**In scope.**

* A malicious or compromised subscription source (arbitrary text, huge lines, hostile YAML/JSON with
  anchors, base64 bombs). Mitigations: total parsers with reason codes, size and nesting limits,
  safe YAML constructor, per-line length limits, fingerprint de-duplication.
* A hostile *node* that is really a loopback/private/metadata address (SSRF against the device).
  `HostValidator`/`NodeSanity` reject loopback, private, CGNAT, link-local and unspecified targets and
  classify them with explicit codes.
* Network-level interference with the probe (captive portal, transparent proxy). The probe requires a
  204 with an empty body, forbids redirects and rejects HTML bodies.
* Another app on the device reading SubRunner's data. Android app sandboxing plus the exclusions above.

**Out of scope.**

* The proxy operator. Whoever runs the server you connect to can observe connection metadata and, by
  design, the traffic itself. The first-run notice says so before anything is imported.
* A rooted or otherwise compromised device.
* Malicious firmware / OEM "security" apps with elevated privileges.
* Physical access to an unlocked device.

## Deliberate non-features

* No telemetry, no analytics, no crash reporting, no account, no server. There is no SubRunner
  backend to attack.
* No writing to system-wide settings (HTTP proxy, always-on VPN). The engine is explicitly started
  with `autoRedirect = false` and `setSystemProxyEnabled` is a no-op.
* No root shell, SSH, SFTP or bridge functionality: the platform interface refuses those calls
  (`usePlatformShell = false`, `lookupSFTPServer`/`readSystemSSHHostKey` throw).
* No insecure-TLS node is tested unless the owner opts in; when imported they are stored but badged
  and excluded from testing.

## Supply chain

* `libbox.aar` is built in CI from a pinned upstream commit, and the build fails if the checked-out
  commit differs from `native/libbox.lock`.
* AAR contents are verified after the build: `classes.jar`, `jni/arm64-v8a/libbox.so`,
  `jni/armeabi-v7a/libbox.so`, `io/nekohasekai/libbox/Libbox.class`.
* The engine's own licence carries an additional clause from the upstream author requiring no
  affiliation claims; SubRunner therefore never presents itself as an official sing-box client and
  does not use its name or icon.
* No credentials, keystores or node URIs are committed. Release signing material is supplied only
  through GitHub Actions secrets and is refused on `pull_request` events.

## Handling of secrets in this repository

The agent that wrote this code never received the owner's configuration or keystore. The redacted
fragment that appears in the specification is not treated as a valid credential anywhere. An optional
end-to-end test reads `SUBRUNNER_E2E_VLESS_URI` from the environment and is skipped when it is
absent; it never prints the URI.
