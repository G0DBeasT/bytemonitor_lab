package com.godbeast.datamonitor.utils

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class ChangelogSection(
    val title: String, // e.g., "Features", "Bug Fixes", "Optimizations / Performance"
    val items: List<String>
)

data class AppReleaseInfo(
    val tagName: String,
    val versionClean: String,
    val publishedDate: String,
    val isPreRelease: Boolean,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val sections: List<ChangelogSection>,
    val featureCount: Int,
    val fixCount: Int,
    val optimizationCount: Int,
    val rawBody: String = ""
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : UpdateDownloadState {
        val progress: Float get() = if (totalBytes > 0) (bytesRead.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

sealed class UpdateResult {
    object NoUpdateAvailable : UpdateResult()
    data class PlayStoreUpdateAvailable(val appUpdateInfo: AppUpdateInfo) : UpdateResult()
    data class GitHubUpdateAvailable(
        val tag: String,
        val downloadUrl: String,
        val releaseNotes: String?,
        val latestRelease: AppReleaseInfo,
        val allReleases: List<AppReleaseInfo>,
        val isUpdateAvailable: Boolean = true
    ) : UpdateResult()
    data class Error(val exception: Throwable) : UpdateResult()
}

object ReleaseChangelogParser {

    fun parseSections(markdownBody: String): List<ChangelogSection> {
        val sections = mutableListOf<ChangelogSection>()
        var currentTitle = "Highlights"
        val currentItems = mutableListOf<String>()

        markdownBody.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("### ") || line.startsWith("## ") -> {
                    if (currentItems.isNotEmpty()) {
                        sections += ChangelogSection(currentTitle, currentItems.toList())
                        currentItems.clear()
                    }
                    currentTitle = line.removePrefix("### ").removePrefix("## ").trim()
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    val cleaned = line.drop(2)
                        .replace(Regex("\\(\\s*#?[0-9]+\\s*\\)"), "")
                        .replace(Regex("\\(\\s*\\[#[0-9]+\\]\\([^)]+\\)\\s*\\)"), "")
                        .replace(Regex("\\[#[0-9]+\\]\\([^)]+\\)"), "")
                        .replace(Regex("\\([a-f0-9]{7,40}\\)"), "")
                        .replace(Regex("\\[[a-f0-9]{7,40}\\]\\([^)]+\\)"), "")
                        .trim()
                    if (cleaned.isNotEmpty()) currentItems += cleaned
                }
            }
        }
        if (currentItems.isNotEmpty()) {
            sections += ChangelogSection(currentTitle, currentItems.toList())
        }
        return sections
    }

    /**
     * Fetches up to 50 releases from GitHub with 6-hour disk caching and ETag headers
     * to avoid GitHub API rate limits and provide instant offline loading.
     */
    suspend fun fetchAllReleases(
        context: Context,
        repoOwner: String = "G0DBeasT",
        repoName: String = "ByteMonitor"
    ): List<AppReleaseInfo> = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, "releases_cache.json")
        val etagFile = File(context.filesDir, "releases_etag.txt")
        val sixHoursMillis = TimeUnit.HOURS.toMillis(6)
        val now = System.currentTimeMillis()

        // 1. Return fresh cache directly if within TTL
        if (cacheFile.exists() && (now - cacheFile.lastModified() < sixHoursMillis)) {
            try {
                val json = cacheFile.readText()
                val parsed = parseReleasesJson(json)
                if (parsed.isNotEmpty()) return@withContext parsed
            } catch (e: Exception) {
                Log.w("AppUpdateHelper", "Failed to parse cached releases, re-fetching", e)
            }
        }

        // 2. Query GitHub API with ETag If-None-Match header
        var jsonContent: String? = null
        try {
            val url = URL("https://api.github.com/repos/$repoOwner/$repoName/releases?per_page=50")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ByteMonitor-Android-App")
                if (etagFile.exists() && cacheFile.exists()) {
                    val etag = etagFile.readText().trim()
                    if (etag.isNotEmpty()) {
                        setRequestProperty("If-None-Match", etag)
                    }
                }
                connectTimeout = 10_000
                readTimeout = 10_000
            }

            val responseCode = conn.responseCode
            if (responseCode == HttpURLConnection.HTTP_NOT_MODIFIED && cacheFile.exists()) {
                // 304 Not Modified: Cache is still valid!
                cacheFile.setLastModified(now)
                jsonContent = cacheFile.readText()
            } else if (responseCode == HttpURLConnection.HTTP_OK) {
                val newEtag = conn.getHeaderField("ETag")
                if (!newEtag.isNullOrBlank()) {
                    etagFile.writeText(newEtag.trim())
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                cacheFile.writeText(body)
                cacheFile.setLastModified(now)
                jsonContent = body
            } else if (cacheFile.exists()) {
                // Non-200 and not 304: fall back to existing cache if available
                jsonContent = cacheFile.readText()
            } else {
                throw IOException("GitHub API returned code $responseCode")
            }
        } catch (e: Exception) {
            Log.e("AppUpdateHelper", "Failed to fetch releases from GitHub", e)
            if (cacheFile.exists()) {
                jsonContent = cacheFile.readText()
            } else {
                throw e
            }
        }

        return@withContext parseReleasesJson(jsonContent)
    }

    private fun parseReleasesJson(jsonStr: String): List<AppReleaseInfo> {
        val array = JSONArray(jsonStr)
        val formatter = DateTimeFormatter.ofPattern("dd MMM yyyy").withZone(ZoneId.systemDefault())

        return List(array.length()) { idx ->
            val obj = array.getJSONObject(idx)
            val tag = obj.getString("tag_name")
            val body = obj.optString("body", "")
            val sections = parseSections(body)
            val assets = obj.optJSONArray("assets")
            var apkUrl: String? = null
            var apkSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.getString("browser_download_url")
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            val featureCount = sections.filter { it.title.contains("feat", true) }.sumOf { it.items.size }
            val fixCount = sections.filter { it.title.contains("fix", true) }.sumOf { it.items.size }
            val optCount = sections.filter {
                it.title.contains("perf", true) || it.title.contains("optim", true)
            }.sumOf { it.items.size }

            val publishedDateStr = try {
                val publishedAt = obj.optString("published_at", "")
                if (publishedAt.isNotEmpty()) {
                    formatter.format(Instant.parse(publishedAt))
                } else {
                    ""
                }
            } catch (_: Exception) {
                ""
            }

            AppReleaseInfo(
                tagName = tag,
                versionClean = tag.removePrefix("v"),
                publishedDate = publishedDateStr,
                isPreRelease = obj.optBoolean("prerelease", false),
                htmlUrl = obj.optString("html_url", "https://github.com/G0DBeasT/ByteMonitor/releases"),
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize,
                sections = sections,
                featureCount = featureCount,
                fixCount = fixCount,
                optimizationCount = optCount,
                rawBody = body
            )
        }
    }
}

