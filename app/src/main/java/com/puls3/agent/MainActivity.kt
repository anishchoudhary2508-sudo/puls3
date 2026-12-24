package com.puls3.agent

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var screenStateReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        LiveTelemetryState.syncInitialScreenState(this)
        screenStateReceiver = LiveTelemetryState.registerScreenStateReceiver(this)
        Puls3DeviceAdminReceiver.ensureSelfProtected(applicationContext)

        val repository = UsageRepository(applicationContext)
        val syncManager = SupabaseSyncManager.getInstance(applicationContext)
        syncManager.schedulePeriodicSync()
        Puls3KeepAliveService.start(applicationContext)

        setContent {
            Puls3Theme {
                Puls3AgentApp(
                    repository = repository,
                    syncManager = syncManager,
                )
            }
        }
    }

    override fun onDestroy() {
        LiveTelemetryState.unregisterScreenStateReceiver(this, screenStateReceiver)
        screenStateReceiver = null
        super.onDestroy()
    }
}

private enum class DashboardTab(val label: String) {
    MDM("MDM"),
    USAGE("Usage"),
    APPS("Apps"),
    PROTECT("Protect"),
}

private val GrantedGreenLight = Color(0xFF059669)
private val GrantedGreenContainerLight = Color(0xFFD1FAE5)
private val MissingRedLight = Color(0xFFDC2626)
private val MissingRedContainerLight = Color(0xFFFEE2E2)

private val GrantedGreenDark = Color(0xFF34D399)
private val GrantedGreenContainerDark = Color(0xFF064E3B)
private val MissingRedDark = Color(0xFFF87171)
private val MissingRedContainerDark = Color(0xFF7F1D1D)

