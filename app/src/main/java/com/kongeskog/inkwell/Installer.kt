package com.kongeskog.inkwell

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface InstallState {
    data object Idle : InstallState
    data class Resolving(val appKey: String, val label: String) : InstallState
    data class Downloading(
        val appKey: String,
        val bytesRead: Long,
        val totalBytes: Long,
        val percent: Int?,
    ) : InstallState
    data class Verifying(val appKey: String) : InstallState
    data class ChecksumMismatch(
        val appKey: String,
        val expectedSha256: String,
        val actualSha256: String,
        val apkFile: File,
        val archiveInfo: ApkArchiveInfo,
        val versionName: String,
    ) : InstallState
    data class NeedsInstallPermission(val appKey: String) : InstallState
    data class Installing(val appKey: String) : InstallState
    data class SignatureConflict(
        val appKey: String,
        val existingPackageName: String,
        val message: String,
    ) : InstallState
    data class Succeeded(
        val appKey: String,
        val packageName: String,
        val versionName: String,
    ) : InstallState
    data class Cancelled(val appKey: String) : InstallState
    data class Failed(val appKey: String, val message: String) : InstallState
}

/**
 * Safe APK download, SHA-256 verification, pre-install permission inspection,
 * PackageInstaller.Session commit (with ACTION_VIEW + FileProvider fallback),
 * and uninstall launcher.
 */
object Installer {
    const val ACTION_INSTALL_RESULT = "com.kongeskog.inkwell.INSTALL_RESULT"
    private const val EXTRA_APP_KEY = "app_key"
    const val AURORA_STORE_PKG = "com.aurora.store"

    var state: InstallState by mutableStateOf(InstallState.Idle)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    data class PendingCommit(
        val sessionId: Int,
        val appKey: String,
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val sha256: String,
        val apkFile: File,
    )

    @Volatile
    private var pendingCommit: PendingCommit? = null

    fun resetIfFinished(appKey: String? = null) {
        val s = state
        val matches = appKey == null || appKeyOf(s) == appKey
        if (!matches) return
        if (s is InstallState.Succeeded || s is InstallState.Cancelled ||
            s is InstallState.Failed || s is InstallState.NeedsInstallPermission ||
            s is InstallState.SignatureConflict
        ) {
            state = InstallState.Idle
        }
    }

    fun dismissDialog() {
        val s = state
        if (s is InstallState.ChecksumMismatch) {
            s.apkFile.delete()
        }
        state = InstallState.Idle
    }

    fun cancelActive() {
        activeJob?.cancel()
        activeJob = null
        val key = appKeyOf(state)
        state = if (key != null) InstallState.Cancelled(key) else InstallState.Idle
    }

