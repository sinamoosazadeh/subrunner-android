# Performance

Budgets were chosen so that a mid-range phone (the reference POCO X6 Pro) stays responsive while a
run is in progress. Numbers below are **targets and limits from the code**, not measurements: the
agent could not run the app on hardware. Anything that is a measurement is marked as such in
`TEST_REPORT.md`.

## Import

| Item | Value | Where |
| --- | --- | --- |
| Max response size | 25 MB | `HttpFetcher.maxBytes` |
| Max candidates per source | 50 000 | `AppSettings.maxCandidatesPerSource` |
| Max URI length | 8 192 chars | `NodeUriParser.MAX_URI_LENGTH` |
| Max line length in a list | 8 KB | `ImportPipeline.MAX_LINE_LENGTH` |
| DB batch | 500 rows / transaction | `ImportPipeline.BATCH_SIZE` |
| Progress emission | ≤ 4 Hz | `PROGRESS_INTERVAL_MS = 250` |
| In-memory state | fingerprints of the current run only | `ImportPipeline.fingerprints` |

Design consequences: a 2 MB aggregate (the largest shipped source is ~4 MB) parses in one pass without
building a list of nodes; the database grows by unique fingerprints only, so re-importing the same
feed costs one `SELECT` per line and zero inserts.

## Testing

| Stage | Concurrency | Cost per node |
| --- | --- | --- |
| 1 TCP pre-check | 250 (configurable 32–512) | one TCP connect, 2.5 s timeout |
| 2 engine probe | pool of 2–6 engine sessions | one engine start/reload + one HTTPS request, 7 s timeout |
| 3 confirmation | same pool | probe + ≤256 KB download |

Wall-clock estimate for 3 000 candidates on a mid-range device with a 4-session pool: dominated by
failing nodes (7 s timeout each) — roughly 3 000/4 × 7 s ≈ 87 min worst case, and far less when most
fail fast at stage 1. This is why the per-run cap defaults to 3 000 and can be lowered to 100.

## Memory

| Component | Footprint |
| --- | --- |
| UI process | Room + Compose + Paging; node rows are decoded per page, not globally |
| engine session (`:tester`) | one sing-box instance per session; 2–6 concurrent by default |
| `:vpn` | one sing-box instance + gvisor stack; MTU 9000 to reduce per-packet overhead |
| import | one source payload (≤25 MB) plus the decoded text; no node accumulation |

## Battery

* The tunnel runs in a foreground service with a low-importance notification; no wake locks are held
  by SubRunner itself.
* Traffic counters are read from `/sys/class/net/<tun>/statistics` once per second — a 2-file read,
  no polling of the engine.
* Background work is WorkManager-gated: unmetered network, battery not low, ≥1 h interval, and capped
  per run.
