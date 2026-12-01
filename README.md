# SubRunner

**یک برنامه‌ی واقعی اندروید برای جمع‌آوری، اعتبارسنجی و استفاده از کانفیگ‌های پروکسی (VLESS/VMess/Trojan/Shadowsocks/Hysteria2/TUIC/AnyTLS) با موتور رسمی sing-box.**

SubRunner is a real Android VPN client that imports publicly published proxy subscriptions, validates
every candidate with a genuine HTTPS probe **through the production engine**, keeps only verified
nodes and routes device traffic through the one you choose.

> A `PASSED` label in SubRunner means: *this exact node, as configured by the same code path that
> later carries your traffic, completed a real HTTPS request through the real sing-box engine on
> this device and this network, and then survived a bounded confirmation download.* It is a
> measurement, not a promise. Public configurations die quickly; the label expires.

---

## وضعیت فعلی / Current status

| مورد | وضعیت |
| --- | --- |
| Engine | sing-box `v1.14.6` (`a713aee`), built in CI from pinned source with gomobile `v0.1.13` |
| Build | GitHub Actions (`Android CI`) — see `docs/TEST_REPORT.md` for the last verified run |
| Signed APK | produced by CI; signed with the Android debug identity until an owner keystore is configured (`BUILD_INFO.txt` names the signer) |
| Device target | POCO X6 Pro `23122PCD1G`, Android 16 (API 36), arm64-v8a, unrooted |
| Tests on a physical device | **not performed by the agent** — see `docs/TEST_REPORT.md` |

Nothing in this repository is a mock: there is no fake engine, no simulated probe, no placeholder
button. If a feature cannot work, it is documented in `docs/LIMITATIONS.md` instead of being faked.

---

## چرا این پروژه

* **تأیید واقعی، نه ادعا.** سه مرحله: فیلتر TCP → پروب HTTPS واقعی از داخل موتور → تأیید با دانلود
  محدود (≤۲۵۶KB). تنها مرحله‌های ۲ و ۳ می‌توانند نود را `PASSED` کنند.
* **موتور رسمی.** `libbox.aar` از سورس pin‌شده‌ی sing-box در CI ساخته می‌شود؛ همان کد برای تستر و
  برای تونل دستگاه استفاده می‌شود.
* **جداسازی فرایندها.** رابط کاربری، `:vpn` و `:tester` سه فرایند جدا هستند. تستر هرگز VPN سیستمی
  نمی‌سازد و کشته‌شدنش تونل را قطع نمی‌کند.
* **حریم خصوصی پیش‌فرض.** لاگ‌ها پاک‌سازی می‌شوند، URL اشتراک رمزنگاری‌شده ذخیره می‌شود، هیچ
  ارسال داده‌ای به سرورهای خودمان وجود ندارد (چنین سروری وجود ندارد).
* **رابط دوزبانه.** فارسی (RTL) به‌صورت پیش‌فرض در دستگاه فارسی، و انگلیسی.

## نصب

1. آخرین اجرای موفق `Android CI` را باز کنید.
2. از بخش *Artifacts* فایل `SubRunner-universal-release.apk` (یا `-arm64-v8a-release.apk` برای
   دستگاه خودتان) و `SHA256SUMS.txt` را بگیرید.
3. در گوشی: تنظیمات ← نصب برنامه‌های ناشناس برای مرورگر/فایل‌منیجر را اجازه دهید، سپس APK را نصب کنید.
4. برنامه را باز کنید، اطلاعیه‌ی نخستین اجرا را بپذیرید، منابع را به‌روزرسانی و «تست نودها» را بزنید،
   سپس یکی از نودهای `PASSED` را وصل کنید.

اگر APK با هویت دیباگ اندروید امضا شده باشد (`BUILD_INFO.txt` این را می‌گوید)، برای
نصب روی دستگاه شخصی مشکلی ندارد، اما برای انتشار عمومی باید کلید مالک تنظیم شود
(`docs/RELEASE.md`).

## نقشه‌ی مستندات

| سند | محتوا |
| --- | --- |
| `docs/ARCHITECTURE.md` | لایه‌ها، فرایندها، جریان داده، چرا این ساختار |
| `docs/ASSUMPTIONS.md` | فرض‌های صریح و کارهایی که تأیید نشده‌اند |
| `docs/LIMITATIONS.md` | هر چیزی که این نسخه انجام **نمی‌دهد** |
| `docs/SECURITY.md` | مدل تهدید، کنترل‌ها، چه چیزی محافظت نمی‌شود |
| `docs/PRIVACY.md` | چه داده‌ای ذخیره می‌شود، کجا، و چقدر |
| `docs/COMPATIBILITY.md` | دستگاه‌ها، اندروید، پروتکل‌ها، برندها |
| `docs/SOURCES.md` | فهرست منابع و سیاست پذیرش میزبان |
| `docs/PROFILES.md` | پروفایل‌های OEM و گام‌های دستی |
| `docs/PERF.md` | بودجه‌ی عملکرد و انتظارات اندازه‌گیری |
| `docs/CATALOG_AUDIT.md` | بازبینی منابع پیش‌فرض در تاریخ ساخت |
| `docs/BUILD_PROVENANCE.md` | دقیقاً چه چیزی و با چه نسخه‌ای ساخته می‌شود |
| `docs/SPIKE.md` | بررسی‌های پیش از پیاده‌سازی و نتیجه‌شان |
| `docs/TEST_REPORT.md` | آنچه واقعاً تست شده و آنچه نشده |
| `docs/RELEASE.md` | امضا، نسخه‌گذاری، انتشار |
| `docs/THIRD_PARTY_NOTICES.md` | مجوزها و attribution |

## مجوز

GPL-3.0-or-later. `LICENSE` متن کامل است. SubRunner به SagerNet یا پروژه‌ی sing-box وابسته نیست و
از نام و نشان آن‌ها استفاده نمی‌کند؛ sing-box به‌عنوان کتابخانه مصرف می‌شود و اعلان‌های آن در
`docs/THIRD_PARTY_NOTICES.md` آمده است.

## ساخت از سورس

```bash
# فقط در CI (یا روی ماشینی با JDK 17، Go 1.26، NDK و Android SDK)
./native/build-libbox.sh            # می‌سازد libbox-build/libbox.aar
cp libbox-build/libbox.aar app/libs/libbox.aar
./gradlew :app:assembleRelease       # نیازمند متغیرهای امضا برای نسخه‌ی امضاشده
```

مالک این پروژه نیازی به این گام‌ها ندارد: خروجی آماده در Actions ساخته می‌شود.
