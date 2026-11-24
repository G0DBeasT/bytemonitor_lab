package com.godbeast.datamonitor.data.update

import android.content.Context
import android.util.Log
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.data.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class UpdateResult {
    object NoUpdateAvailable : UpdateResult()
    data class GitHubUpdateAvailable(
        val tag: String,
        val downloadUrl: String,
        val releaseNotes: String?,
        val latestRelease: AppReleaseInfo,
        val allReleases: List<AppReleaseInfo>,
        val isUpdateAvailable: Boolean = true,
    ) : UpdateResult()
    data class Error(val exception: Throwable) : UpdateResult()
}

/**
 * Checks GitHub Releases for newer ByteMonitor versions using SemVer comparison.
 */
class AppUpdateHelper(
    context: Context,
    private val preferencesRepository: UserPreferencesRepository,
) {
    private val context: Context = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO)

    fun cleanup() {
        scope.cancel()
    }

    fun checkForUpdates(
        forceGitHubCheck: Boolean = false,
        callback: (UpdateResult) -> Unit,
    ) {
        scope.launch {
            try {
                val releases = ReleaseChangelogParser.fetchAllReleases(context)
                if (releases.isEmpty()) {
                    withContext(Dispatchers.Main) { callback(UpdateResult.NoUpdateAvailable) }
                    return@launch
                }

                val latest = releases.first()
                val latestVersion = latest.versionClean.trim()
                val currentVersion = BuildConfig.VERSION_NAME
                Log.d("AppUpdateHelper", "GitHub version check: current=$currentVersion, latest=$latestVersion")
                val isNewer = isNewerVersion(currentVersion, latestVersion)

                if (isNewer) {
                    val ignored = preferencesRepository.ignoredUpdateVersion.first()
                    if (ignored != latest.tagName || forceGitHubCheck) {
                        withContext(Dispatchers.Main) {
                            callback(
                                UpdateResult.GitHubUpdateAvailable(
                                    tag = latest.tagName,
                                    downloadUrl = latest.htmlUrl,
                                    releaseNotes = latest.rawBody.ifBlank { null },
                                    latestRelease = latest,
                                    allReleases = releases,
                                    isUpdateAvailable = true,
                                ),
                            )
                        }
                        return@launch
                    }
                }

                val result = if (forceGitHubCheck) {
                    UpdateResult.GitHubUpdateAvailable(
                        tag = latest.tagName,
                        downloadUrl = latest.htmlUrl,
                        releaseNotes = latest.rawBody.ifBlank { null },
                        latestRelease = latest,
                        allReleases = releases,
                        isUpdateAvailable = isNewer,
                    )
                } else {
                    UpdateResult.NoUpdateAvailable
                }
                withContext(Dispatchers.Main) { callback(result) }
            } catch (e: Exception) {
                Log.e("AppUpdateHelper", "GitHub update check failed", e)
                withContext(Dispatchers.Main) { callback(UpdateResult.Error(e)) }
            }
        }
    }

    fun isNewerVersion(current: String, latest: String): Boolean =
        Companion.isNewerVersion(current, latest)

    companion object {
        fun isNewerVersion(current: String, latest: String): Boolean {
            val curClean = current.trim().removePrefix("v").removePrefix("V")
            val latClean = latest.trim().removePrefix("v").removePrefix("V")

            val currentBase = curClean.substringBefore("-").trim()
            val latestBase = latClean.substringBefore("-").trim()

            val currentParts = currentBase.split(".").mapNotNull { it.toIntOrNull() }
            val latestParts = latestBase.split(".").mapNotNull { it.toIntOrNull() }
            val length = maxOf(currentParts.size, latestParts.size)
            for (i in 0 until length) {
                val currVal = currentParts.getOrElse(i) { 0 }
                val latVal = latestParts.getOrElse(i) { 0 }
                if (latVal > currVal) return true
                if (latVal < currVal) return false
            }

            val currentHasPre = curClean.contains("-")
            val latestHasPre = latClean.contains("-")
            if (currentHasPre && !latestHasPre) return true
            if (!currentHasPre && latestHasPre) return false
            if (currentHasPre && latestHasPre) {
                return comparePreReleaseIdentifiers(
                    latClean.substringAfter("-"),
                    curClean.substringAfter("-"),
                ) > 0
            }
            return false
        }

        private fun comparePreReleaseIdentifiers(a: String, b: String): Int {
            val aParts = a.split(".")
            val bParts = b.split(".")
            val length = maxOf(aParts.size, bParts.size)
            for (i in 0 until length) {
                val aP = aParts.getOrNull(i) ?: return -1
                val bP = bParts.getOrNull(i) ?: return 1
                val aNum = aP.toIntOrNull()
                val bNum = bP.toIntOrNull()
                val cmp = if (aNum != null && bNum != null) aNum.compareTo(bNum) else aP.compareTo(bP)
                if (cmp != 0) return cmp
            }
            return 0
        }
    }
}
