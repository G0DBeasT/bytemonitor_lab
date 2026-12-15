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
                val sortedReleases = sortReleasesNewestFirst(releases.filterNot { it.isPreRelease })
                if (sortedReleases.isEmpty()) {
                    withContext(Dispatchers.Main) { callback(UpdateResult.NoUpdateAvailable) }
                    return@launch
                }

                val latest = sortedReleases.first()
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
                                    allReleases = sortedReleases,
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
                        allReleases = sortedReleases,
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
        fun isNewerVersion(current: String, latest: String): Boolean =
            compareVersions(latest, current) > 0

        /**
         * SemVer comparator: returns > 0 if [a] is newer than [b], < 0 if older, 0 if equal.
         */
        fun compareVersions(a: String, b: String): Int {
            val aClean = a.trim().removePrefix("v").removePrefix("V")
            val bClean = b.trim().removePrefix("v").removePrefix("V")

            val aBase = aClean.substringBefore("-").trim()
            val bBase = bClean.substringBefore("-").trim()

            val aParts = aBase.split(".").mapNotNull { it.toIntOrNull() }
            val bParts = bBase.split(".").mapNotNull { it.toIntOrNull() }
            val length = maxOf(aParts.size, bParts.size)
            for (i in 0 until length) {
                val aVal = aParts.getOrElse(i) { 0 }
                val bVal = bParts.getOrElse(i) { 0 }
                if (aVal != bVal) return aVal.compareTo(bVal)
            }

            val aHasPre = aClean.contains("-")
            val bHasPre = bClean.contains("-")
            if (!aHasPre && bHasPre) return 1
            if (aHasPre && !bHasPre) return -1
            if (aHasPre && bHasPre) {
                return comparePreReleaseIdentifiers(
                    aClean.substringAfter("-"),
                    bClean.substringAfter("-"),
                )
            }
            return 0
        }

        /**
         * Sorts releases strictly by SemVer descending (tie-broken by publish timestamp descending)
         * so index 0 is always the highest release regardless of GitHub API ordering.
         */
        fun sortReleasesNewestFirst(releases: List<AppReleaseInfo>): List<AppReleaseInfo> =
            releases.sortedWith(
                Comparator { r1, r2 ->
                    val verCmp = compareVersions(r2.versionClean, r1.versionClean)
                    if (verCmp != 0) verCmp else r2.publishedEpochMillis.compareTo(r1.publishedEpochMillis)
                },
            )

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
