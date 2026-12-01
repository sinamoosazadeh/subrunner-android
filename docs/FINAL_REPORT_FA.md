# گزارش نهایی SubRunner

> این سند برای مالک پروژه نوشته شده است. هر عدد و هر ادعای «تأیید شده» در آن به یک شناسهٔ اجرای
> واقعی در GitHub Actions یا به یک فایل موجود در همین مخزن وصل است. هر چیزی که اجرا نشده، در بخش
> «تأیید نشده» فهرست شده و به‌عنوان تأییدشده ارائه نمی‌شود.

- مخزن: `sinamoosazadeh/subrunner-android` (عمومی)
- شاخهٔ کار: `arena/817e6fb4-subrunner-android`
- آخرین کامیت تأییدشده: `261986c` — اجرای `46601715890` (Android CI) و `46601715728` (Parser stress)
- دستگاه هدف: POCO X6 Pro `23122PCD1G` — Android 16 (API 36)، arm64-v8a، بدون روت
- تاریخ گزارش: ۲۰۲۶-۱۱-۲۸ (UTC)

## ۱. خلاصهٔ اجرایی

یک اپلیکیشن کامل اندروید (Kotlin + Compose + Material 3) ساخته شد که سابسکریپشن‌ها را وارد
می‌کند، نودها را پارس و پاک‌سازی می‌کند، آن‌ها را از طریق موتور واقعی sing-box تست می‌کند و نودهای
تأییدشده را در یک تونل TUN واقعی وصل می‌کند. موتور از سورس پین‌شدهٔ رسمی در CI ساخته می‌شود و در
هر دو مسیر «تست» و «VPN» دقیقاً همان پیاده‌سازی `ProxyEngine` استفاده می‌شود.

نتیجهٔ CI در آخرین اجرا: **سبز کامل** — موتور ساخته شد، ۲۰ تست JVM بدون خطا پاس شد، سه APK
امضاشده ساخته و بازرسی شد، و `SHA256SUMS.txt` تولید شد.

اندازه: ۶۷ فایل Kotlin، حدود ۱۰٫۵ هزار خط کد در `app/src/main`، بدون `TODO`/`FIXME` و بدون
استاب یا موتور تقلبی در مسیرهای تولید.

## ۲. چه چیزی ساخته شد

| بخش | وضعیت در کد |
| --- | --- |
| موتور | `libbox.aar` از sing-box `v1.14.6` (کامیت `a713aee`)، Go `1.26.11`، gomobile `v0.1.13`، در CI با `native/build-libbox.sh` و از روی `native/libbox.lock` |
| یک موتور برای دو مسیر | `engine/ProxyEngine` + `engine/LibboxEngine`، مصرف‌شده هم توسط `:tester` و هم توسط `:vpn` |
| فرایندها | UI، `:vpn` (فقط TUN، بدون listener روی loopback)، `:tester` (قابل‌توقف؛ لغو تست فقط `:tester` را می‌کشد) |
| تعیین PASSED | مرحلهٔ ۰ استاتیک → ۱ فیلتر TCP → ۲ پروب واقعی HTTPS از داخل موتور به `cp.cloudflare.com/generate_204` و `gstatic.com/generate_204` → ۳ تأیید با دانلود ≤۲۵۶KB |
| پارسر | vless/vmess/trojan/ss/ss2022/hysteria2/tuic v5/anytls (+ socks5/http اختیاری)، Clash YAML، sing-box JSON، متا-سورس مارک‌داون؛ رد صریح XHTTP/SSR/Juicity/Snell/Mieru/MTProto/TUIC v4/NaiveProxy با کد دلیل |
| ذخیره‌سازی | Room (WAL) + DataStore، Paging 3، WorkManager، خروجی/ورودی کاتالوگ |
| امنیت | `security/Redactor`، لاگ‌های کران‌دار و پاک‌شده، `network_security_config`، عدم ارسال هیچ داده‌ای به سرور شخص ثالث |
| UI | فارسی/انگلیسی کامل با RTL، صفحات Home/Sources/Import/Passed/Results/Connection/Health/Settings/Logs |
| کاتالوگ | ۳۱ منبع، همه در تاریخ ۲۰۲۶-۱۱-۲۸ با GitHub API بررسی شدند (`docs/CATALOG_AUDIT.md`) |
| CI | `.github/workflows/android-ci.yml` (Engine → App → Publish logs) و `parser-stress.yml` |

## ۳. چه چیزی واقعاً تأیید شد

