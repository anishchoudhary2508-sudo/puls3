package com.puls3.agent

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class DeviceSettings(
    val deviceId: String,
    val deviceName: String,
    val rustdeskId: String,
)

data class RemoteCommand(
    val id: String,
    val command: String,
    val status: String,
    val createdAt: String? = null,
)

data class SyncResult(
    val success: Boolean,
    val message: String,
)

data class AppLimit(
    val packageName: String,
    val dailyLimitMinutes: Int,
    val overrideDate: String? = null,
)

private data class BatterySnapshot(
    val level: Int,
    val isCharging: Boolean,
)

class AgentPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @SuppressLint("HardwareIds")
    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing

        val androidId = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ANDROID_ID,
        )?.trim()

        val generated = if (!androidId.isNullOrEmpty() && androidId != "9774d56d682e549c") {
            "android-$androidId"
        } else {
            "android-${UUID.randomUUID()}"
        }

        prefs.edit { putString(KEY_DEVICE_ID, generated) }
        return generated
    }

    fun getSettings(): DeviceSettings {
        val defaultName = Build.MODEL.orEmpty().ifBlank { "Android Device" }
        return DeviceSettings(
            deviceId = getOrCreateDeviceId(),
            deviceName = prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() }
                ?: defaultName,
            rustdeskId = prefs.getString(KEY_RUSTDESK_ID, "").orEmpty(),
        )
    }

    fun saveSettings(deviceName: String, rustdeskId: String): DeviceSettings {
        val defaultName = Build.MODEL.orEmpty().ifBlank { "Android Device" }
        val cleanName = deviceName.trim().ifBlank { defaultName }
        val cleanRustDeskId = rustdeskId.trim()
        prefs.edit {
            putString(KEY_DEVICE_NAME, cleanName)
            putString(KEY_RUSTDESK_ID, cleanRustDeskId)
        }
        return DeviceSettings(
            deviceId = getOrCreateDeviceId(),
            deviceName = cleanName,
            rustdeskId = cleanRustDeskId,
        )
    }

    fun getLastFullSyncAtMs(): Long? {
        val value = prefs.getLong(KEY_LAST_FULL_SYNC_MS, 0L)
        return value.takeIf { it > 0L }
    }

    fun setLastFullSyncAtMs(timestampMs: Long) {
        prefs.edit { putLong(KEY_LAST_FULL_SYNC_MS, timestampMs) }
    }

    fun getLastStatusSyncAtMs(): Long? {
        val value = prefs.getLong(KEY_LAST_STATUS_SYNC_MS, 0L)
        return value.takeIf { it > 0L }
    }

    fun setLastStatusSyncAtMs(timestampMs: Long) {
        prefs.edit { putLong(KEY_LAST_STATUS_SYNC_MS, timestampMs) }
    }

    fun getCachedBlockedPackages(): Set<String> {
        return prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    fun setCachedBlockedPackages(packages: Set<String>) {
        prefs.edit { putStringSet(KEY_BLOCKED_PACKAGES, packages.toSet()) }
    }

    fun getCachedAppLimits(): List<AppLimit> {
        val raw = prefs.getString(KEY_APP_LIMITS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = obj.optString("package_name").trim()
                    val limitMinutes = obj.optInt("daily_limit_minutes", 0)
                    val overrideDate = obj.optString("override_date")
                        .trim()
                        .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                    if (pkg.isNotEmpty() && limitMinutes > 0) {
                        add(
                            AppLimit(
                                packageName = pkg,
                                dailyLimitMinutes = limitMinutes,
                                overrideDate = overrideDate,
                            ),
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun setCachedAppLimits(limits: List<AppLimit>) {
        val array = JSONArray()
        for (limit in limits) {
            array.put(
                JSONObject().apply {
                    put("package_name", limit.packageName)
                    put("daily_limit_minutes", limit.dailyLimitMinutes)
                    put("override_date", limit.overrideDate ?: JSONObject.NULL)
                },
            )
        }
        prefs.edit { putString(KEY_APP_LIMITS_JSON, array.toString()) }
    }

    fun getQuotaBlockedPackages(): Set<String> {
        return prefs.getStringSet(KEY_QUOTA_BLOCKED_PACKAGES, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    fun getQuotaBlockedDate(): String? {
        return prefs.getString(KEY_QUOTA_BLOCKED_DATE, null)?.takeIf { it.isNotBlank() }
    }

    fun setQuotaBlockedPackages(packages: Set<String>, date: String) {
        prefs.edit {
            putStringSet(KEY_QUOTA_BLOCKED_PACKAGES, packages.toSet())
            putString(KEY_QUOTA_BLOCKED_DATE, date)
        }
    }

    fun getQuotaOverrideDates(): Map<String, String> {
        val raw = prefs.getString(KEY_QUOTA_OVERRIDE_DATES, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = HashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val pkg = keys.next().trim()
                val date = obj.optString(pkg).trim()
                if (pkg.isNotEmpty() && date.isNotEmpty() && !date.equals("null", ignoreCase = true)) {
                    result[pkg] = date
                }
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun setQuotaOverrideDates(overrides: Map<String, String>) {
        val obj = JSONObject()
        for ((pkg, date) in overrides) {
            obj.put(pkg, date)
        }
        prefs.edit { putString(KEY_QUOTA_OVERRIDE_DATES, obj.toString()) }
    }

    fun getProtectedApps(): Set<String> {
        return prefs.getStringSet(KEY_PROTECTED_APPS, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    fun setProtectedApps(packages: Set<String>) {
        prefs.edit { putStringSet(KEY_PROTECTED_APPS, packages.toSet()) }
    }

    fun hasSecretKey(): Boolean {
        return !prefs.getString(KEY_SECRET_KEY_HASH, null).isNullOrBlank()
    }

    fun setSecretKey(pin: String) {
        prefs.edit { putString(KEY_SECRET_KEY_HASH, sha256Hex(pin)) }
    }

    fun clearSecretKey() {
        prefs.edit {
            remove(KEY_SECRET_KEY_HASH)
            putLong(KEY_ADMIN_UNLOCKED_UNTIL_MS, 0L)
        }
    }

    fun verifySecretKey(pin: String): Boolean {
        val stored = prefs.getString(KEY_SECRET_KEY_HASH, null) ?: return false
        return MessageDigest.isEqual(
            stored.toByteArray(StandardCharsets.UTF_8),
            sha256Hex(pin).toByteArray(StandardCharsets.UTF_8),
        )
    }

    fun getAdminUnlockedUntilMs(): Long {
        return prefs.getLong(KEY_ADMIN_UNLOCKED_UNTIL_MS, 0L)
    }

    fun setAdminUnlockedUntilMs(timestampMs: Long) {
        prefs.edit { putLong(KEY_ADMIN_UNLOCKED_UNTIL_MS, timestampMs) }
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "puls3_agent_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_RUSTDESK_ID = "rustdesk_id"
        private const val KEY_LAST_FULL_SYNC_MS = "last_full_sync_ms"
        private const val KEY_LAST_STATUS_SYNC_MS = "last_status_sync_ms"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_APP_LIMITS_JSON = "app_limits_json"
        private const val KEY_QUOTA_BLOCKED_PACKAGES = "quota_blocked_packages"
        private const val KEY_QUOTA_BLOCKED_DATE = "quota_blocked_date"
        private const val KEY_QUOTA_OVERRIDE_DATES = "quota_override_dates"
        private const val KEY_PROTECTED_APPS = "protected_apps"
        private const val KEY_SECRET_KEY_HASH = "secret_key_hash"
        private const val KEY_ADMIN_UNLOCKED_UNTIL_MS = "admin_unlocked_until_ms"
    }
}

class TelemetrySyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val syncManager = SupabaseSyncManager.getInstance(applicationContext)
            if (!syncManager.isConfigured) {
                return Result.failure()
            }
            val outcome = syncManager.syncFullSnapshot()
            if (outcome.success) Result.success() else Result.retry()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("TelemetrySyncWorker", "Periodic sync failed: ${t.message}")
            Result.retry()
        }
    }
}

class SupabaseSyncManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = AgentPreferences(appContext)
    private val usageRepository = UsageRepository(appContext)
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "Suppressed background exception: ${throwable.message}")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val baseUrl: String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private val apiKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    private val puls3SecretValue: String = BuildConfig.PULS3_SECRET_VALUE.trim()

    val isConfigured: Boolean =
        (baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) &&
            apiKey.isNotBlank() &&
            !baseUrl.contains("YOUR_PROJECT_REF") &&
            !apiKey.contains("YOUR_SUPABASE")

    private val _deviceSettings = MutableStateFlow(preferences.getSettings())
    val deviceSettings: StateFlow<DeviceSettings> = _deviceSettings.asStateFlow()

    private val _blockedPackages = MutableStateFlow(
        preferences.getCachedBlockedPackages().filterNot { it == appContext.packageName }.toSet(),
    )
    val blockedPackages: StateFlow<Set<String>> = _blockedPackages.asStateFlow()

    private val _appLimits = MutableStateFlow(
        preferences.getCachedAppLimits()
            .filterNot { it.packageName.isBlank() || it.packageName == appContext.packageName },
    )
    val appLimits: StateFlow<List<AppLimit>> = _appLimits.asStateFlow()

    private val _quotaBlockedPackages = MutableStateFlow(
        preferences.getQuotaBlockedPackages()
            .filterNot { it.isBlank() || it == appContext.packageName }
            .toSet(),
    )
    val quotaBlockedPackages: StateFlow<Set<String>> = _quotaBlockedPackages.asStateFlow()

    private val _protectedApps = MutableStateFlow(
        preferences.getProtectedApps() + appContext.packageName,
    )
    val protectedApps: StateFlow<Set<String>> = _protectedApps.asStateFlow()

    private val _syncStatus = MutableStateFlow(
        if (isConfigured) {
            preferences.getLastFullSyncAtMs()
                ?.let { "Synced ${TelemetryFormatters.formatTime(it)}" }
                ?: "Waiting for first sync…"
        } else {
            "Supabase not configured"
        },
    )
    val syncStatus: StateFlow<String> = _syncStatus.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isKeepAliveRunning = MutableStateFlow(false)
    val isKeepAliveRunning: StateFlow<Boolean> = _isKeepAliveRunning.asStateFlow()

    private val _lastFullSyncAtMs = MutableStateFlow(preferences.getLastFullSyncAtMs())
    val lastFullSyncAtMs: StateFlow<Long?> = _lastFullSyncAtMs.asStateFlow()

    private val _lastAutoSyncAtMs = MutableStateFlow(
        listOfNotNull(preferences.getLastFullSyncAtMs(), preferences.getLastStatusSyncAtMs()).maxOrNull(),
    )
    val lastAutoSyncAtMs: StateFlow<Long?> = _lastAutoSyncAtMs.asStateFlow()

    private val _lastStatusSyncAtMs = MutableStateFlow(preferences.getLastStatusSyncAtMs())
    val lastStatusSyncAtMs: StateFlow<Long?> = _lastStatusSyncAtMs.asStateFlow()

    private val _isRealtimeConnected = MutableStateFlow(false)
    val isRealtimeConnected: StateFlow<Boolean> = _isRealtimeConnected.asStateFlow()

    private val _hasSecretKey = MutableStateFlow(preferences.hasSecretKey())
    val hasSecretKey: StateFlow<Boolean> = _hasSecretKey.asStateFlow()

    private val _adminUnlockedUntilMs = MutableStateFlow(preferences.getAdminUnlockedUntilMs())
    val adminUnlockedUntilMs: StateFlow<Long> = _adminUnlockedUntilMs.asStateFlow()

    init {
        val defaultPin = BuildConfig.DEVICE_OWNER_RELEASE_PIN.trim()
        if (
            !preferences.hasSecretKey() &&
            defaultPin.length in 4..8 &&
            defaultPin.all { it.isDigit() }
        ) {
            preferences.setSecretKey(defaultPin)
            _hasSecretKey.value = true
        }
    }

    private val fullSyncMutex = Mutex()
    private val usageSyncMutex = Mutex()
    private val appsSyncMutex = Mutex()
    private val blockedLock = Any()
    private val protectedLock = Any()
    private val statusSyncLock = Any()
    private val lastAppLimitsRefreshMs = AtomicLong(0L)
    private var statusDebounceJob: Job? = null
    private var lastSentPackage: String? = null
    private var lastSentScreenOn: Boolean? = null

    private val commandLock = Any()
    private val inFlightCommandIds = HashSet<String>()
    private val executedCommandStatuses = LinkedHashMap<String, String>()

    private val realtimeLock = Any()
    private val realtimeOwners = HashSet<String>()
    private var realtimeAttempt = 0
    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private val wsRefCounter = AtomicLong(1L)

    fun setKeepAliveRunning(running: Boolean) {
        _isKeepAliveRunning.value = running
    }

    fun setSecretKey(rawKey: String): Boolean {
        val clean = rawKey.trim()
        if (clean.length !in 4..8 || !clean.all { it.isDigit() }) {
            return false
        }
        preferences.setSecretKey(clean)
        _hasSecretKey.value = true
        return true
    }

    fun unlockAdminControls(rawKey: String, durationMs: Long = ADMIN_UNLOCK_DURATION_MS): Boolean {
        val clean = rawKey.trim()
        if (!preferences.verifySecretKey(clean)) {
            return false
        }
        val untilMs = System.currentTimeMillis() + durationMs
        preferences.setAdminUnlockedUntilMs(untilMs)
        _adminUnlockedUntilMs.value = untilMs
        return true
    }

    fun lockAdminControlsNow() {
        preferences.setAdminUnlockedUntilMs(0L)
        _adminUnlockedUntilMs.value = 0L
    }

    fun resetSecretKeyIfUnlocked(): Boolean {
        if (!isAdminUnlocked()) return false
        preferences.clearSecretKey()
        _hasSecretKey.value = false
        _adminUnlockedUntilMs.value = 0L
        return true
    }

    fun isAdminUnlocked(): Boolean {
        return System.currentTimeMillis() <= maxOf(
            _adminUnlockedUntilMs.value,
            preferences.getAdminUnlockedUntilMs(),
        )
    }

    fun setUserAppProtected(packageName: String, protected: Boolean): Boolean {
        if (packageName.isBlank()) return false
        if (packageName == appContext.packageName && !protected) {
            return false
        }

        val updated = synchronized(protectedLock) {
            val mutable = preferences.getProtectedApps().toMutableSet()
            if (protected) {
                mutable.add(packageName)
            } else {
                mutable.remove(packageName)
            }
            preferences.setProtectedApps(mutable)
            val displaySet = mutable + appContext.packageName
            _protectedApps.value = displaySet
            displaySet
        }

        val applied = if (Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
            val keepBlocked = if (
                !protected &&
                (packageName in _blockedPackages.value || packageName in _quotaBlockedPackages.value)
            ) {
                // Remotely or quota-blocked apps remain uninstall-protected until unblocked.
                true
            } else {
                protected
            }
            Puls3DeviceAdminReceiver.setAppUninstallProtected(appContext, packageName, keepBlocked)
        } else {
            false
        }
        Log.i(TAG, "Protected apps updated (count=${updated.size}, pkg=$packageName, mdm=$applied)")
        return applied
    }

    fun getAllTrackedPackages(): Set<String> {
        return _blockedPackages.value +
            _quotaBlockedPackages.value +
            _protectedApps.value +
            appContext.packageName
    }

    fun saveSettings(deviceName: String, rustdeskId: String): DeviceSettings {
        val updated = preferences.saveSettings(deviceName, rustdeskId)
        _deviceSettings.value = updated

        upsertDeviceStatusAsync(
            isScreenOn = LiveTelemetryState.isScreenOn.value,
            activePackage = LiveTelemetryState.activePackageName.value,
            activeAppLabel = LiveTelemetryState.activeAppLabel.value,
            immediate = true,
        )
        return updated
    }

    fun enforceCachedBlocksNative() {
        if (!Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) return
        scope.launch {
            checkAndResetQuotaBlocksForNewDay()
            Puls3DeviceAdminReceiver.ensureSelfProtected(appContext)
            val allBlocked = _blockedPackages.value + _quotaBlockedPackages.value
            for (pkg in allBlocked) {
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, true)
                Puls3DeviceAdminReceiver.setAppUninstallProtected(appContext, pkg, true)
            }
            for (pkg in preferences.getProtectedApps()) {
                Puls3DeviceAdminReceiver.setAppUninstallProtected(appContext, pkg, true)
            }
        }
    }

    private fun applyBlockedPackagesUpdate(updated: Set<String>) {
        val sanitized = updated.filterNot { it.isBlank() || it == appContext.packageName }.toSet()
        val previous: Set<String>
        val quotaBlocked: Set<String>
        synchronized(blockedLock) {
            previous = _blockedPackages.value
            quotaBlocked = _quotaBlockedPackages.value
            _blockedPackages.value = sanitized
            preferences.setCachedBlockedPackages(sanitized)
        }

        if (Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
            Puls3DeviceAdminReceiver.ensureSelfProtected(appContext)
            val newlyUnblocked = previous - sanitized
            val userProtected = preferences.getProtectedApps()

            for (pkg in sanitized) {
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, true)
                Puls3DeviceAdminReceiver.setAppUninstallProtected(appContext, pkg, true)
            }
            for (pkg in newlyUnblocked) {
                if (pkg in quotaBlocked) {
                    // Keep suspended while today's daily quota block is still active.
                    continue
                }
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, false)
                Puls3DeviceAdminReceiver.setAppUninstallProtected(
                    appContext,
                    pkg,
                    pkg in userProtected,
                )
            }
        }
    }

    private fun applySingleAppBlockDelta(packageName: String, isBlocked: Boolean) {
        if (packageName.isBlank() || packageName == appContext.packageName) return
        val stillQuotaBlocked: Boolean
        val next = synchronized(blockedLock) {
            val mutable = _blockedPackages.value.toMutableSet()
            if (isBlocked) {
                mutable.add(packageName)
            } else {
                mutable.remove(packageName)
            }
            _blockedPackages.value = mutable
            preferences.setCachedBlockedPackages(mutable)
            stillQuotaBlocked = !isBlocked && packageName in _quotaBlockedPackages.value
            mutable
        }

        if (Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
            if (!stillQuotaBlocked) {
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, packageName, isBlocked)
                val keepUninstallBlocked = isBlocked || packageName in preferences.getProtectedApps()
                Puls3DeviceAdminReceiver.setAppUninstallProtected(
                    appContext,
                    packageName,
                    keepUninstallBlocked,
                )
            }
        }
        Log.i(TAG, "MDM block update: pkg=$packageName blocked=$isBlocked (total=${next.size})")
    }

    fun schedulePeriodicSync() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<TelemetrySyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed scheduling periodic WorkManager sync: ${t.message}")
        }
    }

    fun enqueueImmediateSyncWork() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<TelemetrySyncWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(appContext).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed enqueuing immediate WorkManager sync: ${t.message}")
        }
    }

    fun isNetworkAvailable(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    fun upsertDeviceStatusAsync(
        isScreenOn: Boolean,
        activePackage: String?,
        activeAppLabel: String?,
        immediate: Boolean,
    ) {
        if (!isConfigured) return

        synchronized(statusSyncLock) {
            if (!immediate && lastSentPackage == activePackage && lastSentScreenOn == isScreenOn) {
                return
            }

            statusDebounceJob?.cancel()
            statusDebounceJob = scope.launch {
                if (!immediate) {
                    delay(STATUS_DEBOUNCE_MS)
                }
                upsertDeviceStatus(isScreenOn, activePackage, activeAppLabel)
            }
        }
    }

    suspend fun upsertDeviceStatus(
        isScreenOn: Boolean,
        activePackage: String?,
        activeAppLabel: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || !isNetworkAvailable()) {
            return@withContext false
        }

        try {
            val settings = _deviceSettings.value
            val battery = readBatterySnapshot()
            val nowMs = System.currentTimeMillis()

            val payload = JSONObject().apply {
                put("device_id", settings.deviceId)
                put("device_name", settings.deviceName)
                put("is_screen_on", isScreenOn)
                put("active_package", activePackage ?: JSONObject.NULL)
                put("active_app_label", activeAppLabel ?: JSONObject.NULL)
                put("battery_level", battery.level)
                put("is_charging", battery.isCharging)
                put("rustdesk_id", settings.rustdeskId.ifBlank { JSONObject.NULL })
                put("last_seen", Instant.ofEpochMilli(nowMs).toString())
            }

            val url = "$baseUrl/rest/v1/device_status?on_conflict=device_id"
            val ok = executeJsonRequest(
                method = "POST",
                url = url,
                bodyJson = payload.toString(),
                prefer = "resolution=merge-duplicates,return=minimal",
            )
            if (ok) {
                synchronized(statusSyncLock) {
                    lastSentPackage = activePackage
                    lastSentScreenOn = isScreenOn
                }
                preferences.setLastStatusSyncAtMs(nowMs)
                _lastStatusSyncAtMs.value = nowMs
                _lastAutoSyncAtMs.value = nowMs
                _syncStatus.value = "Synced ${TelemetryFormatters.formatTime(nowMs)}"
            }
            ok
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "device_status upsert failed: ${t.message}")
            false
        }
    }

    suspend fun syncDailyUsageAndEnforceLimits(): Boolean = withContext(Dispatchers.IO) {
        checkAndResetQuotaBlocksForNewDay()
        if (!usageRepository.hasUsageAccess()) return@withContext false

        usageSyncMutex.withLock {
            try {
                val nowMs = System.currentTimeMillis()
                val nowIso = Instant.ofEpochMilli(nowMs).toString()
                val usageSummary = usageRepository.getTodayAllUsage()

                // Enforce daily quotas locally even when offline or unconfigured.
                enforceDailyAppLimits(usageSummary)

                if (!isConfigured || !isNetworkAvailable()) {
                    return@withContext false
                }

                val ok = syncDailyUsage(_deviceSettings.value.deviceId, usageSummary, nowIso)
                if (ok) {
                    _lastAutoSyncAtMs.value = nowMs
                    _syncStatus.value = "Usage synced ${TelemetryFormatters.formatTime(nowMs)}"
                }
                ok
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Auto daily_usage sync failed: ${t.message}")
                false
            }
        }
    }

    suspend fun syncDailyUsageOnly(): Boolean = syncDailyUsageAndEnforceLimits()

    suspend fun syncInstalledAppsOnly(): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || !isNetworkAvailable()) return@withContext false

        appsSyncMutex.withLock {
            try {
                val nowMs = System.currentTimeMillis()
                val nowIso = Instant.ofEpochMilli(nowMs).toString()
                val apps = usageRepository.getLaunchableUserApps()
                val ok = syncInstalledApps(_deviceSettings.value.deviceId, apps, nowIso)
                if (ok) {
                    preferences.setLastFullSyncAtMs(nowMs)
                    _lastFullSyncAtMs.value = nowMs
                    _lastAutoSyncAtMs.value = nowMs
                    _syncStatus.value = "Apps synced ${TelemetryFormatters.formatTime(nowMs)}"
                }
                ok
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Auto installed_apps sync failed: ${t.message}")
                false
            }
        }
    }

    suspend fun syncFullSnapshot(includeCommandPoll: Boolean = true): SyncResult =
        withContext(Dispatchers.IO) {
            if (!isConfigured) {
                val msg = "Supabase not configured"
                _syncStatus.value = msg
                return@withContext SyncResult(false, msg)
            }
            if (!isNetworkAvailable()) {
                val msg = "Offline"
                _syncStatus.value = msg
                return@withContext SyncResult(false, msg)
            }

            fullSyncMutex.withLock {
                _isSyncing.value = true
                try {
                    val settings = _deviceSettings.value
                    val nowMs = System.currentTimeMillis()
                    val nowIso = Instant.ofEpochMilli(nowMs).toString()

                    val statusOk = upsertDeviceStatus(
                        isScreenOn = LiveTelemetryState.isScreenOn.value,
                        activePackage = LiveTelemetryState.activePackageName.value,
                        activeAppLabel = LiveTelemetryState.activeAppLabel.value,
                    )

                    val appsOk = appsSyncMutex.withLock {
                        val apps = usageRepository.getLaunchableUserApps()
                        syncInstalledApps(settings.deviceId, apps, nowIso)
                    }

                    checkAndResetQuotaBlocksForNewDay()
                    // Best-effort refresh so missing/offline app_limits never stalls full sync.
                    refreshAppLimits()

                    val usageOk = if (usageRepository.hasUsageAccess()) {
                        usageSyncMutex.withLock {
                            val usageSummary = usageRepository.getTodayAllUsage()
                            enforceDailyAppLimits(usageSummary)
                            syncDailyUsage(settings.deviceId, usageSummary, nowIso)
                        }
                    } else {
                        true
                    }

                    val blockedOk = refreshBlockedPackages()
                    if (includeCommandPoll) {
                        pollPendingCommands()
                    }

                    val allOk = statusOk && appsOk && usageOk && blockedOk
                    if (allOk) {
                        preferences.setLastFullSyncAtMs(nowMs)
                        _lastFullSyncAtMs.value = nowMs
                        _lastAutoSyncAtMs.value = nowMs
                        val msg = "Synced ${TelemetryFormatters.formatTime(nowMs)}"
                        _syncStatus.value = msg
                        SyncResult(true, msg)
                    } else {
                        val failed = buildList {
                            if (!statusOk) add("status")
                            if (!appsOk) add("apps")
                            if (!usageOk) add("usage")
                            if (!blockedOk) add("blocks")
                        }.joinToString(", ")
                        val msg = "Retrying ($failed)"
                        _syncStatus.value = msg
                        SyncResult(false, msg)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    val msg = "Sync retry (${t.javaClass.simpleName})"
                    Log.w(TAG, "Full sync failed", t)
                    _syncStatus.value = msg
                    SyncResult(false, msg)
                } finally {
                    _isSyncing.value = false
                }
            }
        }

    private fun syncInstalledApps(
        deviceId: String,
        apps: List<InstalledAppInfo>,
        updatedAtIso: String,
    ): Boolean {
        if (apps.isEmpty()) return true
        val url = "$baseUrl/rest/v1/installed_apps?on_conflict=device_id,package_name"

        // Intentionally omit `is_blocked` so remote block toggles are preserved on upsert.
        for (chunk in apps.chunked(BATCH_SIZE)) {
            val array = JSONArray()
            for (app in chunk) {
                val permsArray = JSONArray().apply {
                    app.grantedPermissions.forEach { put(it) }
                }
                array.put(
                    JSONObject().apply {
                        put("device_id", deviceId)
                        put("package_name", app.packageName)
                        put("app_name", app.appName)
                        put("install_date", Instant.ofEpochMilli(app.installDateMs).toString())
                        put("granted_permissions", permsArray)
                        put("updated_at", updatedAtIso)
                    },
                )
            }
            val ok = executeJsonRequest(
                method = "POST",
                url = url,
                bodyJson = array.toString(),
                prefer = "resolution=merge-duplicates,return=minimal",
            )
            if (!ok) return false
        }
        return true
    }

    private fun syncDailyUsage(
        deviceId: String,
        summary: UsageSummary,
        updatedAtIso: String,
    ): Boolean {
        if (summary.topApps.isEmpty()) return true
        val usageDate = LocalDate.now().toString()
        val url = "$baseUrl/rest/v1/daily_usage?on_conflict=device_id,usage_date,package_name"

        for (chunk in summary.topApps.chunked(BATCH_SIZE)) {
            val array = JSONArray()
            for (app in chunk) {
                array.put(
                    JSONObject().apply {
                        put("device_id", deviceId)
                        put("usage_date", usageDate)
                        put("package_name", app.packageName)
                        put("app_name", app.appName)
                        put("usage_ms", app.usageTimeMs)
                        put("last_time_used", Instant.ofEpochMilli(app.lastTimeUsedMs).toString())
                        put("updated_at", updatedAtIso)
                    },
                )
            }
            val ok = executeJsonRequest(
                method = "POST",
                url = url,
                bodyJson = array.toString(),
                prefer = "resolution=merge-duplicates,return=minimal",
            )
            if (!ok) return false
        }
        return true
    }

    suspend fun refreshAppLimitsIfDue(): Boolean {
        val now = System.currentTimeMillis()
        val last = lastAppLimitsRefreshMs.get()
        if (last > 0L && (now - last) < APP_LIMITS_REFRESH_INTERVAL_MS) {
            return false
        }
        return refreshAppLimits()
    }

    suspend fun refreshAppLimits(): Boolean = withContext(Dispatchers.IO) {
        checkAndResetQuotaBlocksForNewDay()
        lastAppLimitsRefreshMs.set(System.currentTimeMillis())
        if (!isConfigured || !isNetworkAvailable()) return@withContext false

        try {
            val deviceIdEncoded = encodeQueryValue(_deviceSettings.value.deviceId)
            val url =
                "$baseUrl/rest/v1/app_limits?select=device_id,package_name,daily_limit_minutes,override_date&device_id=eq.$deviceIdEncoded"

            val body = executeGet(url) ?: return@withContext false
            val array = JSONArray(body)
            val parsed = ArrayList<AppLimit>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val pkg = obj.optString("package_name").trim()
                val limitMinutes = obj.optInt("daily_limit_minutes", 0)
                val overrideDate = obj.optString("override_date")
                    .trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                if (pkg.isEmpty() || pkg == appContext.packageName || limitMinutes <= 0) continue
                parsed += AppLimit(
                    packageName = pkg,
                    dailyLimitMinutes = limitMinutes,
                    overrideDate = overrideDate,
                )
            }

            val today = LocalDate.now().toString()
            val activeLimitsByPkg = parsed.associateBy { it.packageName }
            val toUnblockFromQuota: List<String>

            synchronized(blockedLock) {
                _appLimits.value = parsed
                preferences.setCachedAppLimits(parsed)

                val localOverrides = preferences.getQuotaOverrideDates()
                    .filterValues { it == today }
                preferences.setQuotaOverrideDates(localOverrides)

                val currentQuotaBlocked = _quotaBlockedPackages.value.toMutableSet()
                val removed = currentQuotaBlocked.filter { pkg ->
                    val limit = activeLimitsByPkg[pkg]
                    limit == null || limit.overrideDate == today || localOverrides[pkg] == today
                }
                if (removed.isNotEmpty()) {
                    currentQuotaBlocked.removeAll(removed.toSet())
                    _quotaBlockedPackages.value = currentQuotaBlocked
                    preferences.setQuotaBlockedPackages(currentQuotaBlocked, today)
                }
                toUnblockFromQuota = removed
            }

            if (toUnblockFromQuota.isNotEmpty() && Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
                val manuallyBlocked = _blockedPackages.value
                val userProtected = preferences.getProtectedApps()
                for (pkg in toUnblockFromQuota) {
                    if (pkg in manuallyBlocked) continue
                    Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, false)
                    Puls3DeviceAdminReceiver.setAppUninstallProtected(
                        appContext,
                        pkg,
                        pkg in userProtected,
                    )
                    Log.i(TAG, "Quota override/removal: unblocked $pkg")
                }
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to refresh app_limits: ${t.message}")
            false
        }
    }

    fun checkAndResetQuotaBlocksForNewDay(): Boolean {
        val today = LocalDate.now().toString()
        val toUnblock: Set<String>

        synchronized(blockedLock) {
            val storedDate = preferences.getQuotaBlockedDate()
            val currentQuotaBlocked = _quotaBlockedPackages.value
            val localOverrides = preferences.getQuotaOverrideDates()
            val hasStaleOverrides = localOverrides.values.any { it != today }

            if (storedDate == today && !hasStaleOverrides) {
                return false
            }

            if (hasStaleOverrides) {
                preferences.setQuotaOverrideDates(localOverrides.filterValues { it == today })
            }

            if (storedDate == today) {
                return false
            }

            toUnblock = currentQuotaBlocked.toSet()
            _quotaBlockedPackages.value = emptySet()
            preferences.setQuotaBlockedPackages(emptySet(), today)
        }

        if (toUnblock.isEmpty()) return false

        val manuallyBlocked = _blockedPackages.value
        val userProtected = preferences.getProtectedApps()
        val isDo = Puls3DeviceAdminReceiver.isDeviceOwner(appContext)

        for (pkg in toUnblock) {
            if (pkg in manuallyBlocked) {
                Log.i(TAG, "Midnight quota reset: keeping $pkg blocked (manual block active)")
                continue
            }
            if (isDo) {
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, false)
                Puls3DeviceAdminReceiver.setAppUninstallProtected(
                    appContext,
                    pkg,
                    pkg in userProtected,
                )
            }
            LiveTelemetryState.recordEvent("Quota Reset: $pkg", isScreenEvent = false)
            Log.i(TAG, "Midnight quota reset: unblocked $pkg")
        }
        return true
    }

    suspend fun enforceDailyAppLimits(usageSummary: UsageSummary? = null): Int =
        withContext(Dispatchers.IO) {
            checkAndResetQuotaBlocksForNewDay()

            val limits = _appLimits.value
            if (limits.isEmpty()) return@withContext 0
            if (!usageRepository.hasUsageAccess()) return@withContext 0

            val today = LocalDate.now().toString()
            val summary = usageSummary ?: try {
                usageRepository.getTodayAllUsage()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Failed querying today's usage for quota check: ${t.message}")
                return@withContext 0
            }

            val usageByPkg = summary.topApps.associate { it.packageName to it.usageTimeMs }
            val newlyQuotaBlocked = ArrayList<String>()

            synchronized(blockedLock) {
                val localOverrides = preferences.getQuotaOverrideDates()
                val updatedQuotaBlocked = _quotaBlockedPackages.value.toMutableSet()
                val manuallyBlocked = _blockedPackages.value

                for (limit in limits) {
                    val pkg = limit.packageName
                    if (pkg.isBlank() || pkg == appContext.packageName || limit.dailyLimitMinutes <= 0) {
                        continue
                    }
                    if (limit.overrideDate == today || localOverrides[pkg] == today) {
                        continue
                    }
                    val usageMs = usageByPkg[pkg] ?: 0L
                    val todayUsageMinutes = usageMs / 60_000L
                    if (todayUsageMinutes >= limit.dailyLimitMinutes) {
                        if (pkg in manuallyBlocked) continue
                        if (updatedQuotaBlocked.add(pkg)) {
                            newlyQuotaBlocked += pkg
                            Log.i(
                                TAG,
                                "Daily quota reached for $pkg ($todayUsageMinutes/${limit.dailyLimitMinutes}m) — auto-blocking",
                            )
                        }
                    }
                }

                if (newlyQuotaBlocked.isNotEmpty()) {
                    _quotaBlockedPackages.value = updatedQuotaBlocked
                    preferences.setQuotaBlockedPackages(updatedQuotaBlocked, today)
                }
            }

            if (newlyQuotaBlocked.isNotEmpty() && Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
                Puls3DeviceAdminReceiver.ensureSelfProtected(appContext)
                for (pkg in newlyQuotaBlocked) {
                    Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, true)
                    Puls3DeviceAdminReceiver.setAppUninstallProtected(appContext, pkg, true)
                    LiveTelemetryState.recordEvent("Quota Blocked: $pkg", isScreenEvent = false)
                }
            }

            newlyQuotaBlocked.size
        }

    private fun applyManualUnblockOverride(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || pkg == appContext.packageName) return false

        checkAndResetQuotaBlocksForNewDay()
        val today = LocalDate.now().toString()
        val hasCachedLimit: Boolean

        synchronized(blockedLock) {
            val overrides = preferences.getQuotaOverrideDates()
                .filterValues { it == today }
                .toMutableMap()
            overrides[pkg] = today
            preferences.setQuotaOverrideDates(overrides)

            val updatedQuotaBlocked = _quotaBlockedPackages.value.toMutableSet()
            if (updatedQuotaBlocked.remove(pkg)) {
                _quotaBlockedPackages.value = updatedQuotaBlocked
                preferences.setQuotaBlockedPackages(updatedQuotaBlocked, today)
            }

            val currentLimits = _appLimits.value
            hasCachedLimit = currentLimits.any { it.packageName == pkg }
            if (hasCachedLimit) {
                val updatedLimits = currentLimits.map { limit ->
                    if (limit.packageName == pkg) limit.copy(overrideDate = today) else limit
                }
                _appLimits.value = updatedLimits
                preferences.setCachedAppLimits(updatedLimits)
            }
        }

        if (Puls3DeviceAdminReceiver.isDeviceOwner(appContext)) {
            if (pkg !in _blockedPackages.value) {
                Puls3DeviceAdminReceiver.setAppBlockedNative(appContext, pkg, false)
                Puls3DeviceAdminReceiver.setAppUninstallProtected(
                    appContext,
                    pkg,
                    pkg in preferences.getProtectedApps(),
                )
            } else {
                Log.i(
                    TAG,
                    "Recorded quota override for $pkg ($today), keeping manual block active",
                )
            }
        }

        LiveTelemetryState.recordEvent("Quota Override: $pkg", isScreenEvent = false)
        Log.i(TAG, "Manual unblock override recorded for $pkg ($today)")

        if (hasCachedLimit && isConfigured && isNetworkAvailable()) {
            try {
                val deviceIdEncoded = encodeQueryValue(_deviceSettings.value.deviceId)
                val pkgEncoded = encodeQueryValue(pkg)
                val url =
                    "$baseUrl/rest/v1/app_limits?device_id=eq.$deviceIdEncoded&package_name=eq.$pkgEncoded"
                val body = JSONObject().put("override_date", today).toString()
                executeJsonRequest(
                    method = "PATCH",
                    url = url,
                    bodyJson = body,
                    prefer = "return=minimal",
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Best-effort app_limits override_date PATCH failed for $pkg: ${t.message}")
            }
        }
        return true
    }

    private fun parseUnblockPackageCommand(rawCommand: String): String? {
        val trimmed = rawCommand.trim()
        val upper = trimmed.uppercase()
        val prefixes = listOf(
            "UNBLOCK_APP:",
            "OVERRIDE_LIMIT:",
            "UNBLOCK:",
            "UNBLOCK_APP ",
            "OVERRIDE_LIMIT ",
            "UNBLOCK ",
        )
        for (prefix in prefixes) {
            if (upper.startsWith(prefix)) {
                val pkg = trimmed.substring(prefix.length).trim()
                return pkg.takeIf { it.isNotEmpty() && !it.contains(' ') }
            }
        }
        return null
    }

    suspend fun refreshBlockedPackages(): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || !isNetworkAvailable()) return@withContext false

        try {
            val deviceIdEncoded = encodeQueryValue(_deviceSettings.value.deviceId)
            val url =
                "$baseUrl/rest/v1/installed_apps?select=package_name&device_id=eq.$deviceIdEncoded&is_blocked=eq.true"

            val body = executeGet(url) ?: return@withContext false
            val array = JSONArray(body)
            val updated = HashSet<String>()
            for (i in 0 until array.length()) {
                val pkg = array.optJSONObject(i)?.optString("package_name")?.trim()
                if (!pkg.isNullOrEmpty() && pkg != appContext.packageName) {
                    updated += pkg
                }
            }
            applyBlockedPackagesUpdate(updated)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to refresh blocked packages: ${t.message}")
            false
        }
    }

    suspend fun pollPendingCommands() = withContext(Dispatchers.IO) {
        if (!isConfigured || !isNetworkAvailable()) return@withContext

        try {
            val deviceIdEncoded = encodeQueryValue(_deviceSettings.value.deviceId)
            val url =
                "$baseUrl/rest/v1/remote_commands?select=id,command,status,created_at&device_id=eq.$deviceIdEncoded&status=eq.PENDING&limit=10"

            val body = executeGet(url) ?: return@withContext
            val array = JSONArray(body)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val command = obj.optString("command").trim()
                val status = obj.optString("status").trim()
                val createdAt = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
                if (status.equals("PENDING", ignoreCase = true) && command.isNotEmpty()) {
                    handleRemoteCommand(
                        RemoteCommand(
                            id = id,
                            command = command,
                            status = status,
                            createdAt = createdAt,
                        ),
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to poll remote commands: ${t.message}")
        }
    }

    private fun isCommandStale(createdAtIso: String?): Boolean {
        if (createdAtIso.isNullOrBlank()) return false
        val createdMs = try {
            OffsetDateTime.parse(createdAtIso).toInstant().toEpochMilli()
        } catch (_: Throwable) {
            try {
                Instant.parse(createdAtIso).toEpochMilli()
            } catch (_: Throwable) {
                return false
            }
        }
        return (System.currentTimeMillis() - createdMs) > STALE_LOCK_COMMAND_MS
    }

    private suspend fun handleRemoteCommand(cmd: RemoteCommand) {
        val alreadyHandledStatus: String?
        synchronized(commandLock) {
            if (!inFlightCommandIds.add(cmd.id)) return
            alreadyHandledStatus = executedCommandStatuses[cmd.id]
        }

        try {
            val unblockPkg = parseUnblockPackageCommand(cmd.command)
            val targetStatus: String? = when {
                cmd.command.equals("LOCK_SCREEN", ignoreCase = true) -> {
                    when {
                        alreadyHandledStatus != null -> alreadyHandledStatus
                        isCommandStale(cmd.createdAt) -> {
                            Log.w(
                                TAG,
                                "LOCK_SCREEN id=${cmd.id} expired (created_at=${cmd.createdAt})",
                            )
                            recordExecutedCommand(cmd.id, "EXPIRED")
                            "EXPIRED"
                        }
                        else -> {
                            val locked = Puls3DeviceAdminReceiver.lockDeviceNowAwait(appContext)
                            val status = if (locked) "DONE" else "FAILED"
                            if (!locked) {
                                Log.w(
                                    TAG,
                                    "LOCK_SCREEN id=${cmd.id} FAILED via DevicePolicyManager.lockNow()",
                                )
                            }
                            recordExecutedCommand(cmd.id, status)
                            status
                        }
                    }
                }

                cmd.command.equals("SYNC_NOW", ignoreCase = true) -> {
                    if (alreadyHandledStatus == null) {
                        recordExecutedCommand(cmd.id, "DONE")
                        scope.launch {
                            syncFullSnapshot(includeCommandPoll = false)
                        }
                    }
                    "DONE"
                }

                unblockPkg != null -> {
                    if (alreadyHandledStatus != null) {
                        alreadyHandledStatus
                    } else {
                        val ok = applyManualUnblockOverride(unblockPkg)
                        val status = if (ok) "DONE" else "FAILED"
                        recordExecutedCommand(cmd.id, status)
                        status
                    }
                }

                else -> {
                    Log.w(TAG, "Ignoring unknown remote command: ${cmd.command}")
                    "FAILED"
                }
            }

            if (targetStatus != null) {
                val patched = markCommandStatus(cmd.id, targetStatus)
                if (!patched) {
                    Log.w(
                        TAG,
                        "Command ${cmd.command} id=${cmd.id} PATCH status=$targetStatus failed; will retry",
                    )
                } else {
                    Log.i(TAG, "Command ${cmd.command} id=${cmd.id} updated to $targetStatus")
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed executing command ${cmd.command} id=${cmd.id}: ${t.message}")
        } finally {
            synchronized(commandLock) {
                inFlightCommandIds.remove(cmd.id)
            }
        }
    }

    private fun recordExecutedCommand(commandId: String, status: String) {
        synchronized(commandLock) {
            executedCommandStatuses[commandId] = status
            while (executedCommandStatuses.size > MAX_EXECUTED_COMMANDS) {
                val first = executedCommandStatuses.keys.iterator().next()
                executedCommandStatuses.remove(first)
            }
        }
    }

    private fun markCommandStatus(commandId: String, status: String): Boolean {
        return try {
            val idEncoded = encodeQueryValue(commandId)
            val url = "$baseUrl/rest/v1/remote_commands?id=eq.$idEncoded"
            val body = JSONObject().put("status", status).toString()
            executeJsonRequest(
                method = "PATCH",
                url = url,
                bodyJson = body,
                prefer = "return=minimal",
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed patching command id=$commandId to $status: ${t.message}")
            false
        }
    }

    fun startRealtime(owner: String) {
        if (!isConfigured) return
        val shouldConnect: Boolean
        synchronized(realtimeLock) {
            val wasEmpty = realtimeOwners.isEmpty()
            realtimeOwners.add(owner)
            shouldConnect = wasEmpty
            if (wasEmpty) {
                realtimeAttempt = 0
            }
        }
        if (shouldConnect) {
            scope.launch { connectRealtimeSocket() }
        }
    }

    fun stopRealtime(owner: String) {
        val socketToClose: WebSocket?
        synchronized(realtimeLock) {
            realtimeOwners.remove(owner)
            if (realtimeOwners.isNotEmpty()) return
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            socketToClose = webSocket
            webSocket = null
        }
        try {
            socketToClose?.close(1000, "No active listeners")
        } catch (_: Throwable) {
        }
        _isRealtimeConnected.value = false
    }

    private fun connectRealtimeSocket() {
        synchronized(realtimeLock) {
            if (realtimeOwners.isEmpty() || webSocket != null) return
        }
        if (!isNetworkAvailable()) {
            scheduleReconnect()
            return
        }

        try {
            val wsBase = when {
                baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
                baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
                else -> return
            }
            val wsUrl =
                "$wsBase/realtime/v1/websocket?apikey=${encodeQueryValue(apiKey)}&vsn=1.0.0"

            val request = Request.Builder().url(wsUrl).build()
            val socket = httpClient.newWebSocket(request, RealtimeListener())
            synchronized(realtimeLock) {
                webSocket = socket
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Realtime socket open failed: ${t.message}")
            scheduleReconnect()
        }
    }

    private inner class RealtimeListener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            try {
                synchronized(realtimeLock) {
                    realtimeAttempt = 0
                }
                _isRealtimeConnected.value = true
                sendJoinPayload(webSocket)
                startHeartbeat(webSocket)
            } catch (t: Throwable) {
                Log.w(TAG, "Realtime onOpen failed: ${t.message}")
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            scope.launch {
                handleRealtimeMessage(text)
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            handleSocketDisconnected(webSocket)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w(TAG, "Realtime socket failure: ${t.message}")
            handleSocketDisconnected(webSocket)
        }
    }

    private fun sendJoinPayload(socket: WebSocket) {
        val deviceId = _deviceSettings.value.deviceId
        val joinRef = wsRefCounter.getAndIncrement().toString()
        val filter = "device_id=eq.$deviceId"

        val postgresChanges = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("event", "*")
                    put("schema", "public")
                    put("table", "installed_apps")
                    put("filter", filter)
                },
            )
            put(
                JSONObject().apply {
                    put("event", "INSERT")
                    put("schema", "public")
                    put("table", "remote_commands")
                    put("filter", filter)
                },
            )
            put(
                JSONObject().apply {
                    put("event", "UPDATE")
                    put("schema", "public")
                    put("table", "remote_commands")
                    put("filter", filter)
                },
            )
        }

        val config = JSONObject().apply {
            put("broadcast", JSONObject().put("ack", false).put("self", false))
            put("presence", JSONObject().put("key", ""))
            put("postgres_changes", postgresChanges)
        }

        val payload = JSONObject().apply {
            put("config", config)
            if (!isOpaqueSupabaseKey(apiKey)) {
                put("access_token", apiKey)
            }
        }

        val joinFrame = JSONObject().apply {
            put("topic", "realtime:puls3-$deviceId")
            put("event", "phx_join")
            put("payload", payload)
            put("ref", joinRef)
            put("join_ref", joinRef)
        }

        socket.send(joinFrame.toString())
    }

    private fun startHeartbeat(socket: WebSocket) {
        synchronized(realtimeLock) {
            heartbeatJob?.cancel()
            heartbeatJob = scope.launch {
                while (isActive) {
                    delay(HEARTBEAT_INTERVAL_MS)
                    val sent = try {
                        val frame = JSONObject().apply {
                            put("topic", "phoenix")
                            put("event", "heartbeat")
                            put("payload", JSONObject())
                            put("ref", wsRefCounter.getAndIncrement().toString())
                        }
                        socket.send(frame.toString())
                    } catch (_: Throwable) {
                        false
                    }
                    if (!sent) break
                }
            }
        }
    }

    private suspend fun handleRealtimeMessage(raw: String) {
        try {
            val message = JSONObject(raw)
            if (message.optString("event") != "postgres_changes") return

            val data = message.optJSONObject("payload")?.optJSONObject("data") ?: return
            when (data.optString("table")) {
                "installed_apps" -> {
                    val record = data.optJSONObject("new")
                    val pkg = record?.optString("package_name")?.trim()
                    if (!pkg.isNullOrEmpty() && record.has("is_blocked") && !record.isNull("is_blocked")) {
                        applySingleAppBlockDelta(pkg, record.optBoolean("is_blocked"))
                    }
                    refreshBlockedPackages()
                }

                "remote_commands" -> {
                    val record = data.optJSONObject("new") ?: return
                    val id = record.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: return
                    val command = record.optString("command").trim()
                    val status = record.optString("status").trim()
                    val createdAt =
                        record.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
                    if (status.equals("PENDING", ignoreCase = true) && command.isNotEmpty()) {
                        handleRemoteCommand(
                            RemoteCommand(
                                id = id,
                                command = command,
                                status = status,
                                createdAt = createdAt,
                            ),
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed parsing realtime frame: ${t.message}")
        }
    }

    private fun handleSocketDisconnected(socket: WebSocket) {
        val shouldReconnect: Boolean
        synchronized(realtimeLock) {
            if (webSocket === socket) {
                webSocket = null
            }
            heartbeatJob?.cancel()
            heartbeatJob = null
            shouldReconnect = realtimeOwners.isNotEmpty()
        }
        _isRealtimeConnected.value = false
        if (shouldReconnect) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        synchronized(realtimeLock) {
            if (realtimeOwners.isEmpty() || reconnectJob?.isActive == true) return
            val backoffMs = (5_000L shl realtimeAttempt.coerceAtMost(3)).coerceAtMost(30_000L)
            realtimeAttempt += 1
            reconnectJob = scope.launch {
                delay(backoffMs)
                synchronized(realtimeLock) {
                    reconnectJob = null
                }
                connectRealtimeSocket()
            }
        }
    }

    private fun readBatterySnapshot(): BatterySnapshot {
        return try {
            val intent = appContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            )
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            BatterySnapshot(level = pct, isCharging = charging)
        } catch (_: Throwable) {
            BatterySnapshot(level = -1, isCharging = false)
        }
    }

    private fun applySupabaseHeaders(
        builder: Request.Builder,
        prefer: String? = null,
        hasJsonBody: Boolean = false,
    ): Request.Builder {
        // Publishable keys (sb_publishable_...) must use `apikey` only, not Bearer JWT.
        builder
            .header("apikey", apiKey)
            .header("Accept", "application/json")
        if (puls3SecretValue.isNotEmpty() && !puls3SecretValue.contains("YOUR_CUSTOM")) {
            builder.header(PULS3_SECRET_HEADER, puls3SecretValue)
        }
        if (hasJsonBody) {
            builder.header("Content-Type", "application/json")
        }
        if (!isOpaqueSupabaseKey(apiKey)) {
            builder.header("Authorization", "Bearer $apiKey")
        }
        if (prefer != null) {
            builder.header("Prefer", prefer)
        }
        return builder
    }

    private fun executeGet(url: String): String? {
        val request = applySupabaseHeaders(Request.Builder().url(url).get()).build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = try { response.body?.string()?.take(240) } catch (_: Throwable) { null }
                Log.w(TAG, "GET $url failed: HTTP ${response.code} ${errBody.orEmpty()}")
                null
            } else {
                response.body?.string()
            }
        }
    }

    private fun executeJsonRequest(
        method: String,
        url: String,
        bodyJson: String,
        prefer: String? = null,
    ): Boolean {
        val body = bodyJson.toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder().url(url)
        when (method) {
            "POST" -> builder.post(body)
            "PATCH" -> builder.patch(body)
            else -> throw IllegalArgumentException("Unsupported method: $method")
        }
        applySupabaseHeaders(builder, prefer = prefer, hasJsonBody = true)

        return httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = try { response.body?.string()?.take(240) } catch (_: Throwable) { null }
                Log.w(TAG, "$method $url failed: HTTP ${response.code} ${errBody.orEmpty()}")
            }
            response.isSuccessful
        }
    }

    private fun isOpaqueSupabaseKey(key: String): Boolean {
        return key.startsWith("sb_")
    }

    private fun encodeQueryValue(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }

    companion object {
        private const val TAG = "SupabaseSyncManager"
        private const val PERIODIC_WORK_NAME = "puls3_periodic_telemetry_sync"
        private const val IMMEDIATE_WORK_NAME = "puls3_immediate_telemetry_sync"
        private const val BATCH_SIZE = 100
        private const val STATUS_DEBOUNCE_MS = 400L
        private const val HEARTBEAT_INTERVAL_MS = 25_000L
        private const val APP_LIMITS_REFRESH_INTERVAL_MS = 30_000L
        private const val STALE_LOCK_COMMAND_MS = 2 * 60_000L
        private const val ADMIN_UNLOCK_DURATION_MS = 2 * 60_000L
        private const val MAX_EXECUTED_COMMANDS = 200
        private const val PULS3_SECRET_HEADER = "x-puls3-secret"
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        @Volatile
        private var instance: SupabaseSyncManager? = null

        fun getInstance(context: Context): SupabaseSyncManager {
            return instance ?: synchronized(this) {
                instance ?: SupabaseSyncManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
