# OEM profiles

Battery managers on Chinese OEM ROMs are the single most common reason a working tunnel "dies" after
a few minutes. SubRunner does not try to defeat them; it ships data-driven guidance and links to the
exact system screens.

## Format

Profiles are JSON in `app/src/main/assets/profiles/*.json` and are loaded at runtime, so a wrong step
can be fixed without an app release:

```json
{
  "id": "poco",
  "vendor": "xiaomi",
  "deviceClass": "MID",
  "titleEn": "…", "titleFa": "…",
  "stepsEn": ["…"], "stepsFa": ["…"],
  "components": ["com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"],
  "sources": ["https://dontkillmyapp.com/xiaomi"],
  "verified": false
}
```

`components` are opened with `startActivity` and fail safely when the ROM renamed or removed the
activity; the text steps remain authoritative.

## Shipped profiles

| id | vendor match | class | verified on a device |
| --- | --- | --- | --- |
| `poco` | xiaomi (POCO models) | MID | no |
| `samsung` | samsung | MID | no |
| `oppo` | oppo / realme | MID | no |
| `vivo` | vivo / iqoo | MID | no |
| `huawei` | huawei / honor | MID | no |
| `generic` | any | MID | n/a (AOSP guidance) |

`verified: false` means the steps were transcribed from the vendor documentation and community
references, not confirmed by the agent on that hardware. That is stated in the UI as well: the health
screen shows the profile title and steps without claiming they were tested.

## Selection

`DeviceHealth.inspect()` picks a profile by `Build.MANUFACTURER` (lower-cased substring match), with a
POCO-specific refinement on `Build.MODEL`, then falls back to `generic`. The owner can override the
profile and the device class (`LOW`/`MID`/`HIGH`) in Settings, which also drives tester concurrency
defaults.

## Device classes

| class | RAM hint (ActivityManager.memoryClass) | tester concurrency | session pool |
| --- | --- | --- | --- |
| LOW | low RAM device | 150 | 2 |
| MID | < 320 MB | 250 | 4 |
| HIGH | ≥ 320 MB | 320 | 6 |

These are starting points, tunable in Settings. The session pool is capped at 6 because each engine
session is a full sing-box instance.

## JIT permissions

SubRunner asks only when a feature needs it:

* notification permission — when the app is first opened (the tunnel notification is the only FGS
  surface);
* battery-optimisation exemption — from the health screen row, which opens the system dialog; never
  silently;
* VPN consent — the first time you press Connect (Android's own dialog).