| ادعا | سند |
| --- | --- |
| sing-box پین‌شده به `libbox.aar` کامپایل می‌شود و هر دو `libbox.so` و بایندینگ‌های Java را دارد (۲۱۰ کلاس) | اجرای `46601715890`، job = Engine |
| `llvm-strip` نقاط ورود JNI را حذف نمی‌کند (۱۲۶۰ نماد `Java_io_nekohasekai_libbox_*` باقی می‌ماند) | همان اجرا، مرحلهٔ Strip |
| ۲۰ تست JVM با ۰ خطا پاس می‌شوند (`tests=20 failures=0 errors=0 skipped=0`، `RESULT: PASS`) | همان اجرا، job = App |
| اپ کامپایل و لینk می‌شود و APKها با طرح امضای v2 تأیید می‌شوند | همان اجرا، مرحلهٔ Inspect |
| `package=ir.subrunner.app`، `minSdk 26`، `targetSdk 36`، ساخت با SDK 37 | همان اجرا، `aapt2 dump badging` |
| `lib/arm64-v8a/libbox.so` و `lib/armeabi-v7a/libbox.so` داخل APK هستند | همان اجرا، `unzip -l` |
| `dist/` دقیقاً شامل سه APK با نام‌های خواسته‌شده + `SHA256SUMS.txt` + `BUILD_INFO.txt` است | همان اجرا، مرحلهٔ Collect artifacts |
| کمپین پارسر با ۲۵۰٬۰۰۰ ورودی ساختگی بدون استثنا و به‌صورت قطعی اجرا می‌شود | اجرای `46601715728` |

هش‌های SHA-256 همان اجرا (از `SHA256SUMS.txt` خودش):

```
de26c616a81ac8d5a12bd7fd0d323e051f27bf28c8ee8fa13256e1bc028f2bce  SubRunner-arm64-v8a-release.apk
dbf6a171e63bb9d148dcb23be4273ec68ad33895e29ca0fa4b8c15a81c6cab64  SubRunner-armeabi-v7a-release.apk
1f09e6b85c95d94d9359c07e76289ccdd85ecc53417814cdbc6127a9e32375e5  SubRunner-universal-release.apk
```

> این هش‌ها مال همان بیلد هستند؛ هر اجرای تازه `SHA256SUMS.txt` خودش را می‌سازد و همان معتبر است.

## ۴. چه چیزی تأیید نشده (صادقانه)

1. **اجرا روی دستگاه واقعی انجام نشده.** عامل هوش مصنوعی به POCO X6 Pro دسترسی ندارد. نصب،
   بازشدن اپ، رفتار رابط کاربری و مصرف باتری روی گوشی شما آزموده نشده است.
2. **تونل واقعی آزموده نشده.** بالا آمدن TUN، عبور ترافیک، سوییچ Wi-Fi ↔ داده و شمارنده‌های
   ترافیک نیاز به سخت‌افزار دارند.
3. **هیچ پروبی روی نود واقعی اجرا نشده.** منطق PASSED واقعی است و از طریق موتور انجام می‌شود، اما
   هیچ کانفیگی هرگز در اختیار پروژه قرار نگرفت (و نباید در چت عمومی یا مخزن قرار بگیرد). تست
   سرتاسری `EngineE2ETest` فقط زمانی اجرا می‌شود که خودتان URI را روی دستگاه خودتان بدهید.
4. **تست رابط کاربری (instrumentation) وجود ندارد** و روی دستگاه اجرا نشده است.
5. **امضا با کلید مالک انجام نشده:** سه APK فعلی با هویت دیباگ اندروید امضا شده‌اند. روی گوشی
   خودتان نصب می‌شوند، اما برای انتشار عمومی و آپدیت پایدار باید کلید خودتان را تنظیم کنید.
   (`BUILD_INFO.txt` داخل artifact می‌گوید کدام هویت استفاده شده است: `CN=Android Debug` با
   اثر انگشت گواهی `2b5f06…a18d`.)
6. **رفتار سازنده‌های گوشی (HyperOS) مشاهده نشده**؛ فقط مستند شده است.

## ۵. چطور APK را بگیرید و نصب کنید

1. GitHub → تب **Actions** → آخرین اجرای سبز **Android CI** → بخش **Artifacts** →
   `subrunner-apks` را دانلود کنید.
2. داخل آن `SubRunner-arm64-v8a-release.apk` را انتخاب کنید (برای POCO X6 Pro کوچک‌ترین و
   مناسب‌ترین است؛ نسخهٔ `universal` هم کار می‌کند ولی ۱۳۹ مگابایت است).
3. فایل را روی گوشی باز کنید؛ نصب از منابع نامشخص را برای همین فایل اجازه دهید.
4. اولین اجرا: صفحهٔ اطلاعیهٔ اولیه → پذیرفتن → **Import** → **Start import** → سپس **Home** →
   **Test untested** → بعد از پیدا شدن نود PASSED → **Connect**.

