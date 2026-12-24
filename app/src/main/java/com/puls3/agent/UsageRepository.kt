package com.puls3.agent

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

data class PermissionStatus(
    val usageAccessGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val deviceAdminActive: Boolean = false,
    val deviceOwnerActive: Boolean = false,
) {
    val grantedCount: Int
        get() = listOf(
            usageAccessGranted,
            ignoringBatteryOptimizations,
            deviceAdminActive || deviceOwnerActive,
        ).count { it }

    val allGranted: Boolean
        get() = grantedCount == 3
}

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val installDateMs: Long,
    val grantedPermissions: List<String> = emptyList(),
)

data class AppUsageInfo(
    val appName: String,
    val packageName: String,
    val usageTimeMs: Long,
    val lastTimeUsedMs: Long,
)

data class UsageSummary(
    val topApps: List<AppUsageInfo>,
    val totalUsageMs: Long,
    val startOfDayMs: Long,
    val queriedAtMs: Long,
)

private val SENSITIVE_CATEGORY_ORDER = listOf(
    "Camera",
    "Microphone",
    "Location",
    "Contacts",
    "Storage/Photos",
    "Phone",
    "SMS",
)

private val SENSITIVE_PERMISSION_LABELS: Map<String, String> = mapOf(
    // Camera
    "android.permission.CAMERA" to "Camera",
    // Microphone
    "android.permission.RECORD_AUDIO" to "Microphone",
    // Location
    "android.permission.ACCESS_FINE_LOCATION" to "Location",
    "android.permission.ACCESS_COARSE_LOCATION" to "Location",
    "android.permission.ACCESS_BACKGROUND_LOCATION" to "Location",
    // Contacts
    "android.permission.READ_CONTACTS" to "Contacts",
    "android.permission.WRITE_CONTACTS" to "Contacts",
    "android.permission.GET_ACCOUNTS" to "Contacts",
    // Storage / Photos
    "android.permission.READ_EXTERNAL_STORAGE" to "Storage/Photos",
    "android.permission.WRITE_EXTERNAL_STORAGE" to "Storage/Photos",
    "android.permission.READ_MEDIA_IMAGES" to "Storage/Photos",
    "android.permission.READ_MEDIA_VIDEO" to "Storage/Photos",
    "android.permission.READ_MEDIA_AUDIO" to "Storage/Photos",
    "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" to "Storage/Photos",
    // Phone
    "android.permission.READ_PHONE_STATE" to "Phone",
    "android.permission.CALL_PHONE" to "Phone",
    "android.permission.READ_CALL_LOG" to "Phone",
    "android.permission.WRITE_CALL_LOG" to "Phone",
    "android.permission.ADD_VOICEMAIL" to "Phone",
    "android.permission.USE_SIP" to "Phone",
    "android.permission.PROCESS_OUTGOING_CALLS" to "Phone",
    "android.permission.READ_PHONE_NUMBERS" to "Phone",
    "android.permission.ANSWER_PHONE_CALLS" to "Phone",
    // SMS
    "android.permission.SEND_SMS" to "SMS",
    "android.permission.RECEIVE_SMS" to "SMS",
    "android.permission.READ_SMS" to "SMS",
    "android.permission.RECEIVE_WAP_PUSH" to "SMS",
    "android.permission.RECEIVE_MMS" to "SMS",
)

internal fun resolveAppLabel(context: Context, packageName: String): String {
    val pm = context.packageManager
    return try {
        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
        pm.getApplicationLabel(appInfo).toString().ifBlank { packageName }
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
}

/**
 * Returns the most recently resumed foreground package in the last 60 seconds using
 * UsageStatsManager.queryEvents (no AccessibilityService required).
 */
fun getCurrentForegroundPackage(context: Context): String? {
    return try {
        val appContext = context.applicationContext
        val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 60_000L, now) ?: return null
        val event = UsageEvents.Event()
        val resumedEventType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_FOREGROUND
        }

        var latestPkg: String? = null
        var latestTs = -1L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == resumedEventType && event.timeStamp >= latestTs) {
                val pkg = event.packageName?.takeIf { it.isNotBlank() }
                if (pkg != null) {
                    latestPkg = pkg
                    latestTs = event.timeStamp
                }
            }
        }
        latestPkg
    } catch (_: Throwable) {
        null
    }
}

object TelemetryFormatters {
    fun formatDuration(durationMs: Long): String {
        val safeMs = durationMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        if (safeMs in 1L..999L) return "<1s"
        if (totalSeconds == 0L) return "0s"

        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m ${seconds.toString().padStart(2, '0')}s"
            else -> "${seconds}s"
        }
    }

    fun formatDate(timestampMs: Long): String {
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
        return Instant.ofEpochMilli(timestampMs)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
    }

    fun formatTime(timestampMs: Long): String {
        val formatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())
        return Instant.ofEpochMilli(timestampMs)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
    }

    fun formatShortTime(timestampMs: Long): String {
        val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        return Instant.ofEpochMilli(timestampMs)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
    }
}

class UsageRepository(private val context: Context) {

    private val appContext = context.applicationContext

