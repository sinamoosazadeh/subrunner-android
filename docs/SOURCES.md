# Sources

The bundled catalog lives in `app/src/main/assets/catalog/sources.json` (metadata only, never
credentials). Every entry was resolved through the GitHub contents API on **2026-11-28**; the
commit-time audit for this build is in `CATALOG_AUDIT.md`.

## Admission rules

1. HTTPS only, no custom ports, no IP literals, no userinfo in the URL (`network/UrlPolicy.kt`).
2. Hosts must be on the allowlist (`raw.githubusercontent.com`, `github.com`, `cdn.jsdelivr.net`,
   `fastly.`, `gcore.`, `gitlab.com`, `codeberg.org`) or the owner must grant consent per host.
3. Relay/mirror prefixes, tokenised paths and look-alike domains (edit distance ≤ 2 from an
   allowlisted host) are refused.
4. A source that fails repeatedly is quarantined; its nodes stay, its score drops.

## Catalog

| id | tier | region | kind | file |
| --- | --- | --- | --- | --- |
| `mehdirzfx-readme` | META | GLOBAL | META_MARKDOWN | `mehdirzfx/v2ray-sub/main/README.md` |
| `leon406-subs` | META | GLOBAL | META_MARKDOWN | `Leon406/SubCrawler/main/sub/subs.txt` |
| `openray-all` | S | GLOBAL | URI_LIST | `sakha1370/OpenRay/main/output/all_valid_proxies.txt` |
| `configforge-all` | S | GLOBAL | URI_LIST | `ShatakVPN/ConfigForge-V2Ray/main/configs/all.txt` |
| `radikal-top100` | S | GLOBAL | URI_LIST | `0xRadikal/Free-v2ray-Configs/main/top100.txt` |
| `barry-far-all` | S | GLOBAL | URI_LIST | `barry-far/V2ray-config/main/All_Configs_Sub.txt` |
| `matin-all` | S | GLOBAL | URI_LIST | `MatinGhanbari/v2ray-configs/main/subscriptions/v2ray/all_sub.txt` |
| `solispirit-all` | S | GLOBAL | URI_LIST | `SoliSpirit/v2ray-configs/main/all_configs.txt` |
| `roosterkid-raw` | A | GLOBAL | URI_LIST | `roosterkid/openproxylist/main/V2RAY_RAW.txt` |
| `morpheus-reality` | A | GLOBAL | URI_LIST | `morpheusadam/v2ray-config/main/subs/bundles/reality.txt` |
| `morpheus-hy2` | A | GLOBAL | URI_LIST | `morpheusadam/v2ray-config/main/subs/bundles/hysteria2.txt` |
| `miladtahanian` | A | GLOBAL | URI_LIST | `miladtahanian/V2RayCFGDumper/main/sub.txt` |
| `hans-thomas` | A | GLOBAL | URI_LIST | `hans-thomas/v2ray-subscription/master/servers.txt` |
| `mahdi0024` | A | GLOBAL | URI_LIST | `Mahdi0024/ProxyCollector/master/sub/proxies.txt` |
| `psg-xray-mix` | A | GLOBAL | URI_LIST | `itsyebekhe/PSG/main/subscriptions/xray/mix` |
| `portbased-vless` | DERIVED | GLOBAL | URI_LIST | `hamedcode/port-based-v2ray-configs/main/sub/vless.txt` |
| `portbased-vmess` | DERIVED | GLOBAL | URI_LIST | `hamedcode/port-based-v2ray-configs/main/sub/vmess.txt` |
| `portbased-trojan` | DERIVED | GLOBAL | URI_LIST | `hamedcode/port-based-v2ray-configs/main/sub/trojan.txt` |
| `portbased-ss` | DERIVED | GLOBAL | URI_LIST | `hamedcode/port-based-v2ray-configs/main/sub/ss.txt` |
| `configforge-ir` | B | IR | URI_LIST | `ShatakVPN/ConfigForge-V2Ray/main/configs/ir/all.txt` |
| `openray-iran` | B | IR | URI_LIST | `sakha1370/OpenRay/main/output/Iran_valid_proxies.txt` |
| `mahsa-mci-sub2` | B | IR | URI_LIST | `mahsanet/MahsaFreeConfig/main/mci/sub_2.txt` |
| `mahsa-mci-sub3` | B | IR | URI_LIST | `mahsanet/MahsaFreeConfig/main/mci/sub_3.txt` |
| `mahsa-mci-sub4` | B | IR | URI_LIST | `mahsanet/MahsaFreeConfig/main/mci/sub_4.txt` |
| `mixed-iran` | B | IR | URI_LIST | `youfoundamin/V2rayCollector/main/mixed_iran.txt` |
| `igareck-black-mobile` | B | RU | URI_LIST | `igareck/vpn-configs-for-russia/main/BLACK_VLESS_RUS_mobile.txt` |
| `igareck-white-mobile` | B | RU | URI_LIST | `igareck/vpn-configs-for-russia/main/Export/v2rayN_PC/Vless-Reality-White-Lists-Rus-Mobile-v2rayN.txt` |
| `igareck-white-cidr` | B | RU | URI_LIST | `igareck/vpn-configs-for-russia/main/Export/v2rayN_PC/WHITE-CIDR-RU-checked-v2rayN.txt` |
| `nomorewalls` | B | CN | URI_LIST | `peasoft/NoMoreWalls/master/list.txt` |
| `proxy-pool` | B | CN | URI_LIST | `yy1588133/proxy-pool/main/v2ray.txt` |
| `haiwanai` | B | CN | URI_LIST | `haiwanai/free-nodes/main/sub.txt` |

Tiers: `META` (index of other feeds, never yields nodes directly), `S`/`A` (verified aggregates),
`B` (regional), `DERIVED` (re-published subsets, disabled by default), `CUSTOM` (owner-added).

## Mirrors

Declared mirrors are tried only after the primary URL fails:

* `configforge-all` → `https://cdn.jsdelivr.net/gh/ShatakVPN/ConfigForge-V2Ray@main/configs/all.txt`
* `nomorewalls` → `https://cdn.jsdelivr.net/gh/peasoft/NoMoreWalls@master/list.txt`
* `openray-all` → `https://cdn.jsdelivr.net/gh/sakha1370/OpenRay@main/output/all_valid_proxies.txt`

## Adding your own source

`Import → Source URL` or `Sources → add`. The URL is canonicalised, checked against the policy and
stored with an encrypted copy of the address. A private subscription URL never leaves the device

