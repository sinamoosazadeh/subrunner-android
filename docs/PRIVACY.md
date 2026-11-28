# Privacy

SubRunner has no server, no account and no telemetry. Everything it knows stays on the device.

## Data stored on the device

| Data | Where | Why | Retention |
| --- | --- | --- | --- |
| Node specifications (host, port, credentials) | Room `node.specJson` | to connect and to re-test | until the node disappears from every source, or the user deletes it |
| Node state (PASSED, latency, TTL, streaks) | Room `node_state` | the PASSED list and failover ordering | overwritten on each test; stale after the TTL |
| Test results | Room `test_result` | last 10 results per node, failure breakdown | trimmed to 10 per node |
| Sources (URL, ETag, status) | Room `source` | conditional GET, health badges | until removed |
| Settings | DataStore Preferences | behaviour | until changed |
| Logs | Room `log_entry` | troubleshooting | 2 000 rows, redacted, clearable |
| Subscription URL ciphertext | Room (encrypted column) | encrypted at rest | same as settings |

Not stored: your IP address, your location, which apps you open, DNS queries, traffic contents, or a
device identifier. There is no advertising ID access and no analytics SDK.

## Network traffic the app itself makes

1. **Source fetches** — HTTPS GET to the subscription URL (and its declared mirror) when you tap
   refresh, or from the background refresh worker (unmetered networks only).
2. **Probes** — HTTPS GET to `https://cp.cloudflare.com/generate_204` (fallback
   `https://www.gstatic.com/generate_204`) **through the candidate node**, and a ≤256 KB download
   from `https://speed.cloudflare.com/__down?bytes=262144` for confirmation.
3. **Nothing else.** No health endpoint of ours exists.

Those two probe hosts see the exit IP of the node being tested, exactly as any connectivity check
would. If that is unacceptable, testing can simply not be run; imported nodes then stay `NEW`.

## Permissions and what they are for

| Permission | Purpose |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | fetching sources, probing, reporting the upstream network class |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | keeping the tunnel alive with a visible notification |
| `POST_NOTIFICATIONS` | the ongoing tunnel notification (optional; the tunnel still works without it) |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | opens the system dialog the owner can accept to stop the OEM from killing the tunnel |
| `BIND_VPN_SERVICE` (declared by the platform demon) | the system binds the VPN service; consent is requested by Android itself |

No location, camera, microphone, contacts, SMS or storage permissions. No `QUERY_ALL_PACKAGES`.

## Backup

`android:allowBackup="false"`, and both `backup_rules.xml` and `data_extraction_rules.xml` exclude the
database and the DataStore file, so node credentials are never uploaded to Google's backup service
or copied by device transfer.

## Exported catalog files

`Settings → Export catalog` writes a JSON document containing `rawUri` values, i.e. working
credentials for your own nodes. It is written to app-private storage and shared only through a
FileProvider when you explicitly send it somewhere. Treat that file as a secret; `SECURITY.md` says
the same thing in stronger words.

## Deleting data

* `Clear logs` deletes the log table.
* Deleting a node removes the node, its state, its test results and its source links.
* Clearing storage for SubRunner (Android settings) or uninstalling removes everything, including the
  Keystore key.
