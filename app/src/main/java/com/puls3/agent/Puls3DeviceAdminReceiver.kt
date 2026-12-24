package com.puls3.agent

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

class Puls3DeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device Admin enabled")
        ensureSelfProtected(context)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Profile provisioning complete — protecting Puls3Agent and launching MainActivity")
        try {
            ensureSelfProtected(context)
        } catch (t: Throwable) {
            Log.w(TAG, "onProfileProvisioningComplete ensureSelfProtected failed: ${t.message}")
        }

        try {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(launchIntent)
        } catch (t: Throwable) {
            Log.w(TAG, "onProfileProvisioningComplete failed launching MainActivity: ${t.message}")
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "Device Admin disabled")
    }

    companion object {
        private const val TAG = "Puls3DeviceAdmin"
        private const val LOCK_EXEC_TIMEOUT_MS = 4_000L

        const val ADB_DEVICE_OWNER_COMMAND =
            "adb shell dpm set-device-owner com.puls3.agent/.Puls3DeviceAdminReceiver"

        fun componentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, Puls3DeviceAdminReceiver::class.java)
        }

        private fun dpm(context: Context): DevicePolicyManager {
            return context.applicationContext
                .getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        }

        fun isDeviceOwner(context: Context): Boolean {
            return try {
                dpm(context).isDeviceOwnerApp(context.applicationContext.packageName)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed checking isDeviceOwnerApp: ${t.message}")
                false
            }
        }

        fun isAdminActive(context: Context): Boolean {
            return try {
                dpm(context).isAdminActive(componentName(context))
            } catch (t: Throwable) {
                Log.w(TAG, "Failed checking isAdminActive: ${t.message}")
                false
            }
        }

        fun isActive(context: Context): Boolean = isAdminActive(context) || isDeviceOwner(context)

        fun createAddAdminIntent(context: Context): Intent {
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Required for remote screen locking. For full MDM app blocking & anti-uninstall, set Puls3Agent as Device Owner via ADB.",
                )
            }
        }

        fun getLauncherPackages(context: Context): Set<String> {
            return try {
                val pm = context.applicationContext.packageManager
                val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                val packages = HashSet<String>()

                val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(homeIntent, 0)
                }
                for (info in activities) {
                    info.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let { packages += it }
                }

                val defaultHome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.resolveActivity(
                        homeIntent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                }
                defaultHome?.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let { packages += it }

                packages
            } catch (t: Throwable) {
                Log.w(TAG, "Failed resolving launcher packages: ${t.message}")
                emptySet()
            }
        }

        fun ensureSelfProtected(context: Context) {
            if (!isDeviceOwner(context)) return
            val policyManager = dpm(context)
            val admin = componentName(context)
            try {
                policyManager.setUninstallBlocked(
                    admin,
                    context.applicationContext.packageName,
                    true,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed keeping self uninstall-blocked: ${t.message}")
            }
            try {
                policyManager.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                Log.i(TAG, "DISALLOW_SAFE_BOOT enforced")
            } catch (t: Throwable) {
                Log.w(TAG, "Failed applying DISALLOW_SAFE_BOOT: ${t.message}")
            }
        }

        fun setAppBlockedNative(context: Context, pkg: String, blocked: Boolean): Boolean {
            val appContext = context.applicationContext
            if (pkg.isBlank()) return false
            if (pkg == appContext.packageName || pkg in getLauncherPackages(appContext)) {
                Log.i(TAG, "Skipping suspend on protected package=$pkg")
                return false
            }
            if (!isDeviceOwner(appContext)) {
                return false
            }

            return try {
                val failed = dpm(appContext).setPackagesSuspended(
                    componentName(appContext),
                    arrayOf(pkg),
                    blocked,
                )
                val ok = failed.isEmpty()
                if (!ok) {
                    Log.w(TAG, "setPackagesSuspended($pkg, $blocked) failed for: ${failed.joinToString()}")
                } else {
                    Log.i(TAG, "setPackagesSuspended($pkg, $blocked) succeeded")
                }
                ok
            } catch (t: Throwable) {
                Log.w(TAG, "setPackagesSuspended($pkg, $blocked) threw: ${t.message}")
                false
            }
        }

        fun setAppUninstallProtected(context: Context, pkg: String, protected: Boolean): Boolean {
            val appContext = context.applicationContext
            if (pkg.isBlank()) return false
            if (!isDeviceOwner(appContext)) return false
            if (pkg == appContext.packageName && !protected) {
                Log.i(TAG, "Refusing to unblock uninstall on Puls3Agent while Device Owner is active")
                return false
            }

            return try {
                dpm(appContext).setUninstallBlocked(
                    componentName(appContext),
                    pkg,
                    protected,
                )
                Log.i(TAG, "setUninstallBlocked($pkg, $protected) applied")
                true
            } catch (t: Throwable) {
                Log.w(TAG, "setUninstallBlocked($pkg, $protected) threw: ${t.message}")
                false
            }
        }

        fun isAppUninstallProtected(context: Context, pkg: String): Boolean {
            val appContext = context.applicationContext
            if (!isDeviceOwner(appContext)) return false
            return try {
                dpm(appContext).isUninstallBlocked(componentName(appContext), pkg)
            } catch (_: Throwable) {
                false
            }
        }

        fun isSettingsLockdownEnabled(context: Context): Boolean {
            val appContext = context.applicationContext
            if (!isDeviceOwner(appContext)) return false
            return try {
                dpm(appContext)
                    .getUserRestrictions(componentName(appContext))
                    .getBoolean(UserManager.DISALLOW_UNINSTALL_APPS, false)
            } catch (_: Throwable) {
                false
            }
        }

        fun setSettingsLockdown(context: Context, enabled: Boolean): Boolean {
            val appContext = context.applicationContext
            if (!isDeviceOwner(appContext)) return false
            return try {
                val admin = componentName(appContext)
                if (enabled) {
                    dpm(appContext).addUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
                } else {
                    dpm(appContext).clearUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
                }
                Log.i(TAG, "DISALLOW_UNINSTALL_APPS set to $enabled")
                true
            } catch (t: Throwable) {
                Log.w(TAG, "setSettingsLockdown($enabled) failed: ${t.message}")
                false
            }
        }

        fun releaseDeviceOwner(
            context: Context,
            knownPackages: Collection<String> = emptyList(),
        ): Boolean {
            val appContext = context.applicationContext
            if (!isDeviceOwner(appContext)) return false
            val policyManager = dpm(appContext)
            val admin = componentName(appContext)

            return try {
                // 1. Clear user restriction(s), including DISALLOW_SAFE_BOOT so Safe Mode works again.
                try {
                    policyManager.clearUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
                } catch (t: Throwable) {
                    Log.w(TAG, "clearUserRestriction(DISALLOW_UNINSTALL_APPS) warning: ${t.message}")
                }
                try {
                    policyManager.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                    Log.i(TAG, "DISALLOW_SAFE_BOOT cleared")
                } catch (t: Throwable) {
                    Log.w(TAG, "clearUserRestriction(DISALLOW_SAFE_BOOT) warning: ${t.message}")
                }

                // 2. Gather all relevant packages to unsuspend and allow uninstall.
                val packagesToClean = LinkedHashSet<String>()
                packagesToClean += knownPackages
                packagesToClean += appContext.packageName
                try {
                    val pm = appContext.packageManager
                    val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getInstalledPackages(0)
                    }
                    installed.forEach { packagesToClean += it.packageName }
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed enumerating installed packages for release: ${t.message}")
                }

                // 3. Unsuspend all apps in batches.
                val toUnsuspend = packagesToClean.filter { it != appContext.packageName }
                for (chunk in toUnsuspend.chunked(50)) {
                    try {
                        policyManager.setPackagesSuspended(admin, chunk.toTypedArray(), false)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Batch unsuspend warning: ${t.message}")
                    }
                }

                // 4. Unblock uninstall on every package, including Puls3Agent itself.
                for (pkg in packagesToClean) {
                    try {
                        policyManager.setUninstallBlocked(admin, pkg, false)
                    } catch (_: Throwable) {
                    }
                }

                // 5. Relinquish Device Owner privileges.
                @Suppress("DEPRECATION")
                policyManager.clearDeviceOwnerApp(appContext.packageName)
                Log.i(TAG, "Device Owner released successfully")
                true
            } catch (t: Throwable) {
                Log.w(TAG, "releaseDeviceOwner failed: ${t.message}", t)
                false
            }
        }

        fun lockDeviceNow(context: Context, onResult: ((Boolean) -> Unit)? = null) {
            val appContext = context.applicationContext
            if (!isActive(appContext)) {
                Log.w(TAG, "LOCK_SCREEN failed: Device Admin / Device Owner is not active")
                onResult?.invoke(false)
                return
            }

            Handler(Looper.getMainLooper()).post {
                val ok = try {
                    dpm(appContext).lockNow()
                    Log.i(TAG, "LOCK_SCREEN succeeded via DevicePolicyManager.lockNow()")
                    LiveTelemetryState.recordEvent("Remote: Lock Screen", isScreenEvent = true)
                    true
                } catch (t: Throwable) {
                    Log.w(TAG, "DevicePolicyManager.lockNow() failed: ${t.message}", t)
                    false
                }
                onResult?.invoke(ok)
            }
        }

        suspend fun lockDeviceNowAwait(context: Context): Boolean {
            val result = withTimeoutOrNull(LOCK_EXEC_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    val resumed = AtomicBoolean(false)
                    lockDeviceNow(context) { ok ->
                        if (resumed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(ok)
                        }
                    }
                }
            }
            if (result == null) {
                Log.w(TAG, "lockDeviceNow timed out waiting for Main Thread lockNow()")
            }
            return result == true
        }
    }
}