    /**
     * Full pipeline: permission check -> resolve (if needed) -> streaming download with
     * throttled E Ink progress -> SHA-256 check -> getPackageArchiveInfo permission scan -> commit.
     */
    fun startInstall(
        context: Context,
        app: CatalogApp,
        preResolved: ResolvedApk? = null,
        preferUpstreamLatest: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        if (!appCtx.packageManager.canRequestPackageInstalls()) {
            state = InstallState.NeedsInstallPermission(app.appKey)
            return
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                val resolved = preResolved ?: run {
                    val src = app.source
                    if (src is InstallSource.DirectApk && !preferUpstreamLatest) {
                        ResolvedApk(
                            downloadUrl = src.url,
                            versionName = app.apkVersion,
                            sha256 = app.apkChecksum,
                            sourceLabel = if (app.isCustom) "GitHub" else "Forum",
                            packageNameHint = src.fdroidPackageId,
                        )
                    } else {
                        state = InstallState.Resolving(app.appKey, "Resolving ${src.hostLabel}…")
                        withContext(Dispatchers.IO) {
                            Repo.resolveAppBlocking(app, preferUpstreamLatest)
                        } ?: throw IllegalStateException("Could not find a compatible arm64/universal APK release.")
                    }
                }

                downloadAndVerify(appCtx, app.appKey, resolved)
            } catch (_: CancellationException) {
                state = InstallState.Cancelled(app.appKey)
            } catch (_: InterruptedException) {
                state = InstallState.Cancelled(app.appKey)
            } catch (e: Exception) {
                state = InstallState.Failed(app.appKey, e.message?.ifBlank { null } ?: "Install failed")
            }
        }
    }

    /** Direct download+install for an already-resolved release (e.g., InkWell self-update). */
    fun startDirectResolvedInstall(context: Context, appKey: String, resolved: ResolvedApk) {
        val appCtx = context.applicationContext
        if (!appCtx.packageManager.canRequestPackageInstalls()) {
            state = InstallState.NeedsInstallPermission(appKey)
            return
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                downloadAndVerify(appCtx, appKey, resolved)
            } catch (_: CancellationException) {
                state = InstallState.Cancelled(appKey)
            } catch (_: InterruptedException) {
                state = InstallState.Cancelled(appKey)
            } catch (e: Exception) {
                state = InstallState.Failed(appKey, e.message?.ifBlank { null } ?: "Download failed")
            }
        }
    }

    private suspend fun downloadAndVerify(
        appCtx: Context,
        appKey: String,
        resolved: ResolvedApk,
    ) {
        val apkDir = File(appCtx.cacheDir, "apks").apply { mkdirs() }
        val safeName = appKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val partFile = File(apkDir, "$safeName.apk.part")
        val finalFile = File(apkDir, "$safeName.apk")
        partFile.delete()
        finalFile.delete()

        state = InstallState.Downloading(appKey, 0L, resolved.sizeBytes ?: -1L, null)

        var lastEmitMs = 0L
        var lastEmitPercent = -10

        val dl = withContext(Dispatchers.IO) {
            Net.downloadToFile(
                url = resolved.downloadUrl,
                dest = partFile,
                isCancelled = { activeJob?.isCancelled == true },
                onProgress = { read, total ->
                    val effectiveTotal = if (total > 0) total else (resolved.sizeBytes ?: -1L)
                    val pct = if (effectiveTotal > 0) ((read * 100L) / effectiveTotal).toInt().coerceIn(0, 100) else null
                    val now = SystemClock.elapsedRealtime()
                    // Throttle E Ink redraws: emit only when >= 5% advance OR >= 500ms elapsed.
                    val pctJump = pct != null && (pct - lastEmitPercent >= 5 || pct == 100)
                    val timeJump = now - lastEmitMs >= 500L
                    if (pctJump || timeJump) {
                        lastEmitMs = now
                        if (pct != null) lastEmitPercent = pct
                        scope.launch {
                            if (state is InstallState.Downloading) {
                                state = InstallState.Downloading(appKey, read, effectiveTotal, pct)
                            }
                        }
                    }
                },
            )
        }

        state = InstallState.Verifying(appKey)

        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }

        val archiveInfo = withContext(Dispatchers.IO) {
            Installed.inspectApkFile(appCtx, finalFile)
        }
        if (archiveInfo == null || archiveInfo.packageName.isBlank()) {
            finalFile.delete()
            state = InstallState.Failed(appKey, "Downloaded file is not a valid Android APK.")
            return
        }

        // Persist inspected permissions right away so DetailScreen transparency card updates.
        Repo.recordScannedPermissions(appKey, archiveInfo.permissions)

        val expectedSha = resolved.sha256?.trim()?.lowercase()?.takeIf { it.length == 64 }
        if (expectedSha != null && !expectedSha.equals(dl.sha256, ignoreCase = true)) {
            state = InstallState.ChecksumMismatch(
                appKey = appKey,
                expectedSha256 = expectedSha,
                actualSha256 = dl.sha256,
                apkFile = finalFile,
                archiveInfo = archiveInfo,
                versionName = archiveInfo.versionName.ifBlank { resolved.versionName },
            )
            return
        }

        commitApk(
            appCtx = appCtx,
            appKey = appKey,
            apkFile = finalFile,
            archiveInfo = archiveInfo,
            sha256 = dl.sha256,
            fallbackVersion = resolved.versionName,
        )
    }

    /** Called when user explicitly clicks "Install anyway" after reviewing a SHA-256 mismatch warning. */
    fun proceedAfterChecksumMismatch(context: Context) {
        val mismatch = state as? InstallState.ChecksumMismatch ?: return
        val appCtx = context.applicationContext
        activeJob = scope.launch {
            commitApk(
                appCtx = appCtx,
                appKey = mismatch.appKey,
                apkFile = mismatch.apkFile,
                archiveInfo = mismatch.archiveInfo,
                sha256 = mismatch.actualSha256,
                fallbackVersion = mismatch.versionName,
            )
        }
    }

    private suspend fun commitApk(
        appCtx: Context,
        appKey: String,
        apkFile: File,
        archiveInfo: ApkArchiveInfo,
        sha256: String,
        fallbackVersion: String,
    ) {
        state = InstallState.Installing(appKey)
        val versionName = archiveInfo.versionName.ifBlank { fallbackVersion }

        val committedViaSession = withContext(Dispatchers.IO) {
            try {
                val pi = appCtx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setSize(apkFile.length())
                    if (archiveInfo.packageName.isNotBlank()) {
                        setAppPackageName(archiveInfo.packageName)
                    }
                }
                val sessionId = pi.createSession(params)
                pendingCommit = PendingCommit(
                    sessionId = sessionId,
                    appKey = appKey,
                    packageName = archiveInfo.packageName,
                    versionName = versionName,
                    versionCode = archiveInfo.versionCode,
                    sha256 = sha256,
                    apkFile = apkFile,
                )
                pi.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                        apkFile.inputStream().use { input ->
                            input.copyTo(out, 64 * 1024)
                        }
                        session.fsync(out)
                    }
                    val callbackIntent = Intent(appCtx, InstallResultReceiver::class.java).apply {
                        action = ACTION_INSTALL_RESULT
                        putExtra(EXTRA_APP_KEY, appKey)
                    }
                    // FLAG_MUTABLE is required on Android 12 (API 31) so PackageInstaller can add EXTRA_STATUS / EXTRA_INTENT.
                    val pending = PendingIntent.getBroadcast(
                        appCtx,
                        sessionId,
                        callbackIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                    )
                    session.commit(pending.intentSender)
                }
                true
            } catch (_: Exception) {
                pendingCommit = null
                false
            }
        }

        if (!committedViaSession) {
            // Fallback to proven ACTION_VIEW + FileProvider flow.
            val launched = launchViewInstallFallback(appCtx, apkFile)
            if (!launched) {
                state = InstallState.Failed(appKey, "Could not launch system installer.")
            } else {
                // Save tentative binding on next ON_RESUME rescan; return UI to idle cleanly.
                state = InstallState.Idle
            }
        }
    }

    internal fun onReceiveInstallResult(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val commit = pendingCommit
        val appKey = commit?.appKey ?: intent.getStringExtra(EXTRA_APP_KEY).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        pendingCommit = null
                        state = InstallState.Failed(appKey, "Could not open install confirmation.")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                pendingCommit = null
                if (commit != null) {
                    if (Repo.settings.deleteApkAfterInstall) {
                        commit.apkFile.delete()
                    }
                    Repo.recordInstallSuccess(
                        appKey = commit.appKey,
                        packageName = commit.packageName,
                        versionName = commit.versionName,
                        versionCode = commit.versionCode,
                        sha256 = commit.sha256,
                    )
                    state = InstallState.Succeeded(commit.appKey, commit.packageName, commit.versionName)
                } else {
                    Repo.rescanInstalled()
                    state = InstallState.Idle
                }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                pendingCommit = null
                if (commit != null && Repo.settings.deleteApkAfterInstall) {
                    commit.apkFile.delete()
                }
                state = InstallState.Cancelled(appKey)
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val existingPkg = commit?.packageName.orEmpty()
                pendingCommit = null
                if (commit != null && Repo.settings.deleteApkAfterInstall) {
                    commit.apkFile.delete()
                }
                state = InstallState.SignatureConflict(
                    appKey = appKey,
                    existingPackageName = existingPkg,
                    message = "This app is already installed with a different signature. Uninstall the existing version first, then install again.",
                )
            }
            else -> {
                pendingCommit = null
                if (commit != null && Repo.settings.deleteApkAfterInstall) {
                    commit.apkFile.delete()
                }
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Incompatible APK (wrong CPU architecture or Android version)."
                    PackageInstaller.STATUS_FAILURE_STORAGE ->
                        "Not enough storage space to install."
                    PackageInstaller.STATUS_FAILURE_INVALID ->
                        "Invalid APK file."
                    else -> statusMsg.ifBlank { "Installation failed (code $status)." }
                }
                state = InstallState.Failed(appKey, reason)
            }
        }
    }

    private fun launchViewInstallFallback(context: Context, apkFile: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }

    fun openUnknownSourcesSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (_: Exception) {
        }
    }

    fun launchUninstall(context: Context, packageName: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (_: Exception) {
        }
    }

    fun launchApp(context: Context, packageName: String): Boolean = try {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } else {
            false
        }
    } catch (_: Exception) {
        false
    }

    fun openExternalUrl(context: Context, url: String): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        true
    } catch (_: Exception) {
        false
    }

    fun openInAuroraStore(context: Context, packageId: String): Boolean = try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageId")).apply {
            setPackage(AURORA_STORE_PKG)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        openExternalUrl(context, "https://play.google.com/store/apps/details?id=$packageId")
    }

    fun apkCacheSizeBytes(context: Context): Long {
        val dir = File(context.cacheDir, "apks")
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearApkCache(context: Context) {
        File(context.cacheDir, "apks").listFiles()?.forEach { it.delete() }
    }

    fun appKeyOf(s: InstallState): String? = when (s) {
        InstallState.Idle -> null
        is InstallState.Resolving -> s.appKey
        is InstallState.Downloading -> s.appKey
        is InstallState.Verifying -> s.appKey
        is InstallState.ChecksumMismatch -> s.appKey
        is InstallState.NeedsInstallPermission -> s.appKey
        is InstallState.Installing -> s.appKey
        is InstallState.SignatureConflict -> s.appKey
        is InstallState.Succeeded -> s.appKey
        is InstallState.Cancelled -> s.appKey
        is InstallState.Failed -> s.appKey
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Installer.ACTION_INSTALL_RESULT) {
            Installer.onReceiveInstallResult(context.applicationContext, intent)
        }
    }
}
