package ir.subrunner.health

import ir.subrunner.vpn.VpnPhase
import ir.subrunner.vpn.VpnState

/**
 * Deterministic diagnosis rules.
 *
 * Inputs are only facts the app actually observed (health report, last VPN state, last test run
 * counters). No rule guesses: each item names the evidence it was derived from.
 */
data class DiagnosisInput(
    val health: HealthReport?,
    val vpn: VpnState,
    val lastFailCodes: Map<String, Long> = emptyMap(),
    val passedCount: Long = 0,
    val ttlHours: Int = 24,
    val engineVersion: String = "",
)

data class DiagnosisItem(
    val code: String,
    val severity: Severity,
    val titleFa: String,
    val titleEn: String,
    val bodyFa: String,
    val bodyEn: String,
)

object Diagnosis {

    fun diagnose(input: DiagnosisInput): List<DiagnosisItem> {
        val out = ArrayList<DiagnosisItem>()
        val health = input.health

        if (health != null) {
            if (health.items.any { it.id == "vpn_consent" }) {
                out += DiagnosisItem(
                    code = "VPN_CONSENT",
                    severity = Severity.BLOCKER,
                    titleFa = "اجازه‌ی VPN داده نشده است",
                    titleEn = "VPN consent missing",
                    bodyFa = "اندروید پیش از ساخت تونل باید اجازه بگیرد. دکمه‌ی «اتصال» این اجازه را درخواست می‌کند.",
                    bodyEn = "Android must grant VPN consent before a tunnel can be created.",
                )
            }
            if (!health.batteryUnrestricted) {
                out += DiagnosisItem(
                    code = "BATTERY",
                    severity = Severity.WARN,
                    titleFa = "محدودیت باتری ممکن است تونل را ببندد",
                    titleEn = "Battery restrictions may close the tunnel",
                    bodyFa = "برای اتصال پایدار، SubRunner را از بهینه‌سازی باتری مستثنا کنید.",
                    bodyEn = "Exempt SubRunner from battery optimisation for a stable tunnel.",
                )
            }
            if (health.privateDnsMode == "hostname") {
                out += DiagnosisItem(
                    code = "PRIVATE_DNS",
                    severity = Severity.INFO,
                    titleFa = "DNS خصوصی سیستمی روشن است",
                    titleEn = "System private DNS is on",
                    bodyFa = "اگر نام‌ها حل نمی‌شوند اما اتصال برقرار است، DNS خصوصی را موقتاً خاموش کنید.",
                    bodyEn = "If names fail to resolve while the tunnel is up, disable private DNS temporarily.",
                )
            }
        }

        val vpn = input.vpn
        when (vpn.phase) {
            VpnPhase.ERROR.name -> out += DiagnosisItem(
                code = "VPN_ERROR",
                severity = Severity.BLOCKER,
                titleFa = "اتصال ناموفق بود",
                titleEn = "Connection failed",
                bodyFa = "موتور گزارش داد: ${vpn.error.ifBlank { "خطای نامشخص" }}",
                bodyEn = "The engine reported: ${vpn.error.ifBlank { "unknown error" }}",
            )
            VpnPhase.CONNECTED.name -> {
                if (!input.engineVersion.isBlank() && input.engineVersion != vpn.engineVersion) {
                    out += DiagnosisItem(
                        code = "ENGINE_MISMATCH",
                        severity = Severity.WARN,
                        titleFa = "نسخه‌ی موتور اتصال با نسخه‌ی تست تفاوت دارد",
                        titleEn = "Running engine differs from the tester engine",
                        bodyFa = "اتصال با ${vpn.engineVersion} و تست با ${input.engineVersion} انجام شده است.",
                        bodyEn = "Connected with ${vpn.engineVersion}, tested with ${input.engineVersion}.",
                    )
                }
            }
            else -> Unit
        }

        val failures = input.lastFailCodes
        if (failures.isNotEmpty()) {
            val dominant = failures.maxByOrNull { it.value }
            if (dominant != null) {
                out += when (dominant.key) {
                    "DNS_FAIL" -> DiagnosisItem(
                        "DNS_FAIL",
                        Severity.WARN,
                        "بیشتر تست‌ها در مرحله‌ی DNS شکست خوردند",
                        "Most tests failed at DNS",
                        "شبکه‌ی شما ممکن است درخواست‌های DNS را مسدود کند؛ سرور DNS دیگری از تنظیمات انتخاب کنید.",
                        "Your network may block DNS; try another resolver in Settings.",
                    )
                    "TCP_TIMEOUT" -> DiagnosisItem(
                        "TCP_TIMEOUT",
                        Severity.WARN,
                        "بیشتر تست‌ها در اتصال TCP شکست خوردند",
                        "Most tests failed at TCP",
                        "اغلب سرورهای عمومی بسته شده‌اند. منبع دیگری اضافه کنید یا منطقه را تغییر دهید.",
                        "Most public servers are dead. Add another source or change the region.",
                    )
                    "TLS_FAIL", "REALITY_FAIL" -> DiagnosisItem(
                        "TLS_FAIL",
                        Severity.WARN,
                        "بیشتر تست‌ها در TLS/REALITY شکست خوردند",
                        "Most tests failed at TLS/REALITY",
                        "ممکن است شبکه‌ی شما TLS را بازرسی کند یا گواهی سرور اشتباه باشد.",
                        "Your network may inspect TLS, or the server certificate is wrong.",
                    )
                    "PROBE_CAPTIVE", "PROBE_BAD_STATUS" -> DiagnosisItem(
                        "CAPTIVE",
                        Severity.WARN,
                        "پاسخ پروب توسط شبکه دستکاری شده است",
                        "Probe responses are being intercepted",
                        "صفحه‌ی ورود یا پروکسی شبکه پاسخ ۲۰۴ واقعی را جایگزین می‌کند.",
                        "A captive portal or network proxy is replacing the 204 response.",
                    )
                    "ENGINE_REJECTED_CONFIG" -> DiagnosisItem(
                        "ENGINE_REJECTED",
                        Severity.INFO,
                        "موتور برخی پیکربندی‌ها را رد کرد",
                        "The engine rejected some configurations",
                        "این نودها با نسخه‌ی فعلی موتور ناسازگارند و PASSED نمی‌شوند.",
                        "Those nodes are incompatible with the current engine and are never marked PASSED.",
                    )
                    else -> DiagnosisItem(
                        "FAILURES",
                        Severity.INFO,
                        "شکست‌های مکرر در آخرین اجرا",
                        "Repeated failures in the last run",
                        "کد غالب: ${dominant.key} (${dominant.value} مورد)",
                        "Dominant code: ${dominant.key} (${dominant.value} cases)",
                    )
                }
            }
        }

        if (input.passedCount == 0L) {
            out += DiagnosisItem(
                code = "NO_PASSED",
                severity = Severity.WARN,
                titleFa = "هنوز نودی PASSED نشده است",
                titleEn = "No node has PASSED yet",
                bodyFa = "ابتدا منابع را به‌روزرسانی و سپس تست را اجرا کنید. تا زمانی که یک پروب واقعی HTTPS از موتور موفق نشود، هیچ نودی PASSED نمی‌شود.",
                bodyEn = "Refresh sources, then run a test. Nothing is marked PASSED until a real HTTPS probe through the engine succeeds.",
            )
        }

        if (out.isEmpty()) {
            out += DiagnosisItem(
                code = "OK",
                severity = Severity.INFO,
                titleFa = "مشکلی شناسایی نشد",
                titleEn = "No problem detected",
                bodyFa = "دستگاه، مجوزها و آخرین اجراها سالم به نظر می‌رسند.",
                bodyEn = "Device, permissions and recent runs look healthy.",
            )
        }
        return out.sortedBy { it.severity.ordinal * -1 }
    }
}

/** Device health read model used by the UI layer. */
fun deviceSummary(report: HealthReport): String =
    "${report.manufacturer} ${report.model} · ${report.androidRelease} (API ${report.sdk}) · ${report.abi}"
