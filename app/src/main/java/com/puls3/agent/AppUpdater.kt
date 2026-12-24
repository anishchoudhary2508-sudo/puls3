package com.puls3.agent

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

data class RemoteVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val changelog: List<String>,
    val apkUrl: String,
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val remote: RemoteVersionInfo) : UpdateStatus
    data class UpdateAvailable(val remote: RemoteVersionInfo) : UpdateStatus
    data class Downloading(
        val remote: RemoteVersionInfo,
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateStatus

    data class Installing(val remote: RemoteVersionInfo) : UpdateStatus
    data class Message(val text: String) : UpdateStatus
    data class Error(val message: String) : UpdateStatus
}

object AppUpdater {
    private const val TAG = "AppUpdater"
    val VERSION_JSON_URL: String = BuildConfig.UPDATE_VERSION_URL.trim()
    private const val UPDATE_APK_FILENAME = "puls3-update.apk"
    const val ACTION_INSTALL_RESULT = "com.puls3.agent.ACTION_SELF_UPDATE_RESULT"

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val _latestRemote = MutableStateFlow<RemoteVersionInfo?>(null)
    val latestRemote: StateFlow<RemoteVersionInfo?> = _latestRemote.asStateFlow()

    fun isUpdateAvailable(remote: RemoteVersionInfo?): Boolean {
        return remote != null && remote.versionCode > BuildConfig.VERSION_CODE
    }

    suspend fun checkForUpdates(): RemoteVersionInfo? = withContext(Dispatchers.IO) {
        if (
            (!VERSION_JSON_URL.startsWith("https://") && !VERSION_JSON_URL.startsWith("http://")) ||
            VERSION_JSON_URL.contains("YOUR_DASHBOARD_DOMAIN")
        ) {
            _status.value = UpdateStatus.Error("UPDATE_VERSION_URL is not configured in local.properties")
            return@withContext null
        }

        _status.value = UpdateStatus.Checking
        try {
            val request = Request.Builder()
                .url(VERSION_JSON_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    _status.value = UpdateStatus.Error("Update check failed (HTTP ${response.code})")
                    return@withContext null
                }
                val rawBody = response.body?.string().orEmpty()
                if (rawBody.isBlank()) {
                    _status.value = UpdateStatus.Error("Empty version.json response")
                    return@withContext null
                }

                val json = JSONObject(rawBody)
                val versionCode = json.optInt("versionCode", -1)
                val versionName = json.optString("versionName").trim()
                val apkUrl = json.optString("apkUrl").trim()
                val changelogArray = json.optJSONArray("changelog")
                val changelog = buildList {
                    if (changelogArray != null) {
                        for (i in 0 until changelogArray.length()) {
                            val line = changelogArray.optString(i).trim()
                            if (line.isNotEmpty()) add(line)
                        }
                    }
                }

                if (
                    versionCode <= 0 ||
                    versionName.isEmpty() ||
                    (!apkUrl.startsWith("https://") && !apkUrl.startsWith("http://"))
                ) {
                    _status.value = UpdateStatus.Error("Invalid version.json format")
                    return@withContext null
                }

                val info = RemoteVersionInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    changelog = changelog,
                    apkUrl = apkUrl,
                )
                _latestRemote.value = info
                _status.value = if (info.versionCode > BuildConfig.VERSION_CODE) {
                    UpdateStatus.UpdateAvailable(info)
                } else {
                    UpdateStatus.UpToDate(info)
                }
                info
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "checkForUpdates failed: ${t.message}", t)
            _status.value = UpdateStatus.Error(t.message ?: "Network error checking updates")
            null
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        remote: RemoteVersionInfo,
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val apkFile = File(appContext.cacheDir, UPDATE_APK_FILENAME)

        try {
            if (apkFile.exists()) {
                apkFile.delete()
            }

            _status.value = UpdateStatus.Downloading(
                remote = remote,
                progressPercent = 0,
                downloadedBytes = 0L,
                totalBytes = -1L,
            )

            val request = Request.Builder()
                .url(remote.apkUrl)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    _status.value = UpdateStatus.Error("APK download failed (HTTP ${response.code})")
                    return@withContext false
                }
                val body = response.body ?: run {
                    _status.value = UpdateStatus.Error("Empty APK download body")
                    return@withContext false
                }

                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastEmitMs = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val pct = if (totalBytes > 0L) {
                                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            val now = System.currentTimeMillis()
                            if (pct != lastPct && (now - lastEmitMs >= 100L || pct == 100)) {
                                lastPct = pct
                                lastEmitMs = now
                                _status.value = UpdateStatus.Downloading(
                                    remote = remote,
                                    progressPercent = pct.coerceAtLeast(0),
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = totalBytes,
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!apkFile.exists() || apkFile.length() == 0L) {
                _status.value = UpdateStatus.Error("Downloaded APK is empty")
                return@withContext false
            }

            _status.value = UpdateStatus.Installing(remote)
            commitPackageInstallerSession(appContext, apkFile)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "downloadAndInstall failed: ${t.message}", t)
            if (apkFile.exists()) {
                apkFile.delete()
            }
            _status.value = UpdateStatus.Error(t.message ?: "Update failed")
            false
        }
    }

    private fun commitPackageInstallerSession(appContext: Context, apkFile: File) {
        val packageInstaller = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        ).apply {
            setAppPackageName(appContext.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Silent install when Device Owner is active.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        packageInstaller.openSession(sessionId).use { session ->
            try {
                FileInputStream(apkFile).use { input ->
                    session.openWrite(UPDATE_APK_FILENAME, 0L, apkFile.length()).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                        session.fsync(output)
                    }
                }

                // Explicit intent + FLAG_MUTABLE required on Android 12–15 for PackageInstaller callbacks.
                val callbackIntent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                    action = ACTION_INSTALL_RESULT
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    callbackIntent,
                    flags,
                )

                session.commit(pendingIntent.intentSender)
                Log.i(TAG, "PackageInstaller session $sessionId committed")
            } catch (t: Throwable) {
                session.abandon()
                throw t
            }
        }
    }

    internal fun onInstallResult(context: Context, statusCode: Int, statusMessage: String?, confirmIntent: Intent?) {
        val apkFile = File(context.applicationContext.cacheDir, UPDATE_APK_FILENAME)
        when (statusCode) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirmIntent != null) {
                    try {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirmIntent)
                        _status.value = UpdateStatus.Message("Confirm installation prompt to finish update")
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed launching user confirm intent: ${t.message}")
                        _status.value = UpdateStatus.Error("Unable to open install confirmation")
                    }
                } else {
                    _status.value = UpdateStatus.Error("User confirmation intent missing")
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                if (apkFile.exists()) apkFile.delete()
                _status.value = UpdateStatus.Message("Update installed — restarting Puls3Agent…")
            }

            else -> {
                if (apkFile.exists()) apkFile.delete()
                val detail = statusMessage?.takeIf { it.isNotBlank() } ?: "status code $statusCode"
                Log.w(TAG, "Self-update failed: $detail")
                _status.value = UpdateStatus.Error("Install failed: $detail")
            }
        }
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != AppUpdater.ACTION_INSTALL_RESULT) return

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

        AppUpdater.onInstallResult(context, status, message, confirmIntent)
    }
}
