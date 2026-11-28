package ir.subrunner.health

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.util.Locale

enum class Severity { INFO, WARN, BLOCKER }

data class HealthItem(
    val id: String,
    val severity: Severity,
    val titleFa: String,
    val titleEn: String,
    val detailFa: String = "",
    val detailEn: String = "",
    val actionFa: String = "",
    val actionEn: String = "",
    val intentAction: String? = null,
    val component: String? = null,
)

data class HealthReport(
    val manufacturer: String,
    val model: String,
    val device: String,
    val androidRelease: String,
    val sdk: Int,
    val abi: String,
    val deviceClass: String,
    val isEmulator: Boolean,
    val batteryUnrestricted: Boolean,
    val notificationsEnabled: Boolean,
    val alwaysOnVpnPackage: String?,
    val privateDnsMode: String,
    val privateDnsHost: String?,
    val networkClass: String,
    val freeStorageMb: Long,
    val totalRamMb: Long,
    val profile: OemProfile?,
    val items: List<HealthItem>,
) {
    fun title(language: String): String = if (language == "fa") "$manufacturer $model" else "$manufacturer $model"

    val blockers: Int get() = items.count { it.severity == Severity.BLOCKER }
    val warnings: Int get() = items.count { it.severity == Severity.WARN }
}

/**
 * Read-only device health inspection plus a deterministic diagnosis of the most common reasons a
 * tunnel or a probe fails on unrooted Android devices. Every finding is informational; nothing here
 * changes system settings without the owner pressing the corresponding row.
 */