اگر مرحلهٔ تست هیچ نود PASSED نداد و بیشتر خطاها `TCP_TIMEOUT` بود، مشکل از شبکه یا لیست است
نه از اپ؛ صفحهٔ Diagnosis همین را توضیح می‌دهد.

## ۶. کاری که فقط از شما برمی‌آید

| کار | چرا |
| --- | --- |
| ساخت کلید امضا و افزودن چهار Secret (دستورها در `docs/RELEASE.md`) | تا APK با امضای شما و قابل آپدیت باشد |
| نصب و اجرای چک‌لیست ۱۰ مرحله‌ای `docs/TEST_REPORT.md` | تنها راه تأیید دستگاه/TUN/OEM |
| در صورت تمایل، اجرای `EngineE2ETest` با URI خودتان روی گوشی خودتان | تأیید پروب واقعی، بدون اینکه کانفیگ وارد مخزن شود |

## ۷. محدودیت‌ها و ریسک‌های شناخته‌شده

- حجم APK زیاد است (۷۳ مگابایت برای arm64) چون خود `libbox.so` حدود ۷۰ مگابایت است؛ نتیجهٔ
  ابزارهای با تگ‌های gvisor/quic/wireguard/utls/ssh/tailscale و ... است. `llvm-strip` تغییری در
  اندازه ایجاد نکرد چون فایل از پیش بدون بخش دیباگ است.
- AGP 9 علاوه بر دو ABI موردنظر، اسپلیت‌های خالی `armeabi/mips/mips64/riscv64` هم در
  `build/outputs` می‌سازد؛ CI فقط سه APK موردنیاز را منتشر می‌کند.
- پوشهٔ `docs/` شامل `LIMITATIONS.md` و `ASSUMPTIONS.md` است و هر فرض مهندسی را ثبت کرده است.

---

## VERIFIED

Engine: `libbox.aar` از sing-box `v1.14.6` ساخته و بازرسی شد (اجرای `46601715890`). ۲۰/۲۰ تست JVM
پاس شد. کامپایل، لینک، امضا (v2) و بسته‌بندی سه APK با نام‌های `SubRunner-universal-release.apk`،
`SubRunner-arm64-v8a-release.apk`، `SubRunner-armeabi-v7a-release.apk` به‌همراه `SHA256SUMS.txt` و
`BUILD_INFO.txt`. کمپین پارسر با ۲۵۰٬۰۰۰ ورودی (اجرای `46601715728`). همهٔ این‌ها با شناسهٔ اجرا و
لاگ منتشرشده در شاخهٔ `ci-logs` قابل بازبینی است.

## NOT VERIFIED

نصب و اجرا روی دستگاه واقعی، بالا آمدن تونل TUN، عبور ترافیک، سوییچ شبکه، PASSED از یک نود واقعی
(هیچ کانفیگی داده نشد)، تست رابط کاربری روی دستگاه، رفتار HyperOS، و امضا با کلید مالک. این موارد
بدون سخت‌افزار و بدون کلید/کانفیگ مالک قابل تأیید نبودند و هیچ‌کدام ادعا نمی‌شوند.

## DELIVERED

مخزن عمومی با ۶۷ فایل Kotlin (~۱۰٬۵۰۰ خط)، موتور واقعی ساخته‌شده در CI، پارسر کامل با کدهای رد،
تعیین PASSED واقعی، Room/DataStore/Paging/WorkManager، رابط فارسی/انگلیسی با RTL، کاتالوگ ۳۱ منبع
بررسی‌شده، دو ورک‌فلوی CI، سه APK امضاشده (هویت دیباگ) با `SHA256SUMS.txt` و `BUILD_INFO.txt`، و
مجموعهٔ کامل مستندات (`README`, `ARCHITECTURE`, `ASSUMPTIONS`, `LIMITATIONS`, `SECURITY`, `PRIVACY`,
`COMPATIBILITY`, `SOURCES`, `PROFILES`, `PERF`, `CATALOG_AUDIT`, `BUILD_PROVENANCE`, `SPIKE`,
`TEST_REPORT`, `RELEASE`, `THIRD_PARTY_NOTICES`, `LICENSE`).

## FINAL STATUS

**قابل نصب و کارکردی از نظر ساخت، اما تأییدشده روی دستگاه نه.** زنجیرهٔ ساخت و تست خودکار کامل و سبز
است؛ حلقهٔ باقی‌مانده فقط با نصب روی POCO X6 Pro و اجرای چک‌لیست ۱۰ مرحله‌ای بسته می‌شود. پیش از هر
انتشار عمومی، کلید امضای مالک باید تنظیم شود.