@Composable
private fun Puls3Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFF2DD4BF),
            onPrimary = Color(0xFF042F2E),
            primaryContainer = Color(0xFF134E4A),
            onPrimaryContainer = Color(0xFFCCFBF1),
            secondary = Color(0xFF94A3B8),
            background = Color(0xFF0B1120),
            surface = Color(0xFF111827),
            surfaceVariant = Color(0xFF1E293B),
            onBackground = Color(0xFFF1F5F9),
            onSurface = Color(0xFFF1F5F9),
            onSurfaceVariant = Color(0xFF94A3B8),
            outlineVariant = Color(0xFF283548),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF0F766E),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFCCFBF1),
            onPrimaryContainer = Color(0xFF115E59),
            secondary = Color(0xFF475569),
            background = Color(0xFFF8FAFC),
            surface = Color.White,
            surfaceVariant = Color(0xFFF1F5F9),
            onBackground = Color(0xFF0F172A),
            onSurface = Color(0xFF0F172A),
            onSurfaceVariant = Color(0xFF475569),
            outlineVariant = Color(0xFFE2E8F0),
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Puls3AgentApp(
    repository: UsageRepository,
    syncManager: SupabaseSyncManager,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        Puls3KeepAliveService.start(context)
    }

    val activePackage by LiveTelemetryState.activePackageName.collectAsStateWithLifecycle()
    val activeLabel by LiveTelemetryState.activeAppLabel.collectAsStateWithLifecycle()
    val activeUpdatedAt by LiveTelemetryState.activeAppUpdatedAtMs.collectAsStateWithLifecycle()
    val isScreenOn by LiveTelemetryState.isScreenOn.collectAsStateWithLifecycle()
    val screenChangedAt by LiveTelemetryState.screenStateChangedAtMs.collectAsStateWithLifecycle()
    val screenTransitionCount by LiveTelemetryState.screenTransitionCount.collectAsStateWithLifecycle()
    val recentEvents by LiveTelemetryState.recentEvents.collectAsStateWithLifecycle()

    val deviceSettings by syncManager.deviceSettings.collectAsStateWithLifecycle()
    val blockedPackages by syncManager.blockedPackages.collectAsStateWithLifecycle()
    val protectedApps by syncManager.protectedApps.collectAsStateWithLifecycle()
    val isKeepAliveRunning by syncManager.isKeepAliveRunning.collectAsStateWithLifecycle()
    val lastAutoSyncAtMs by syncManager.lastAutoSyncAtMs.collectAsStateWithLifecycle()
    val lastFullSyncAtMs by syncManager.lastFullSyncAtMs.collectAsStateWithLifecycle()
    val isRealtimeConnected by syncManager.isRealtimeConnected.collectAsStateWithLifecycle()
    val hasSecretKey by syncManager.hasSecretKey.collectAsStateWithLifecycle()
    val adminUnlockedUntilMs by syncManager.adminUnlockedUntilMs.collectAsStateWithLifecycle()
    val updateStatus by AppUpdater.status.collectAsStateWithLifecycle()
    val latestRemoteVersion by AppUpdater.latestRemote.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf(DashboardTab.MDM) }
    var permissionStatus by remember { mutableStateOf(repository.checkPermissions()) }
    var settingsLockdownEnabled by remember {
        mutableStateOf(Puls3DeviceAdminReceiver.isSettingsLockdownEnabled(context))
    }
    var osUninstallBlockedMap by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var usageSummary by remember { mutableStateOf<UsageSummary?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var appSearchQuery by remember { mutableStateOf("") }
    var protectSearchQuery by remember { mutableStateOf("") }
    var expandedPackage by remember { mutableStateOf<String?>(null) }
    var showReleaseDialog by remember { mutableStateOf(false) }

    fun refreshAll() {
        scope.launch {
            isRefreshing = true
            try {
                val updatedPermissions = repository.checkPermissions()
                permissionStatus = updatedPermissions
                LiveTelemetryState.syncInitialScreenState(context)
                settingsLockdownEnabled =
                    Puls3DeviceAdminReceiver.isSettingsLockdownEnabled(context)

                val apps = repository.getLaunchableUserApps()
                installedApps = apps

                osUninstallBlockedMap = if (updatedPermissions.deviceOwnerActive) {
                    withContext(Dispatchers.IO) {
                        apps.associate { app ->
                            app.packageName to Puls3DeviceAdminReceiver.isAppUninstallProtected(
                                context,
                                app.packageName,
                            )
                        }
                    }
                } else {
                    emptyMap()
                }

                usageSummary = if (updatedPermissions.usageAccessGranted) {
                    repository.getTodayTopUsage(limit = 10)
                } else {
                    null
                }
            } finally {
                isRefreshing = false
            }
        }
    }

    fun copyText(label: String, value: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        scope.launch {
            snackbarHostState.showSnackbar(toastMessage)
        }
    }

    fun launchSettings(intent: Intent, fallbackLabel: String) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch {
                snackbarHostState.showSnackbar("Unable to open $fallbackLabel on this device.")
            }
        } catch (_: SecurityException) {
            scope.launch {
                snackbarHostState.showSnackbar("Permission denied opening $fallbackLabel.")
            }
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        refreshAll()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                Puls3KeepAliveService.start(context)
                refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val filteredApps = remember(installedApps, appSearchQuery) {
        val query = appSearchQuery.trim()
        if (query.isEmpty()) {
            installedApps
        } else {
            installedApps.filter { app ->
                app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    val filteredProtectApps = remember(installedApps, protectSearchQuery, context.packageName) {
        val query = protectSearchQuery.trim()
        installedApps
            .filter { it.packageName != context.packageName }
            .filter { app ->
                query.isEmpty() ||
                    app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
    }

    if (showReleaseDialog) {
        AlertDialog(
            onDismissRequest = { showReleaseDialog = false },
            title = { Text("Release Device Owner?") },
            text = {
                Text(
                    "This clears Settings Lockdown, unsuspends all blocked apps, removes uninstall protection on Puls3Agent, and relinquishes Device Owner privileges so the app can be uninstalled.",
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSystemInDarkTheme()) MissingRedDark else MissingRedLight,
                    ),
                    onClick = {
                        showReleaseDialog = false
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val known = syncManager.getAllTrackedPackages() +
                                    installedApps.map { it.packageName }
                                Puls3DeviceAdminReceiver.releaseDeviceOwner(context, known)
                            }
                            if (ok) {
                                syncManager.lockAdminControlsNow()
                                refreshAll()
                                snackbarHostState.showSnackbar("Device Owner released — uninstall unlocked")
                            } else {
                                snackbarHostState.showSnackbar("Failed to release Device Owner")
                            }
                        }
                    },
                ) {
                    Text("Release")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReleaseDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text(
                            text = "Puls3Agent",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        Text(
                            text = "Device Owner MDM · Native Auto-Sync",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { refreshAll() },
                        enabled = !isRefreshing,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_refresh),
                            contentDescription = "Refresh local view",
                            tint = if (isRefreshing) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            LiveMonitorCard(
                activeLabel = activeLabel,
                activePackage = activePackage,
                activeUpdatedAtMs = activeUpdatedAt,
                isDeviceOwner = permissionStatus.deviceOwnerActive,
                isScreenOn = isScreenOn,
                screenChangedAtMs = screenChangedAt,
                screenTransitionCount = screenTransitionCount,
                recentEvents = recentEvents,
                isSupabaseConfigured = syncManager.isConfigured,
                isKeepAliveRunning = isKeepAliveRunning,
                isRealtimeConnected = isRealtimeConnected,
                lastAutoSyncAtMs = lastAutoSyncAtMs,
                blockedCount = blockedPackages.size,
            )

            Spacer(modifier = Modifier.height(12.dp))

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                DashboardTab.entries.forEachIndexed { index, tab ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = DashboardTab.entries.size,
                        ),
                        onClick = { selectedTab = tab },
                        selected = selectedTab == tab,
                        icon = {},
                        label = {
                            Text(
                                text = tab.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                DashboardTab.MDM -> MdmOverviewSection(
                    status = permissionStatus,
                    deviceSettings = deviceSettings,
                    isSupabaseConfigured = syncManager.isConfigured,
                    isRealtimeConnected = isRealtimeConnected,
                    blockedCount = blockedPackages.size,
                    protectedCount = protectedApps.size,
                    lastFullSyncAtMs = lastFullSyncAtMs,
                    hasSecretKey = hasSecretKey,
                    adminUnlockedUntilMs = adminUnlockedUntilMs,
                    settingsLockdownEnabled = settingsLockdownEnabled,
                    updateStatus = updateStatus,
                    latestRemoteVersion = latestRemoteVersion,
                    onCheckForUpdates = {
                        scope.launch {
                            AppUpdater.checkForUpdates()
                        }
                    },
                    onDownloadAndInstallUpdate = { remote ->
                        scope.launch {
                            AppUpdater.downloadAndInstall(context, remote)
                        }
                    },
                    onCopyAdbCommand = {
                        copyText(
                            "ADB Device Owner Command",
                            Puls3DeviceAdminReceiver.ADB_DEVICE_OWNER_COMMAND,
                            "ADB command copied",
                        )
                    },
                    onOpenUsageAccess = {
                        launchSettings(repository.createUsageAccessIntent(), "Usage Access settings")
                    },
                    onOpenBatteryOptimization = {
                        launchSettings(
                            repository.createBatteryOptimizationIntent(),
                            "Battery Optimization settings",
                        )
                    },
                    onEnableDeviceAdmin = {
                        launchSettings(
                            repository.createDeviceAdminIntent(),
                            "Device Admin prompt",
                        )
                    },
                    onSaveSettings = { deviceName, rustdeskId ->
                        syncManager.saveSettings(deviceName, rustdeskId)
                        scope.launch {
                            snackbarHostState.showSnackbar("Device settings saved")
                        }
                    },
                    onCopyDeviceId = { id ->
                        copyText("Puls3Agent Device ID", id, "Device ID copied")
                    },
                    onSetSecretKey = { key ->
                        val ok = syncManager.setSecretKey(key)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (ok) {
                                    "Secret Key saved"
                                } else {
                                    "Enter a 4–8 digit numeric Secret Key"
                                },
                            )
                        }
                        ok
                    },
                    onUnlockAdmin = { key ->
                        val ok = syncManager.unlockAdminControls(key)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (ok) {
                                    "MDM controls unlocked for 2 minutes"
                                } else {
                                    "Incorrect Secret Key"
                                },
                            )
                        }
                        ok
                    },
                    onLockAdminNow = {
                        syncManager.lockAdminControlsNow()
                        scope.launch {
                            snackbarHostState.showSnackbar("MDM controls locked")
                        }
                    },
                    onResetSecretKey = {
                        val ok = syncManager.resetSecretKeyIfUnlocked()
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (ok) "Secret Key cleared" else "Unlock with Secret Key first",
                            )
                        }
                    },
                    onToggleSettingsLockdown = { enabled ->
                        if (!syncManager.isAdminUnlocked()) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Enter Secret Key first to modify Settings Lockdown")
                            }
                            return@MdmOverviewSection
                        }
                        val ok = Puls3DeviceAdminReceiver.setSettingsLockdown(context, enabled)
                        settingsLockdownEnabled =
                            Puls3DeviceAdminReceiver.isSettingsLockdownEnabled(context)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (ok) {
                                    if (enabled) "Settings Lockdown ON (DISALLOW_UNINSTALL_APPS)"
                                    else "Settings Lockdown OFF"
                                } else {
                                    "Requires Device Owner mode"
                                },
                            )
                        }
                    },
                    onRequestReleaseDeviceOwner = {
                        if (!syncManager.isAdminUnlocked()) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Enter Secret Key first to release Device Owner")
                            }
                        } else {
                            showReleaseDialog = true
                        }
                    },
                )

                DashboardTab.USAGE -> UsageSection(
                    hasUsageAccess = permissionStatus.usageAccessGranted,
                    summary = usageSummary,
                    isRefreshing = isRefreshing,
                    onGrantUsageAccess = {
                        launchSettings(repository.createUsageAccessIntent(), "Usage Access settings")
                    },
                )

                DashboardTab.APPS -> InstalledAppsSection(
                    apps = filteredApps,
                    totalCount = installedApps.size,
                    blockedPackages = blockedPackages,
                    expandedPackage = expandedPackage,
                    onToggleExpand = { pkg ->
                        expandedPackage = if (expandedPackage == pkg) null else pkg
                    },
                    searchQuery = appSearchQuery,
                    onSearchQueryChange = { appSearchQuery = it },
                )

                DashboardTab.PROTECT -> ProtectedAppsSection(
                    apps = filteredProtectApps,
                    totalCount = (installedApps.size - 1).coerceAtLeast(0),
                    isDeviceOwner = permissionStatus.deviceOwnerActive,
                    selfPackageName = context.packageName,
                    blockedPackages = blockedPackages,
                    protectedApps = protectedApps,
                    osUninstallBlockedMap = osUninstallBlockedMap,
                    searchQuery = protectSearchQuery,
                    onSearchQueryChange = { protectSearchQuery = it },
                    onToggleProtect = { app, protected ->
                        scope.launch {
                            val applied = withContext(Dispatchers.IO) {
                                syncManager.setUserAppProtected(app.packageName, protected)
                            }
                            if (permissionStatus.deviceOwnerActive) {
                                val actual = Puls3DeviceAdminReceiver.isAppUninstallProtected(
                                    context,
                                    app.packageName,
                                )
                                osUninstallBlockedMap =
                                    osUninstallBlockedMap + (app.packageName to actual)
                            }
                            val message = when {
                                !permissionStatus.deviceOwnerActive -> "Saved preference (activate Device Owner to enforce)"
                                !protected && app.packageName in blockedPackages -> "Kept protected while app is remotely blocked"
                                applied && protected -> "${app.appName} uninstall blocked"
                                applied -> "${app.appName} uninstall allowed"
                                else -> "Could not update ${app.appName}"
                            }
                            snackbarHostState.showSnackbar(message)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun LiveMonitorCard(
    activeLabel: String?,
    activePackage: String?,
    activeUpdatedAtMs: Long?,
    isDeviceOwner: Boolean,
    isScreenOn: Boolean,
    screenChangedAtMs: Long?,
    screenTransitionCount: Int,
    recentEvents: List<TelemetryEvent>,
    isSupabaseConfigured: Boolean,
    isKeepAliveRunning: Boolean,
    isRealtimeConnected: Boolean,
    lastAutoSyncAtMs: Long?,
    blockedCount: Int,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    val autoSyncActive = isSupabaseConfigured && (isKeepAliveRunning || isRealtimeConnected)

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = if (isDeviceOwner) "DEVICE OWNER: ACTIVE" else "NOT SET — RUN ADB",
                    textColor = if (isDeviceOwner) okColor else warnColor,
                    containerColor = if (isDeviceOwner) okBg else warnBg,
                )

                StatusPill(
                    text = if (isScreenOn) "SCREEN ON" else "SCREEN OFF",
                    textColor = if (isScreenOn) okColor else warnColor,
                    containerColor = if (isScreenOn) okBg else warnBg,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "ACTIVE FOREGROUND APP (USAGE EVENTS)",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = activeLabel ?: "Waiting for foreground app…",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (activePackage != null) {
                Text(
                    text = activePackage,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val appTimeText = activeUpdatedAtMs?.let {
                    "App: ${TelemetryFormatters.formatTime(it)}"
                } ?: "App: —"
                val screenText = screenChangedAtMs?.let {
                    "Screen: ${TelemetryFormatters.formatTime(it)} ($screenTransitionCount)"
                } ?: "Screen: listening ($screenTransitionCount)"

                Text(
                    text = appTimeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = screenText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (recentEvents.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    recentEvents.take(3).forEach { event ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = TelemetryFormatters.formatTime(event.timestampMs),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = event.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (event.isScreenEvent) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (event.isScreenEvent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (autoSyncActive) okColor else warnColor),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            !isSupabaseConfigured -> "AUTO-SYNC UNCONFIGURED"
                            autoSyncActive -> "AUTO-SYNC ACTIVE"
                            else -> "AUTO-SYNC STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                        ),
                        color = if (autoSyncActive) okColor else warnColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (blockedCount > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "· $blockedCount blocked",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = lastAutoSyncAtMs?.let {
                        "Last: ${TelemetryFormatters.formatTime(it)}"
                    } ?: "Last: waiting…",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MdmOverviewSection(
    status: PermissionStatus,
    deviceSettings: DeviceSettings,
    isSupabaseConfigured: Boolean,
    isRealtimeConnected: Boolean,
    blockedCount: Int,
    protectedCount: Int,
    lastFullSyncAtMs: Long?,
    hasSecretKey: Boolean,
    adminUnlockedUntilMs: Long,
    settingsLockdownEnabled: Boolean,
    updateStatus: UpdateStatus,
    latestRemoteVersion: RemoteVersionInfo?,
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstallUpdate: (RemoteVersionInfo) -> Unit,
    onCopyAdbCommand: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onEnableDeviceAdmin: () -> Unit,
    onSaveSettings: (deviceName: String, rustdeskId: String) -> Unit,
    onCopyDeviceId: (String) -> Unit,
    onSetSecretKey: (String) -> Boolean,
    onUnlockAdmin: (String) -> Boolean,
    onLockAdminNow: () -> Unit,
    onResetSecretKey: () -> Unit,
    onToggleSettingsLockdown: (Boolean) -> Unit,
    onRequestReleaseDeviceOwner: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (!status.deviceOwnerActive) {
            item {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = warnBg.copy(alpha = if (isDark) 0.35f else 0.65f),
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Device Owner Provisioning",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            StatusPill(
                                text = "NOT SET — RUN ADB",
                                textColor = warnColor,
                                containerColor = warnBg,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Run this once via USB debugging to enable native app suspension, uninstall protection, and Settings lockdown:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = Puls3DeviceAdminReceiver.ADB_DEVICE_OWNER_COMMAND,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                onClick = onCopyAdbCommand,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("Copy ADB Command", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = okBg.copy(alpha = if (isDark) 0.25f else 0.55f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Native MDM Enforced",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "No Accessibility needed · $blockedCount suspended · $protectedCount uninstall-protected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            text = "DEVICE OWNER: ACTIVE",
                            textColor = okColor,
                            containerColor = okBg,
                        )
                    }
                }
            }
        }

        item {
            SecretKeyMdmCard(
                isDeviceOwner = status.deviceOwnerActive,
                hasSecretKey = hasSecretKey,
                adminUnlockedUntilMs = adminUnlockedUntilMs,
                settingsLockdownEnabled = settingsLockdownEnabled,
                onSetSecretKey = onSetSecretKey,
                onUnlock = onUnlockAdmin,
                onLockNow = onLockAdminNow,
                onResetKey = onResetSecretKey,
                onToggleSettingsLockdown = onToggleSettingsLockdown,
                onRequestReleaseDeviceOwner = onRequestReleaseDeviceOwner,
            )
        }

        item {
            AppUpdatesCard(
                isDeviceOwner = status.deviceOwnerActive,
                updateStatus = updateStatus,
                latestRemote = latestRemoteVersion,
                onCheckForUpdates = onCheckForUpdates,
                onDownloadAndInstall = onDownloadAndInstallUpdate,
            )
        }

        item {
            PermissionCard(
                title = "Usage Access",
                description = "Powers native foreground app tracking (queryEvents every 2s) and today's screen time totals.",
                settingActionName = "Settings.ACTION_USAGE_ACCESS_SETTINGS",
                isGranted = status.usageAccessGranted,
                buttonLabel = if (status.usageAccessGranted) "Manage" else "Open Usage Access",
                onClick = onOpenUsageAccess,
            )
        }

        item {
            PermissionCard(
                title = "Ignore Battery Optimizations",
                description = "Keeps Puls3KeepAliveService running smoothly for live telemetry, locking, and app blocks.",
                settingActionName = "Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                isGranted = status.ignoringBatteryOptimizations,
                buttonLabel = if (status.ignoringBatteryOptimizations) "Granted" else "Disable Optimization",
                buttonEnabled = !status.ignoringBatteryOptimizations,
                onClick = onOpenBatteryOptimization,
            )
        }

        item {
            val adminOrOwner = status.deviceAdminActive || status.deviceOwnerActive
            PermissionCard(
                title = "Remote Lock (Device Admin)",
                description = "Enables DevicePolicyManager.lockNow() directly for instant screen locking.",
                settingActionName = "DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN",
                isGranted = adminOrOwner,
                grantedBadgeLabel = "ACTIVE",
                buttonLabel = if (adminOrOwner) "ACTIVE" else "ENABLE",
                buttonEnabled = !adminOrOwner,
                onClick = onEnableDeviceAdmin,
            )
        }

        item {
            DeviceSettingsCard(
                deviceSettings = deviceSettings,
                isSupabaseConfigured = isSupabaseConfigured,
                isRealtimeConnected = isRealtimeConnected,
                blockedCount = blockedCount,
                lastFullSyncAtMs = lastFullSyncAtMs,
                onSave = onSaveSettings,
                onCopyDeviceId = onCopyDeviceId,
            )
        }
    }
}

@Composable
private fun SecretKeyMdmCard(
    isDeviceOwner: Boolean,
    hasSecretKey: Boolean,
    adminUnlockedUntilMs: Long,
    settingsLockdownEnabled: Boolean,
    onSetSecretKey: (String) -> Boolean,
    onUnlock: (String) -> Boolean,
    onLockNow: () -> Unit,
    onResetKey: () -> Unit,
    onToggleSettingsLockdown: (Boolean) -> Unit,
    onRequestReleaseDeviceOwner: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    var pinInput by remember { mutableStateOf("") }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(adminUnlockedUntilMs) {
        while (System.currentTimeMillis() <= adminUnlockedUntilMs) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
        nowMs = System.currentTimeMillis()
    }

    val remainingMs = (adminUnlockedUntilMs - nowMs).coerceAtLeast(0L)
    val isUnlocked = hasSecretKey && remainingMs > 0L
    val remainingSec = (remainingMs / 1000L).toInt()
    val countdownText = "%d:%02d".format(remainingSec / 60, remainingSec % 60)

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Secret Key & MDM Lock",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    text = when {
                        !hasSecretKey -> "UNSET"
                        isUnlocked -> "UNLOCKED $countdownText"
                        else -> "LOCKED"
                    },
                    textColor = if (isUnlocked) okColor else warnColor,
                    containerColor = if (isUnlocked) okBg else warnBg,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    !hasSecretKey -> "Set a 4–8 digit Secret Key to gate Settings Lockdown and Release Device Owner."
                    isUnlocked -> "Controls unlocked for $countdownText. Toggle Settings Lockdown or release Device Owner below."
                    else -> "Enter your Secret Key to unlock Settings Lockdown and Release Device Owner for 2 minutes."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (!isUnlocked) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { value ->
                        pinInput = value.filter { it.isDigit() }.take(8)
                    },
                    label = {
                        Text(if (hasSecretKey) "Enter Secret Key" else "Set 4–8 digit Secret Key")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = {
                            val ok = if (hasSecretKey) onUnlock(pinInput) else onSetSecretKey(pinInput)
                            if (ok) pinInput = ""
                        },
                        enabled = pinInput.length in 4..8,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (hasSecretKey) "Unlock Controls (2 min)" else "Save Key",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onResetKey,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("Reset Key", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = onLockNow,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(
                            text = "Lock Now",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

            // Settings Lockdown (UserManager.DISALLOW_UNINSTALL_APPS) — gated by Secret Key
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings Lockdown",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = "Sets DISALLOW_UNINSTALL_APPS globally",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settingsLockdownEnabled,
                    onCheckedChange = onToggleSettingsLockdown,
                    enabled = isDeviceOwner && isUnlocked,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Release Device Owner — gated by Secret Key
            OutlinedButton(
                onClick = onRequestReleaseDeviceOwner,
                enabled = isDeviceOwner && isUnlocked,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = warnColor,
                ),
            ) {
                Text(
                    text = if (!isDeviceOwner) {
                        "Release Device Owner (Not Active)"
                    } else if (!isUnlocked) {
                        "Unlock Secret Key to Release Device Owner"
                    } else {
                        "Release Device Owner"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun AppUpdatesCard(
    isDeviceOwner: Boolean,
    updateStatus: UpdateStatus,
    latestRemote: RemoteVersionInfo?,
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstall: (RemoteVersionInfo) -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    val isChecking = updateStatus is UpdateStatus.Checking
    val isDownloading = updateStatus is UpdateStatus.Downloading
    val isInstalling = updateStatus is UpdateStatus.Installing
    val isBusy = isChecking || isDownloading || isInstalling
    val hasNewerVersion = AppUpdater.isUpdateAvailable(latestRemote)

    val badgeText = when (updateStatus) {
        UpdateStatus.Idle -> "READY"
        UpdateStatus.Checking -> "CHECKING"
        is UpdateStatus.UpToDate -> "UP TO DATE"
        is UpdateStatus.UpdateAvailable -> "UPDATE READY"
        is UpdateStatus.Downloading -> "${updateStatus.progressPercent}%"
        is UpdateStatus.Installing -> "INSTALLING"
        is UpdateStatus.Message -> "UPDATED"
        is UpdateStatus.Error -> "ERROR"
    }

    val (badgeFg, badgeBg) = when (updateStatus) {
        is UpdateStatus.Error -> warnColor to warnBg
        is UpdateStatus.UpdateAvailable,
        is UpdateStatus.UpToDate,
        is UpdateStatus.Message,
        -> okColor to okBg
        else -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceVariant
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "App Updates",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    text = badgeText,
                    textColor = badgeFg,
                    containerColor = badgeBg,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "INSTALLED",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "LATEST AVAILABLE",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = latestRemote?.let {
                            "v${it.versionName} (build ${it.versionCode})"
                        } ?: "—",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (hasNewerVersion) okColor else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (isDeviceOwner) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Silent self-update enabled via Device Owner (PackageInstaller).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (latestRemote != null && latestRemote.changelog.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "CHANGELOG",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                latestRemote.changelog.forEach { entry ->
                    Text(
                        text = "• $entry",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (updateStatus is UpdateStatus.Downloading) {
                Spacer(modifier = Modifier.height(10.dp))
                val progress = (updateStatus.progressPercent / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val downloadedMb = "%.1f".format(updateStatus.downloadedBytes / (1024.0 * 1024.0))
                val totalText = if (updateStatus.totalBytes > 0L) {
                    " / %.1f MB".format(updateStatus.totalBytes / (1024.0 * 1024.0))
                } else {
                    ""
                }
                Text(
                    text = "Downloading: $downloadedMb MB$totalText (${updateStatus.progressPercent}%)",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (updateStatus is UpdateStatus.Installing) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Committing PackageInstaller session…",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (updateStatus is UpdateStatus.Error) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = updateStatus.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = warnColor,
                )
            } else if (updateStatus is UpdateStatus.Message) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = updateStatus.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = okColor,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (isChecking) "Checking…" else "Check for Updates",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = { latestRemote?.let(onDownloadAndInstall) },
                    enabled = hasNewerVersion && !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = when {
                            isDownloading -> "Downloading…"
                            isInstalling -> "Installing…"
                            else -> "Download & Install Update"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProtectedAppsSection(
    apps: List<InstalledAppInfo>,
    totalCount: Int,
    isDeviceOwner: Boolean,
    selfPackageName: String,
    blockedPackages: Set<String>,
    protectedApps: Set<String>,
    osUninstallBlockedMap: Map<String, Boolean>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onToggleProtect: (InstalledAppInfo, Boolean) -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    Column(modifier = Modifier.fillMaxSize()) {
        if (!isDeviceOwner) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(
                    containerColor = warnBg.copy(alpha = if (isDark) 0.3f else 0.6f),
                ),
            ) {
                Text(
                    text = "Device Owner not active yet — toggles are saved locally and applied once you run the ADB Device Owner command.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            placeholder = {
                Text(
                    text = "Filter $totalCount apps to protect…",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "Clear search",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            // Pinned self-protection card
            item(key = "self-$selfPackageName") {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = okBg.copy(alpha = if (isDark) 0.25f else 0.55f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Puls3Agent",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                StatusPill(
                                    text = "CORE",
                                    textColor = okColor,
                                    containerColor = okBg,
                                )
                            }
                            Text(
                                text = "Always uninstall-blocked while Device Owner is active",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = true,
                            onCheckedChange = null,
                            enabled = false,
                        )
                    }
                }
            }

            items(
                items = apps,
                key = { "protect-${it.packageName}" },
            ) { app ->
                val isBlockedRemotely = app.packageName in blockedPackages
                val isProtected =
                    isBlockedRemotely ||
                        app.packageName in protectedApps ||
                        osUninstallBlockedMap[app.packageName] == true

                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = app.appName,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (isBlockedRemotely) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(
                                        text = "BLOCKED",
                                        textColor = warnColor,
                                        containerColor = warnBg,
                                    )
                                }
                            }
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = isProtected,
                            onCheckedChange = { checked -> onToggleProtect(app, checked) },
                            enabled = !isBlockedRemotely,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceSettingsCard(
    deviceSettings: DeviceSettings,
    isSupabaseConfigured: Boolean,
    isRealtimeConnected: Boolean,
    blockedCount: Int,
    lastFullSyncAtMs: Long?,
    onSave: (deviceName: String, rustdeskId: String) -> Unit,
    onCopyDeviceId: (String) -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) GrantedGreenDark else GrantedGreenLight
    val okBg = if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    val warnColor = if (isDark) MissingRedDark else MissingRedLight
    val warnBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    var deviceNameInput by remember(deviceSettings.deviceName) {
        mutableStateOf(deviceSettings.deviceName)
    }
    var rustdeskIdInput by remember(deviceSettings.rustdeskId) {
        mutableStateOf(deviceSettings.rustdeskId)
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Device & Cloud Settings",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                StatusPill(
                    text = if (isSupabaseConfigured) "CONFIGURED" else "UNCONFIGURED",
                    textColor = if (isSupabaseConfigured) okColor else warnColor,
                    containerColor = if (isSupabaseConfigured) okBg else warnBg,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "ID: ${deviceSettings.deviceId}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onCopyDeviceId(deviceSettings.deviceId) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Copy", style = MaterialTheme.typography.labelSmall)
                }
            }

            OutlinedTextField(
                value = deviceNameInput,
                onValueChange = { deviceNameInput = it },
                label = { Text("Device Name") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = rustdeskIdInput,
                onValueChange = { rustdeskIdInput = it },
                label = { Text("RustDesk ID") },
                placeholder = { Text("Optional remote desktop ID") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(8.dp))

            val lastSyncText = lastFullSyncAtMs?.let { TelemetryFormatters.formatTime(it) } ?: "Never"
            val rtText = if (isRealtimeConnected) "Realtime ON" else "Polling 5s fallback"
            Text(
                text = "Apps sync: $lastSyncText · $rtText · $blockedCount blocked",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = { onSave(deviceNameInput, rustdeskIdInput) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Save Settings",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    settingActionName: String,
    isGranted: Boolean,
    grantedBadgeLabel: String = "GRANTED",
    buttonLabel: String,
    buttonEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val badgeTextColor = if (isGranted) {
        if (isDark) GrantedGreenDark else GrantedGreenLight
    } else {
        if (isDark) MissingRedDark else MissingRedLight
    }
    val badgeContainerColor = if (isGranted) {
        if (isDark) GrantedGreenContainerDark else GrantedGreenContainerLight
    } else {
        if (isDark) MissingRedContainerDark else MissingRedContainerLight
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    text = if (isGranted) grantedBadgeLabel else "MISSING",
                    textColor = badgeTextColor,
                    containerColor = badgeContainerColor,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = settingActionName,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onClick,
                    enabled = buttonEnabled,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = if (isGranted) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Text(
                        text = buttonLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageSection(
    hasUsageAccess: Boolean,
    summary: UsageSummary?,
    isRefreshing: Boolean,
    onGrantUsageAccess: () -> Unit,
) {
    if (!hasUsageAccess) {
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Usage Access Required",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grant Usage Access to query today's daily screen time and live foreground apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onGrantUsageAccess,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Open Usage Access")
                }
            }
        }
        return
    }

    val topApps = summary?.topApps.orEmpty()
    val maxUsageMs = topApps.maxOfOrNull { it.usageTimeMs }?.coerceAtLeast(1L) ?: 1L

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (summary != null) {
            item {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Today's Top 10 Apps",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "Window: ${TelemetryFormatters.formatShortTime(summary.startOfDayMs)} – ${TelemetryFormatters.formatShortTime(summary.queriedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = TelemetryFormatters.formatDuration(summary.totalUsageMs),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "total tracked",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (topApps.isEmpty()) {
            item {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Text(
                        text = if (isRefreshing) {
                            "Loading today's usage stats…"
                        } else {
                            "No foreground usage recorded yet for today."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            itemsIndexed(
                items = topApps,
                key = { _, item -> item.packageName },
            ) { index, item ->
                UsageAppRow(
                    rank = index + 1,
                    item = item,
                    progress = (item.usageTimeMs.toFloat() / maxUsageMs.toFloat()).coerceIn(0f, 1f),
                )
            }
        }
    }
}

@Composable
private fun UsageAppRow(
    rank: Int,
    item: AppUsageInfo,
    progress: Float,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$rank",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(26.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.packageName,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = TelemetryFormatters.formatDuration(item.usageTimeMs),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(4.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
private fun InstalledAppsSection(
    apps: List<InstalledAppInfo>,
    totalCount: Int,
    blockedPackages: Set<String>,
    expandedPackage: String?,
    onToggleExpand: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            placeholder = {
                Text(
                    text = "Filter $totalCount launchable apps…",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "Clear search",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Showing ${apps.size} of $totalCount launchable apps · tap an app to inspect permissions",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp),
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            if (apps.isEmpty()) {
                item {
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = if (totalCount == 0) {
                                "No launchable apps detected."
                            } else {
                                "No apps match \"$searchQuery\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(
                    items = apps,
                    key = { it.packageName },
                ) { app ->
                    InstalledAppRow(
                        app = app,
                        isBlocked = app.packageName in blockedPackages,
                        isExpanded = expandedPackage == app.packageName,
                        onClick = { onToggleExpand(app.packageName) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledAppRow(
    app: InstalledAppInfo,
    isBlocked: Boolean,
    isExpanded: Boolean,
    onClick: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val blockedText = if (isDark) MissingRedDark else MissingRedLight
    val blockedBg = if (isDark) MissingRedContainerDark else MissingRedContainerLight

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isBlocked) {
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPill(
                            text = "BLOCKED",
                            textColor = blockedText,
                            containerColor = blockedBg,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = TelemetryFormatters.formatDate(app.installDateMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (app.grantedPermissions.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${app.grantedPermissions.size} perm${if (app.grantedPermissions.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "GRANTED SENSITIVE PERMISSIONS",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (app.grantedPermissions.isEmpty()) {
                        Text(
                            text = "No sensitive permissions granted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            app.grantedPermissions.forEach { permission ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = permission,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    textColor: Color,
    containerColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
            ),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