class DeviceHealth(
    private val context: Context,
    private val connectivity: ConnectivityManager?,
    private val profiles: OemProfiles,
) {

    fun inspect(profileOverride: String = "", deviceClassOverride: String = "AUTO"): HealthReport {
        val power = context.getSystemService(PowerManager::class.java)
        val activity = context.getSystemService(ActivityManager::class.java)
        val batteryUnrestricted = power?.isIgnoringBatteryOptimizations(context.packageName) == true
        val notifications = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val alwaysOn = runCatching {
            Settings.Secure.getString(context.contentResolver, "always_on_vpn_app")
        }.getOrNull()
        val privateDnsMode = runCatching {
            Settings.Global.getString(context.contentResolver, "private_dns_mode")
        }.getOrNull().orEmpty().ifBlank { "off" }
        val privateDnsHost = runCatching {
            Settings.Global.getString(context.contentResolver, "private_dns_specifier")
        }.getOrNull()

        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val model = Build.MODEL.replaceFirstChar { it.uppercase() }
        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val deviceClass = when {
            deviceClassOverride != "AUTO" -> deviceClassOverride
            (activity?.isLowRamDevice == true) -> "LOW"
            (activity?.memoryClass ?: 256) >= 320 -> "HIGH"
            else -> "MID"
        }

        val items = ArrayList<HealthItem>()
        if (!batteryUnrestricted) {
            items += HealthItem(
                id = "battery_restricted",
                severity = Severity.WARN,
                titleFa = "بهینه‌سازی باتری فعال است",
                titleEn = "Battery optimisation is active",
                detailFa = "اندروید ممکن است سرویس VPN را در پس‌زمینه متوقف کند.",
                detailEn = "Android may stop the VPN service in the background.",
                actionFa = "اجازه‌ی اجرای بدون محدودیت",
                actionEn = "Allow unrestricted battery use",
                intentAction = Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
            )
        }
        if (!notifications) {
            items += HealthItem(
                id = "notifications_off",
                severity = Severity.WARN,
                titleFa = "اعلان‌ها خاموش است",
                titleEn = "Notifications are disabled",
                detailFa = "وضعیت اتصال و خطاها دیده نمی‌شود.",
                detailEn = "Connection state and errors stay invisible.",
                actionFa = "باز کردن تنظیمات اعلان",
                actionEn = "Open notification settings",
                intentAction = Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            )
        }
        if (alwaysOn == "com.google.android.apps.authenticator2") {
            items += HealthItem(
                id = "always_on_other",
                severity = Severity.INFO,
                titleFa = "VPN همیشه‌روشن برای برنامه‌ی دیگری تنظیم شده",
                titleEn = "Always-on VPN is set to another app",
                actionFa = "تنظیمات VPN اندروید",
                actionEn = "Android VPN settings",
                intentAction = Settings.ACTION_VPN_SETTINGS,
            )
        }
        if (privateDnsMode == "hostname" && privateDnsHost != null) {
            items += HealthItem(
                id = "private_dns",
                severity = Severity.INFO,
                titleFa = "DNS خصوصی سیستمی فعال است",
                titleEn = "System private DNS is enabled",
                detailFa = "درخواست‌های DNS پیش از رسیدن به تونل رمزنگاری می‌شوند؛ در صورت خطای DNS این گزینه را بررسی کنید.",
                detailEn = "DNS is encrypted before reaching the tunnel; check this if resolution fails.",
                actionFa = "تنظیمات DNS خصوصی",
                actionEn = "Private DNS settings",
                intentAction = Settings.ACTION_WIRELESS_SETTINGS,
            )
        }
        val vpnConsent = runCatching { VpnService.prepare(context) }.getOrNull()
        if (vpnConsent != null) {
            items += HealthItem(
                id = "vpn_consent",
                severity = Severity.BLOCKER,
                titleFa = "اجازه‌ی VPN داده نشده",
                titleEn = "VPN consent has not been granted",
                detailFa = "بدون این اجازه، تونل ساخته نمی‌شود.",
                detailEn = "The tunnel cannot be created without it.",
                actionFa = "درخواست اجازه",
                actionEn = "Request consent",
            )
        }
        if (networkClass() == null) {
            items += HealthItem(
                id = "no_internet",
                severity = Severity.BLOCKER,
                titleFa = "اینترنت فعالی وجود ندارد",
                titleEn = "No active internet connection",
                actionFa = "تنظیمات شبکه",
                actionEn = "Network settings",
                intentAction = Settings.ACTION_WIRELESS_SETTINGS,
            )
        }
        val freeStorage = File(context.filesDir.absolutePath).usableSpace / (1024 * 1024)
        if (freeStorage in 0..200) {
            items += HealthItem(
                id = "low_storage",
                severity = Severity.WARN,
                titleFa = "فضای ذخیره‌سازی کم است",
                titleEn = "Low free storage",
                detailFa = "کمتر از ۲۰۰ مگابایت فضای آزاد.",
                detailEn = "Less than 200 MB free.",
            )
        }
        if (!abi.startsWith("arm64") && !abi.startsWith("armeabi")) {
            items += HealthItem(
                id = "unsupported_abi",
                severity = Severity.BLOCKER,
                titleFa = "معماری پردازنده پشتیبانی نمی‌شود",
                titleEn = "Unsupported CPU architecture",
                detailFa = "این نسخه فقط arm64-v8a و armeabi-v7a را پشتیبانی می‌کند.",
                detailEn = "This build only ships arm64-v8a and armeabi-v7a.",
            )
        }
        if (isEmulator()) {
            items += HealthItem(
                id = "emulator",
                severity = Severity.INFO,
                titleFa = "شبیه‌ساز شناسایی شد",
                titleEn = "Emulator detected",
                detailFa = "نتایج تست شبکه روی شبیه‌ساز معتبر نیستند.",
                detailEn = "Network test results are not representative on an emulator.",
            )
        }
        if (Build.VERSION.SDK_INT >= 30 && Build.VERSION.SDK_INT < 34) {
            items += HealthItem(
                id = "android_old",
                severity = Severity.INFO,
                titleFa = "نسخه‌ی اندروید قدیمی‌تر از هدف",
                titleEn = "Android version older than the target device",
                detailFa = "دستگاه هدف اندروید ۱۶ (API 36) است.",
                detailEn = "The reference device runs Android 16 (API 36).",
            )
        }

        val profile = profileOverride.takeIf { it.isNotBlank() }?.let { profiles.byId(it) }
            ?: profiles.forDevice(manufacturer, model)

        return HealthReport(
            manufacturer = manufacturer,
            model = model,
            device = Build.DEVICE,
            androidRelease = Build.VERSION.RELEASE ?: "",
            sdk = Build.VERSION.SDK_INT,
            abi = abi,
            deviceClass = deviceClass,
            isEmulator = isEmulator(),
            batteryUnrestricted = batteryUnrestricted,
            notificationsEnabled = notifications,
            alwaysOnVpnPackage = alwaysOn,
            privateDnsMode = privateDnsMode,
            privateDnsHost = privateDnsHost,
            networkClass = networkClass() ?: "",
            freeStorageMb = freeStorage,
            totalRamMb = totalRamMb(),
            profile = profile,
            items = items,
        )
    }

    fun networkClass(): String? {
        val manager = connectivity ?: return null
        val network = manager.activeNetwork ?: return null
        val capabilities = manager.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }

    fun openSettings(intentAction: String?) {
        if (intentAction == null) return
        runCatching {
            context.startActivity(
                Intent(intentAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openComponent(component: String?): Boolean {
        if (component.isNullOrBlank()) return false
        val parts = component.split("/")
        if (parts.size != 2) return false
        val intent = Intent().apply {
            setClassName(parts[0], parts[1].trimStart('.'))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.lowercase(Locale.ROOT).contains("emulator") ||
            Build.MODEL.contains("sdk_gphone") ||
            Build.HARDWARE.lowercase(Locale.ROOT).contains("goldfish")

    private fun totalRamMb(): Long {
        val activity = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        activity?.getMemoryInfo(info)
        return info.totalMem / (1024 * 1024)
    }
}
