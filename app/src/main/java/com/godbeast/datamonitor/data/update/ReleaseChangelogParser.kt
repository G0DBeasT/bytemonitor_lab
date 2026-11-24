package com.godbeast.datamonitor.data.update

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class ChangelogSection(
    val title: String,
    val items: List<String>,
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
    val rawBody: String = "",
)

/**
 * Pure markdown changelog parser and ETag-cached GitHub Releases fetcher.
 */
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
     * Fetches up to 50 releases from GitHub with 6-hour disk caching and ETag headers.
     */
    suspend fun fetchAllReleases(
        context: Context,
        repoOwner: String = "G0DBeasT",
        repoName: String = "bytemonitor",
    ): List<AppReleaseInfo> = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, "releases_cache.json")
        val etagFile = File(context.filesDir, "releases_etag.txt")
        val sixHoursMillis = TimeUnit.HOURS.toMillis(6)
        val now = System.currentTimeMillis()

        if (cacheFile.exists() && (now - cacheFile.lastModified() < sixHoursMillis)) {
            try {
                val parsed = parseReleasesJson(cacheFile.readText())
                if (parsed.isNotEmpty()) return@withContext parsed
            } catch (e: Exception) {
                Log.w("AppUpdateHelper", "Failed to parse cached releases, re-fetching", e)
            }
        }

        val jsonContent: String = try {
            val url = URL("https://api.github.com/repos/$repoOwner/$repoName/releases?per_page=50")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ByteMonitor-Android-App")
                if (etagFile.exists() && cacheFile.exists()) {
                    val etag = etagFile.readText().trim()
                    if (etag.isNotEmpty()) setRequestProperty("If-None-Match", etag)
                }
                connectTimeout = 10_000
                readTimeout = 10_000
            }

            when (val responseCode = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED if cacheFile.exists() -> {
                    cacheFile.setLastModified(now)
                    cacheFile.readText()
                }
                HttpURLConnection.HTTP_OK -> {
                    conn.getHeaderField("ETag")?.takeIf { it.isNotBlank() }?.let {
                        etagFile.writeText(it.trim())
                    }
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    cacheFile.writeText(body)
                    cacheFile.setLastModified(now)
                    body
                }
                else -> {
                    if (cacheFile.exists()) cacheFile.readText()
                    else throw IOException("GitHub API returned code $responseCode")
                }
            }
        } catch (e: Exception) {
            Log.e("AppUpdateHelper", "Failed to fetch releases from GitHub", e)
            if (cacheFile.exists()) cacheFile.readText() else throw e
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
                    if (asset.getString("name").endsWith(".apk", ignoreCase = true)) {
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

            val publishedDateStr = runCatching {
                val publishedAt = obj.optString("published_at", "")
                if (publishedAt.isNotEmpty()) formatter.format(Instant.parse(publishedAt)) else ""
            }.getOrDefault("")

            AppReleaseInfo(
                tagName = tag,
                versionClean = tag.removePrefix("v"),
                publishedDate = publishedDateStr,
                isPreRelease = obj.optBoolean("prerelease", false),
                htmlUrl = obj.optString("html_url", "https://github.com/G0DBeasT/bytemonitor/releases"),
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize,
                sections = sections,
                featureCount = featureCount,
                fixCount = fixCount,
                optimizationCount = optCount,
                rawBody = body,
            )
        }
    }
}
