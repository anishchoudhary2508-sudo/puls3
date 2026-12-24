package com.puls3.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class TelemetryEvent(
    val timestampMs: Long,
    val label: String,
    val isScreenEvent: Boolean,
)

/**
 * Shared in-process telemetry state updated natively by Puls3KeepAliveService,
 * BroadcastReceivers, and Puls3DeviceAdminReceiver (no AccessibilityService required).
 */
object LiveTelemetryState {
    private const val MAX_RECENT_EVENTS = 6

    private val _activePackageName = MutableStateFlow<String?>(null)
    val activePackageName: StateFlow<String?> = _activePackageName.asStateFlow()

    private val _activeAppLabel = MutableStateFlow<String?>(null)
    val activeAppLabel: StateFlow<String?> = _activeAppLabel.asStateFlow()

    private val _activeAppUpdatedAtMs = MutableStateFlow<Long?>(null)
    val activeAppUpdatedAtMs: StateFlow<Long?> = _activeAppUpdatedAtMs.asStateFlow()

    private val _isScreenOn = MutableStateFlow(true)
    val isScreenOn: StateFlow<Boolean> = _isScreenOn.asStateFlow()

    private val _screenStateChangedAtMs = MutableStateFlow<Long?>(null)
    val screenStateChangedAtMs: StateFlow<Long?> = _screenStateChangedAtMs.asStateFlow()

    private val _screenTransitionCount = MutableStateFlow(0)
    val screenTransitionCount: StateFlow<Int> = _screenTransitionCount.asStateFlow()

    private val _recentEvents = MutableStateFlow<List<TelemetryEvent>>(emptyList())
    val recentEvents: StateFlow<List<TelemetryEvent>> = _recentEvents.asStateFlow()

    private var screenStateInitialized = false
    private val eventLock = Any()

