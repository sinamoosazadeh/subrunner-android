# Catalog audit (2026-11-28)

Method: for every entry in `app/src/main/assets/catalog/sources.json` the repository was resolved
through the GitHub REST API (`repos/{owner}/{repo}` and `contents/{path}?ref={branch}`). Only entries
whose file existed at that branch on that date are shipped. Sizes below are the byte sizes the API
reported.

## Result: 31 of 31 shipped entries resolve

| id | path | size (bytes) |
| --- | --- | --- |
| `mehdirzfx-readme` | `mehdirzfx/v2ray-sub/README.md` | 97530 |
| `leon406-subs` | `Leon406/SubCrawler/sub/subs.txt` | 1513 |
| `openray-all` | `sakha1370/OpenRay/output/all_valid_proxies.txt` | 1576976 |
| `configforge-all` | `ShatakVPN/ConfigForge-V2Ray/configs/all.txt` | 158277 |
| `radikal-top100` | `0xRadikal/Free-v2ray-Configs/top100.txt` | 25616 |
| `barry-far-all` | `barry-far/V2ray-config/All_Configs_Sub.txt` | 2117359 |
| `matin-all` | `MatinGhanbari/v2ray-configs/subscriptions/v2ray/all_sub.txt` | 1223347 |
| `solispirit-all` | `SoliSpirit/v2ray-configs/all_configs.txt` | 4007866 |
| `roosterkid-raw` | `roosterkid/openproxylist/V2RAY_RAW.txt` | 16803 |
| `morpheus-reality` | `morpheusadam/v2ray-config/subs/bundles/reality.txt` | 3390333 |
| `morpheus-hy2` | `morpheusadam/v2ray-config/subs/bundles/hysteria2.txt` | 264258 |
| `miladtahanian` | `miladtahanian/V2RayCFGDumper/sub.txt` | 137364 |
| `hans-thomas` | `hans-thomas/v2ray-subscription/servers.txt` | 15942 |
| `mahdi0024` | `Mahdi0024/ProxyCollector/sub/proxies.txt` | 21794 |
| `psg-xray-mix` | `itsyebekhe/PSG/subscriptions/xray/mix` | 90844 |
| `portbased-vless` | `hamedcode/port-based-v2ray-configs/sub/vless.txt` | 1409111 |
| `portbased-vmess` | `hamedcode/port-based-v2ray-configs/sub/vmess.txt` | 799001 |
| `portbased-trojan` | `hamedcode/port-based-v2ray-configs/sub/trojan.txt` | 212925 |
| `portbased-ss` | `hamedcode/port-based-v2ray-configs/sub/ss.txt` | 257443 |
| `configforge-ir` | `ShatakVPN/ConfigForge-V2Ray/configs/ir/all.txt` | 75194 |
| `openray-iran` | `sakha1370/OpenRay/output/Iran_valid_proxies.txt` | 0 (file present but currently empty) |
| `mahsa-mci-sub2` | `mahsanet/MahsaFreeConfig/mci/sub_2.txt` | 0 (file present but currently empty) |
| `mahsa-mci-sub3` | `mahsanet/MahsaFreeConfig/mci/sub_3.txt` | 0 (file present but currently empty) |
| `mahsa-mci-sub4` | `mahsanet/MahsaFreeConfig/mci/sub_4.txt` | 0 (file present but currently empty) |
| `mixed-iran` | `youfoundamin/V2rayCollector/mixed_iran.txt` | 97896 |
| `igareck-black-mobile` | `igareck/vpn-configs-for-russia/BLACK_VLESS_RUS_mobile.txt` | 50380 |
| `igareck-white-mobile` | `igareck/vpn-configs-for-russia/Export/v2rayN_PC/Vless-Reality-White-Lists-Rus-Mobile-v2rayN.txt` | 6888 |
| `igareck-white-cidr` | `igareck/vpn-configs-for-russia/Export/v2rayN_PC/WHITE-CIDR-RU-checked-v2rayN.txt` | 1622 |
| `nomorewalls` | `peasoft/NoMoreWalls/list.txt` | 80060 |
| `proxy-pool` | `yy1588133/proxy-pool/v2ray.txt` | 209048 |
| `haiwanai` | `haiwanai/free-nodes/sub.txt` | 29880 |

## Entries that were dropped

These coordinates from earlier drafts do not resolve on GitHub as of the audit date, so they are not
shipped (a source that 404s on every run only produces noise):

| id | reason |
| --- | --- |
| `delta-all` | `repos/Delta-Kronecker/V2ray-Config` → 404 (repository not found) |
| `epodonios-all` | `repos/Epodonios/v2ray-configs` → 404 |
| `ebrasha-all` | `repos/ebrasha/free-v2ray-public-list` → 404 |
| `openray-iran-top100` | replaced by `output/Iran_valid_proxies.txt` (documented path had moved) |
| `solispirit-all` (old path) | replaced by `all_configs.txt` at the repository root |
| `psg-mix` (old path) | replaced by `subscriptions/xray/mix` |
| `miladtahanian` (old path) | replaced by `sub.txt` |
| `igareck-*` (old paths) | replaced by the current `Export/v2rayN_PC/*.txt` layout |
| `hans-thomas` | kept; `master/servers.txt` verified |

## Observations

* **Four files are empty right now** (`openray-iran`, `mahsa-mci-sub2/3/4`). They are kept because the
  projects publish into those paths daily; the importer records `SOURCE_EMPTY` and continues.
* **Freshness**: most aggregates had been pushed within hours of the audit, which is exactly why the
  TTL on `PASSED` matters — a list that was good at 10:00 may be dead by 16:00.
* **Two meta-sources** (`mehdirzfx/README.md`, `Leon406/SubCrawler/sub/subs.txt`) are indexes, not
  node lists. They are imported as *sources*, and only URLs that pass `UrlPolicy` (or that the owner
  consents to) are fetched.
* **No audit of contents.** Presence and size were verified, not the quality or legality of the
  entries inside. The import pipeline applies its own validation; the probe decides what is real.
* **Not verified from a network inside Iran.** Blocking behaviour differs per ISP; that is what
  `DeviceHealth` and the diagnosis rules are for.
