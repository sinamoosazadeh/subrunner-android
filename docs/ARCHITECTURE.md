# Architecture

SubRunner is one Android application module (`:app`) with three OS processes and no server
component. Everything below is what the code actually does; where the code is weaker than the
statement, the weakness is listed in `LIMITATIONS.md`.

## Processes

| Process | Component | Owns | Never does |
| --- | --- | --- | --- |
| default (`ir.subrunner.app`) | `MainActivity`, `SubRunnerApp`, WorkManager | database, DataStore, HTTP(S) fetching, UI | creates a TUN device or a loopback proxy |
| `:vpn` | `SubRunnerVpnService` | the TUN device, the only engine instance that carries device traffic | reads the database, creates loopback listeners |
| `:tester` | `TesterService` (bound) | short-lived engine sessions with a loopback SOCKS5 inbound | creates a TUN device, touches user data |

Consequences that were designed in, not inherited:

* A tester crash cannot drop an active tunnel, and cancelling a test only tears down `:tester`.
* The VPN process holds no Room handle, so a database corruption cannot take the tunnel down.
* The UI can be swiped away while the tunnel keeps running (foreground service).

## Layers

```
features/*        Compose screens + one AppViewModel (manual DI, one instance per activity)
ui/*              theme, shared composables
data/*            repositories, settings, catalog, import pipeline, test orchestration, transfer
database/*        Room entities + DAOs (WAL, explicit migrations)
domain/*          Node, Hashing, ReasonCode, Sanitized — no Android imports
parser/*          URI, Clash YAML, sing-box JSON, meta-markdown parsers (total functions)
engine/*          PlatformInterface implementations, ConfigBuilder, OutboundMapper, Libbox engine
network/*         UrlPolicy, SsrfGuard, HttpFetcher (HTTPS-only, redirect-revalidated)
vpn/*             VpnService, platform interface, notification, cross-process controller
tester/*          probe runner, session pool, bound service, client
worker/*          WorkManager background refresh
security/*        Redactor, SecretStore (AndroidKeyStore AES-GCM)
health/*          device health, OEM profiles, diagnosis rules
```

`domain`, `parser`, `engine/ConfigBuilder`, `engine/OutboundMapper`, `network/UrlPolicy` and
`security/Redactor` are pure Kotlin/JVM and are covered by JVM unit tests. They are the parts where a
mistake silently produces a wrong `PASSED`, so they are testable without a device.

## Ingestion pipeline

```
source URL ── UrlPolicy.decide ──▶ HttpFetcher (validating DNS, manual redirects, 25 MB cap)
            │                       └─ conditional GET (ETag / Last-Modified)
            ▼
       ContentSniffer ──▶ META_MARKDOWN → MetaMarkdownParser → new Sources (dry-run first)
                       ├─▶ B64_LIST     → Base64Codec.decodeNested
                       ├─▶ CLASH_YAML   → ClashYamlParser (SnakeYAML safe constructor)
                       ├─▶ SINGBOX_JSON → SingBoxJsonParser → OutboundMapper.fromJson
                       └─▶ URI_LIST     → NodeUriParser per line
            ▼
   NodeSanity.check → Node (canonical, fingerprint) → 500-row transaction (ImportDao)
            ▼
   throttled progress (≤4 Hz) → Import screen + run counters
```

De-duplication is by SHA-256 over functional fields only (`domain/Hashing.kt`), so the same server
advertised under two names collapses into one node while still keeping both source links
(`node_source`), which is what the "seen in N sources" badge reads.

Memory: candidates are consumed as a `Sequence`/`lineSequence`, only 32-byte-prefixed fingerprints of
the current run are held in memory, and rows are flushed in 500-row transactions. A 100k-line feed
does not materialise as a list of Nodes.

## Verification pipeline

```
stage 0  static validation (parser + NodeSanity + host policy)          → never PASSED
stage 1  TCP reachability inside :tester (2.5 s, skipped for QUIC)      → never PASSED
stage 2  real engine session + HTTPS probe to cp.cloudflare.com/generate_204
         (fallback gstatic.com/generate_204), SOCKS5 with per-session random credentials
         → PASSED on a 204 with an empty body; redirects and HTML are PROBE_CAPTIVE
stage 3  confirmation: same session, ≤256 KB download sample            → confirmed = true
```

`stage 2`/`stage 3` results are the only writes that can set `node_state.status = 'PASSED'`
(`NodeRepository.recordTest`). The tester process reports the engine version with every result, so a
result produced by a different engine build is visible in the database.

Failures are typed (`FailCode`): `DNS_FAIL`, `TCP_TIMEOUT`, `TLS_FAIL`, `HANDSHAKE_TIMEOUT`,
`PROBE_BAD_STATUS`, `PROBE_CAPTIVE`, `ENGINE_REJECTED_CONFIG`, `PROBE_*`, `UNKNOWN`. They drive both
the diagnosis rules and the failure breakdown screen.

## Engine integration

* `LibboxBootstrap.ensure()` sets up libbox (`basePath`, `workingPath`, `fixAndroidStack`,
  `oomKillerEnabled`) once per process.
* `ConfigBuilder` produces the two documents the app ever runs:
  * *probe*: loopback SOCKS5 inbound with random credentials + one outbound (tester only),
  * *tunnel*: TUN inbound (gvisor stack) + 1..8 outbounds + `urltest` group when >1 (vpn only).
* `AndroidPlatformInterface` implements the default-interface monitor and interface table;
  `VpnTunPlatform` adds TUN creation and `VpnService.protect()` for every engine socket.
* Failover is engine-native: with two or more candidates the config contains a `urltest` outbound and
  the route final points at it, so sing-box switches servers when the active one degrades.

## Cross-process control

Both services are bound with `Messenger` (no exported components, no files, no ContentProviders).
Payloads are serialized `Node`/settings snapshots. State flows back as JSON snapshots:

```
UI ──MSG_CONNECT(candidates, options)──▶ :vpn ──MSG_STATE(VpnState)──▶ UI
UI ──MSG_TEST_BATCH(nodes, settings)──▶ :tester ──MSG_RESULT/MSG_PROGRESS/MSG_DONE──▶ UI
```

The VPN service also publishes traffic counters read from the TUN interface statistics, and reports
`upstream` (wifi/cell/ethernet) from `ConnectivityManager`.

## Storage

* Room 2.8.4, WAL, explicit migration list (no destructive fallback) — PASSED history must survive
  updates.
* Tables: `source`, `node`, `node_source`, `node_state`, `test_result`, `run`, `log_entry`.
* DataStore Preferences for settings (no cloud backup; excluded in `data_extraction_rules.xml`).
* Subscription URLs are encrypted with an AndroidKeyStore AES-256-GCM key (`enc:v1:` envelope).

## Failure containment

* Engine configuration is validated with `Libbox.checkConfig` before it is started; a rejection is
  reported as `ENGINE_REJECTED_CONFIG` and never as PASSED.
* `VpnService.onRevoke()` tears the tunnel down and publishes `IDLE` instead of pretending to be up.
* WorkManager jobs are constrained to unmetered networks, capped per run, and skipped while the
  tunnel is up.