    fun syncInitialScreenState(context: Context) {
        try {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val interactive = powerManager.isInteractive
            synchronized(eventLock) {
                if (!screenStateInitialized) {
                    screenStateInitialized = true
                    _isScreenOn.value = interactive
                } else if (_isScreenOn.value != interactive) {
                    recordScreenTransitionLocked(interactive, System.currentTimeMillis())
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun updateScreenState(isOn: Boolean, timestampMs: Long = System.currentTimeMillis()) {
        synchronized(eventLock) {
            val changed = !screenStateInitialized || _isScreenOn.value != isOn
            screenStateInitialized = true
            if (changed) {
                recordScreenTransitionLocked(isOn, timestampMs)
            }
        }
    }

    fun updateActiveApp(
        packageName: String,
        label: String,
        timestampMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val changed = _activePackageName.value != packageName
        _activePackageName.value = packageName
        _activeAppLabel.value = label
        _activeAppUpdatedAtMs.value = timestampMs
        if (changed) {
            recordEvent(label = label, isScreenEvent = false, timestampMs = timestampMs)
        }
        return changed
    }

    fun recordEvent(
        label: String,
        isScreenEvent: Boolean,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(eventLock) {
            pushRecentEventLocked(
                TelemetryEvent(
                    timestampMs = timestampMs,
                    label = label,
                    isScreenEvent = isScreenEvent,
                ),
            )
        }
    }

    private fun recordScreenTransitionLocked(isOn: Boolean, timestampMs: Long) {
        _isScreenOn.value = isOn
        _screenStateChangedAtMs.value = timestampMs
        _screenTransitionCount.value += 1
        pushRecentEventLocked(
            TelemetryEvent(
                timestampMs = timestampMs,
                label = if (isOn) "Screen ON" else "Screen OFF",
                isScreenEvent = true,
            ),
        )
    }

    private fun pushRecentEventLocked(event: TelemetryEvent) {
        _recentEvents.value = (listOf(event) + _recentEvents.value).take(MAX_RECENT_EVENTS)
    }

    fun registerScreenStateReceiver(context: Context): BroadcastReceiver? {
        return try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(recvContext: Context?, intent: Intent?) {
                    try {
                        when (intent?.action) {
                            Intent.ACTION_SCREEN_ON -> updateScreenState(isOn = true)
                            Intent.ACTION_SCREEN_OFF -> updateScreenState(isOn = false)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }

            // Explicit RECEIVER_NOT_EXPORTED flag for Android 14/15 compatibility.
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiver
        } catch (_: Throwable) {
            null
        }
    }

    fun unregisterScreenStateReceiver(context: Context, receiver: BroadcastReceiver?) {
        if (receiver == null) return
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        } catch (_: Throwable) {
        }
    }
}

class Puls3KeepAliveService : Service() {

    private var serviceScope: CoroutineScope? = null
    private var screenStateReceiver: BroadcastReceiver? = null
    private lateinit var syncManager: SupabaseSyncManager
    private val labelCache = ConcurrentHashMap<String, String>()
    private var loopsStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            syncManager = SupabaseSyncManager.getInstance(applicationContext)
            createNotificationChannel()
        } catch (t: Throwable) {
            Log.w(TAG, "KeepAlive onCreate failed: ${t.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (!::syncManager.isInitialized) {
                syncManager = SupabaseSyncManager.getInstance(applicationContext)
            }
            if (!promoteToForeground()) {
                syncManager.setKeepAliveRunning(false)
                stopSelf(startId)
                return START_NOT_STICKY
            }

            syncManager.setKeepAliveRunning(true)
            LiveTelemetryState.syncInitialScreenState(applicationContext)
            Puls3DeviceAdminReceiver.ensureSelfProtected(applicationContext)

            if (screenStateReceiver == null) {
                screenStateReceiver = LiveTelemetryState.registerScreenStateReceiver(this)
            }

            if (!loopsStarted) {
                loopsStarted = true
                startBackgroundLoops()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "KeepAlive onStartCommand error: ${t.message}")
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15 (API 35) enforces a 6h/24h dataSync FGS limit; stop gracefully to avoid crash.
        Log.w(TAG, "dataSync foreground timeout reached; handing off to WorkManager")
        try {
            if (::syncManager.isInitialized) {
                syncManager.schedulePeriodicSync()
                syncManager.setKeepAliveRunning(false)
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
            Log.w(TAG, "Error during onTimeout cleanup: ${t.message}")
        } finally {
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        try {
            loopsStarted = false
            serviceScope?.cancel()
            serviceScope = null
            LiveTelemetryState.unregisterScreenStateReceiver(this, screenStateReceiver)
            screenStateReceiver = null
            if (::syncManager.isInitialized) {
                syncManager.stopRealtime(REALTIME_OWNER)
                syncManager.setKeepAliveRunning(false)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "KeepAlive onDestroy error: ${t.message}")
        }
        super.onDestroy()
    }

    private fun promoteToForeground(): Boolean {
        return try {
            val notification = buildNotification()
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to promote KeepAlive service to foreground: ${t.message}")
            false
        }
    }

    private fun startBackgroundLoops() {
        val handler = CoroutineExceptionHandler { _, throwable ->
            Log.w(TAG, "Suppressed KeepAlive coroutine error: ${throwable.message}")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)
        serviceScope = scope

        syncManager.schedulePeriodicSync()
        syncManager.startRealtime(REALTIME_OWNER)
        syncManager.enforceCachedBlocksNative()

        // Startup sync: device_status, installed_apps, daily_usage, blocks & pending commands.
        scope.launch {
            syncManager.syncFullSnapshot(includeCommandPoll = true)
        }

        // Native foreground app tracker: poll UsageStatsManager.queryEvents every 2s while screen ON.
        scope.launch {
            LiveTelemetryState.isScreenOn.collectLatest { screenOn ->
                if (!screenOn) return@collectLatest
                while (isActive) {
                    val pkg = getCurrentForegroundPackage(applicationContext)
                    if (!pkg.isNullOrBlank()) {
                        val label = labelCache.getOrPut(pkg) {
                            resolveAppLabel(applicationContext, pkg)
                        }
                        val changed = LiveTelemetryState.updateActiveApp(pkg, label)
                        if (changed) {
                            syncManager.upsertDeviceStatus(
                                isScreenOn = true,
                                activePackage = pkg,
                                activeAppLabel = label,
                            )
                        }
                    }
                    delay(FOREGROUND_POLL_INTERVAL_MS)
                }
            }
        }

        // Instant device_status push on SCREEN_ON / SCREEN_OFF, plus 30s heartbeat while screen ON.
        var firstScreenEmission = true
        scope.launch {
            LiveTelemetryState.isScreenOn.collectLatest { screenOn ->
                if (!firstScreenEmission) {
                    syncManager.upsertDeviceStatus(
                        isScreenOn = screenOn,
                        activePackage = LiveTelemetryState.activePackageName.value,
                        activeAppLabel = LiveTelemetryState.activeAppLabel.value,
                    )
                }
                firstScreenEmission = false

                if (!screenOn) return@collectLatest
                while (isActive) {
                    delay(HEARTBEAT_INTERVAL_MS)
                    syncManager.upsertDeviceStatus(
                        isScreenOn = true,
                        activePackage = LiveTelemetryState.activePackageName.value,
                        activeAppLabel = LiveTelemetryState.activeAppLabel.value,
                    )
                }
            }
        }

        // Automatic daily_usage sync + offline daily quota check every 2 minutes while screen is ON.
        scope.launch {
            LiveTelemetryState.isScreenOn.collectLatest { screenOn ->
                if (!screenOn) return@collectLatest
                while (isActive) {
                    syncManager.checkAndResetQuotaBlocksForNewDay()
                    syncManager.refreshAppLimits()
                    syncManager.syncDailyUsageAndEnforceLimits()
                    delay(DAILY_USAGE_SYNC_INTERVAL_MS)
                }
            }
        }

        // Automatic installed_apps sync every 30 minutes.
        scope.launch {
            while (isActive) {
                delay(INSTALLED_APPS_SYNC_INTERVAL_MS)
                syncManager.syncInstalledAppsOnly()
            }
        }

        // Rock-solid 5s fallback polling while screen ON (30s while OFF) for remote_commands, blocks, limits & midnight reset.
        scope.launch {
            LiveTelemetryState.isScreenOn.collectLatest { screenOn ->
                val intervalMs = if (screenOn) {
                    REMOTE_POLL_SCREEN_ON_MS
                } else {
                    REMOTE_POLL_SCREEN_OFF_MS
                }
                while (isActive) {
                    syncManager.checkAndResetQuotaBlocksForNewDay()
                    syncManager.refreshBlockedPackages()
                    syncManager.refreshAppLimitsIfDue()
                    syncManager.pollPendingCommands()
                    delay(intervalMs)
                }
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Puls3 Live Sync",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps automatic background telemetry, MDM sync, and remote controls active."
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sync_notification)
            .setContentTitle("Puls3 Live Sync Active")
            .setContentText("Device Owner MDM & telemetry online")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "Puls3KeepAliveService"
        private const val CHANNEL_ID = "puls3_live_sync_channel"
        private const val NOTIFICATION_ID = 1033
        private const val REALTIME_OWNER = "keep_alive_service"

        private const val FOREGROUND_POLL_INTERVAL_MS = 2_000L
        private const val HEARTBEAT_INTERVAL_MS = 30_000L
        private const val DAILY_USAGE_SYNC_INTERVAL_MS = 2 * 60_000L
        private const val INSTALLED_APPS_SYNC_INTERVAL_MS = 30 * 60_000L
        private const val REMOTE_POLL_SCREEN_ON_MS = 5_000L
        private const val REMOTE_POLL_SCREEN_OFF_MS = 30_000L

        fun start(context: Context): Boolean {
            return try {
                val appContext = context.applicationContext
                val intent = Intent(appContext, Puls3KeepAliveService::class.java)
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Safe-caught startForegroundService failure: ${t.message}")
                false
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val action = intent.action ?: return
        if (
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != QUICKBOOT_ACTION
        ) {
            return
        }

        try {
            val appContext = context.applicationContext
            Puls3DeviceAdminReceiver.ensureSelfProtected(appContext)
            val syncManager = SupabaseSyncManager.getInstance(appContext)
            syncManager.schedulePeriodicSync()
            syncManager.enqueueImmediateSyncWork()
            Puls3KeepAliveService.start(appContext)
        } catch (t: Throwable) {
            Log.w(TAG, "BootCompletedReceiver caught error: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
        private const val QUICKBOOT_ACTION = "android.intent.action.QUICKBOOT_POWERON"
    }
}