class AppUpdateHelper(
    private val context: Context,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    private var downloadJob: Job? = null

    fun resetDownloadState() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadState.value = UpdateDownloadState.Idle
    }

    fun checkForUpdates(
        forceGitHubCheck: Boolean = false,
        callback: (UpdateResult) -> Unit
    ) {
        val installer = getInstallerPackageName(context)
        Log.d("AppUpdateHelper", "Detected installer package: $installer")

        if (installer == "com.android.vending" && !forceGitHubCheck) {
            checkPlayStore(callback)
        } else {
            checkGitHub(forceGitHubCheck, callback)
        }
    }

    private fun checkPlayStore(callback: (UpdateResult) -> Unit) {
        try {
            val appUpdateManager = AppUpdateManagerFactory.create(context)
            appUpdateManager.appUpdateInfo.addOnSuccessListener { appUpdateInfo ->
                if (appUpdateInfo.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                    appUpdateInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
                ) {
                    callback(UpdateResult.PlayStoreUpdateAvailable(appUpdateInfo))
                } else {
                    callback(UpdateResult.NoUpdateAvailable)
                }
            }.addOnFailureListener { e ->
                Log.e("AppUpdateHelper", "Play Store update check failed", e)
                callback(UpdateResult.Error(e))
            }
        } catch (e: Exception) {
            Log.e("AppUpdateHelper", "Play Store AppUpdateManager instantiation failed", e)
            callback(UpdateResult.Error(e))
        }
    }

    private fun checkGitHub(forceCheck: Boolean, callback: (UpdateResult) -> Unit) {
        scope.launch {
            try {
                val releases = ReleaseChangelogParser.fetchAllReleases(context)
                if (releases.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        callback(UpdateResult.NoUpdateAvailable)
                    }
                    return@launch
                }

                val latest = releases.first()
                val latestVersion = latest.versionClean.trim()
                val currentVersion = BuildConfig.VERSION_NAME

                Log.d("AppUpdateHelper", "GitHub version check: current=$currentVersion, latest=$latestVersion")
                val isNewer = isNewerVersion(currentVersion, latestVersion)

                if (isNewer) {
                    val ignored = preferencesRepository.ignoredUpdateVersion.first()
                    if (ignored != latest.tagName || forceCheck) {
                        withContext(Dispatchers.Main) {
                            callback(
                                UpdateResult.GitHubUpdateAvailable(
                                    tag = latest.tagName,
                                    downloadUrl = latest.htmlUrl,
                                    releaseNotes = latest.rawBody.ifBlank { null },
                                    latestRelease = latest,
                                    allReleases = releases,
                                    isUpdateAvailable = true
                                )
                            )
                        }
                        return@launch
                    }
                }

                if (forceCheck) {
                    // When user manually taps "Check for Updates" from Settings, open timeline even if up to date
                    withContext(Dispatchers.Main) {
                        callback(
                            UpdateResult.GitHubUpdateAvailable(
                                tag = latest.tagName,
                                downloadUrl = latest.htmlUrl,
                                releaseNotes = latest.rawBody.ifBlank { null },
                                latestRelease = latest,
                                allReleases = releases,
                                isUpdateAvailable = isNewer
                            )
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        callback(UpdateResult.NoUpdateAvailable)
                    }
                }
            } catch (e: Exception) {
                Log.e("AppUpdateHelper", "GitHub update check failed", e)
                withContext(Dispatchers.Main) {
                    callback(UpdateResult.Error(e))
                }
            }
        }
    }

    fun downloadAndInstallApk(release: AppReleaseInfo) {
        val downloadUrl = release.apkDownloadUrl
        if (downloadUrl.isNullOrBlank()) {
            _downloadState.value = UpdateDownloadState.Error("No APK attachment found for release ${release.tagName}")
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            try {
                _downloadState.value = UpdateDownloadState.Downloading(0L, release.apkSizeBytes)
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val targetFile = File(updatesDir, "bytemonitor-${release.versionClean}.apk")

                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .build()

                val request = Request.Builder()
                    .url(downloadUrl)
                    .header("User-Agent", "ByteMonitor-Android-App")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Server returned HTTP ${response.code}")
                    }
                    val body = response.body
                    val totalBytes = if (body.contentLength() > 0) body.contentLength() else release.apkSizeBytes

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(8192)
                            var bytesReadTotal = 0L
                            var read: Int
                            var lastProgressTime = 0L

                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                                bytesReadTotal += read

                                val now = System.currentTimeMillis()
                                if (now - lastProgressTime > 80 || bytesReadTotal == totalBytes) {
                                    lastProgressTime = now
                                    _downloadState.value = UpdateDownloadState.Downloading(bytesReadTotal, totalBytes)
                                }
                            }
                            output.flush()
                        }
                    }
                }

                _downloadState.value = UpdateDownloadState.ReadyToInstall(targetFile)
                withContext(Dispatchers.Main) {
                    installApk(targetFile)
                }
            } catch (e: Exception) {
                Log.e("AppUpdateHelper", "Error streaming APK update", e)
                _downloadState.value = UpdateDownloadState.Error(e.localizedMessage ?: "Download failed")
            }
        }
    }

    fun installApk(file: File) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e("AppUpdateHelper", "Failed to launch installer intent", e)
            _downloadState.value = UpdateDownloadState.Error(e.localizedMessage ?: "Failed to launch package installer")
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

            // Major, minor, patch are equal; check pre-release precedence (SemVer 2.0.0)
            val currentHasPre = curClean.contains("-")
            val latestHasPre = latClean.contains("-")

            if (currentHasPre && !latestHasPre) return true // Pre-release upgrading to stable
            if (!currentHasPre && latestHasPre) return false // Stable will not downgrade to pre-release
            if (currentHasPre && latestHasPre) {
                val curPre = curClean.substringAfter("-")
                val latPre = latClean.substringAfter("-")
                return comparePreReleaseIdentifiers(latPre, curPre) > 0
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
                val cmp = if (aNum != null && bNum != null) {
                    aNum.compareTo(bNum)
                } else {
                    aP.compareTo(bP)
                }
                if (cmp != 0) return cmp
            }
            return 0
        }
    }

    internal fun getInstallerPackageName(context: Context): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
        } catch (e: Exception) {
            null
        }
    }
}
