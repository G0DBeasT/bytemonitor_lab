package com.godbeast.datamonitor.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import com.godbeast.datamonitor.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object ApkInstaller {
    const val ACTION_INSTALL_RESULT = "${BuildConfig.APPLICATION_ID}.ACTION_INSTALL_RESULT"

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = "package:${context.packageName}".toUri()
        }

    /**
     * Reads the downloaded APK's manifest metadata to verify it is a valid update for this app
     * before handing it to Android's PackageInstaller.
     */
    fun inspectApk(context: Context, apkFile: File): PackageInfo {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } ?: throw IOException("The download is not a valid Android APK.")
        if (info.packageName != context.packageName) {
            throw IOException("The downloaded APK belongs to a different app.")
        }
        if (info.longVersionCode < BuildConfig.VERSION_CODE) {
            throw IOException("The downloaded APK is older than the installed version.")
        }
        return info
    }

    private fun PackageInstaller.abandonIfPresent(sessionId: Int) {
        try {
            abandonSession(sessionId)
        } catch (_: RuntimeException) {
            // The installer may have discarded the session already. Preserve any commit error.
        }
    }

    suspend fun commitInstallSession(
        context: Context,
        apkFile: File,
        expectedVersion: String,
    ) = withContext(Dispatchers.IO) {
        val info = inspectApk(context, apkFile)
        // Older GitHub assets can have the same version code as the installed app.
        if (info.versionName != expectedVersion) {
            throw IOException("The APK version (${info.versionName}) does not match release v$expectedVersion.")
        }

        val packageInstaller = context.packageManager.packageInstaller

        // Abandon any stale incomplete sessions owned by ByteMonitor to avoid conflicts
        packageInstaller.mySessions.forEach { session ->
            if (!session.isActive) {
                packageInstaller.abandonIfPresent(session.sessionId)
            }
        }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        var committed = false
        try {
            packageInstaller.openSession(sessionId).use { session ->
                session.openWrite("bytemonitor_update.apk", 0, apkFile.length()).use { outStream ->
                    FileInputStream(apkFile).use { inStream ->
                        inStream.copyTo(outStream, bufferSize = 32 * 1024)
                    }
                    session.fsync(outStream)
                }

                val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = ACTION_INSTALL_RESULT
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)

                ensureActive()
                session.commit(pendingIntent.intentSender)
                committed = true
            }
        } finally {
            if (!committed) {
                packageInstaller.abandonIfPresent(sessionId)
            }
        }
    }
}