    fun checkPermissions(): PermissionStatus {
        return PermissionStatus(
            usageAccessGranted = hasUsageAccess(),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(),
            deviceAdminActive = Puls3DeviceAdminReceiver.isAdminActive(appContext),
            deviceOwnerActive = Puls3DeviceAdminReceiver.isDeviceOwner(appContext),
        )
    }

    fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        }

        return if (mode == AppOpsManager.MODE_DEFAULT) {
            appContext.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    fun createUsageAccessIntent(): Intent {
        val packageSpecific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.fromParts("package", appContext.packageName, null)
        }
        return if (packageSpecific.resolveActivity(appContext.packageManager) != null) {
            packageSpecific
        } else {
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        }
    }

    @SuppressLint("BatteryLife")
    fun createBatteryOptimizationIntent(): Intent {
        val directRequest = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = "package:${appContext.packageName}".toUri()
        }
        return if (directRequest.resolveActivity(appContext.packageManager) != null) {
            directRequest
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun createDeviceAdminIntent(): Intent {
        return Puls3DeviceAdminReceiver.createAddAdminIntent(appContext)
    }

    suspend fun getLaunchableUserApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolvedActivities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val candidatePackages = LinkedHashSet<String>()
        for (resolveInfo in resolvedActivities) {
            val pkg = resolveInfo.activityInfo?.packageName ?: continue
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                candidatePackages += pkg
            }
        }
        // Always include Google Play Store and Settings if installed on the device.
        candidatePackages += ALWAYS_INCLUDE_PACKAGES

        val result = ArrayList<InstalledAppInfo>()
        for (packageName in candidatePackages) {
            val isExplicitlyIncluded = packageName in ALWAYS_INCLUDE_PACKAGES
            if (!isExplicitlyIncluded && pm.getLaunchIntentForPackage(packageName) == null) {
                continue
            }

            val packageInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
                }
            } catch (_: PackageManager.NameNotFoundException) {
                continue
            }

            val appInfo = packageInfo.applicationInfo ?: continue
            val appName = pm.getApplicationLabel(appInfo).toString().ifBlank { packageName }
            result += InstalledAppInfo(
                appName = appName,
                packageName = packageName,
                installDateMs = packageInfo.firstInstallTime,
                grantedPermissions = extractGrantedSensitivePermissions(packageInfo),
            )
        }

        result.sortedBy { it.appName.lowercase(Locale.getDefault()) }
    }

    private fun extractGrantedSensitivePermissions(packageInfo: PackageInfo): List<String> {
        val requested = packageInfo.requestedPermissions ?: return emptyList()
        val flags = packageInfo.requestedPermissionsFlags ?: return emptyList()
        val grantedCategories = HashSet<String>()

        for (index in requested.indices) {
            val isGranted =
                (flags.getOrNull(index) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            if (!isGranted) continue

            val category = SENSITIVE_PERMISSION_LABELS[requested[index]] ?: continue
            grantedCategories += category
        }

        return SENSITIVE_CATEGORY_ORDER.filter { it in grantedCategories }
    }

    suspend fun getTodayTopUsage(limit: Int = 10): UsageSummary =
        getTodayUsageSummary(limit = limit)

    suspend fun getTodayAllUsage(): UsageSummary =
        getTodayUsageSummary(limit = null)

    private suspend fun getTodayUsageSummary(limit: Int?): UsageSummary =
        withContext(Dispatchers.IO) {
            val startOfDayMs = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val nowMs = System.currentTimeMillis()

            val usageStatsManager =
                appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val rawStats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                startOfDayMs,
                nowMs,
            ) ?: emptyList()

            val aggregatedUsage = HashMap<String, Long>()
            val lastUsedByPackage = HashMap<String, Long>()

            for (stat in rawStats) {
                val pkg = stat.packageName ?: continue
                val foregroundMs = stat.totalTimeInForeground
                if (foregroundMs <= 0L || stat.lastTimeUsed < startOfDayMs) continue

                aggregatedUsage[pkg] = (aggregatedUsage[pkg] ?: 0L) + foregroundMs
                val prevLastUsed = lastUsedByPackage[pkg] ?: 0L
                if (stat.lastTimeUsed > prevLastUsed) {
                    lastUsedByPackage[pkg] = stat.lastTimeUsed
                }
            }

            val sortedAll = aggregatedUsage.entries
                .map { (pkg, usageMs) ->
                    AppUsageInfo(
                        appName = resolveAppLabel(appContext, pkg),
                        packageName = pkg,
                        usageTimeMs = usageMs,
                        lastTimeUsedMs = lastUsedByPackage[pkg] ?: 0L,
                    )
                }
                .sortedByDescending { it.usageTimeMs }

            UsageSummary(
                topApps = if (limit != null) sortedAll.take(limit) else sortedAll,
                totalUsageMs = sortedAll.sumOf { it.usageTimeMs },
                startOfDayMs = startOfDayMs,
                queriedAtMs = nowMs,
            )
        }

    companion object {
        private val ALWAYS_INCLUDE_PACKAGES = listOf(
            "com.android.vending", // Google Play Store
            "com.android.settings", // Android Settings
        )
    }
}
