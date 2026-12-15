package com.godbeast.datamonitor.data.update

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

enum class ChangelogCategory(val displayTitle: String) {
    NEW("New"),
    FIXES("Fixes"),
    PERFORMANCE("Performance"),
    OTHER("Changes"),
}

data class ChangelogSection(
    val title: String,
    val category: ChangelogCategory,
    val items: List<String>,
)

data class AppReleaseInfo(
    val tagName: String,
    val versionClean: String,
    val publishedDate: String,
    val relativeDate: String,
    val publishedEpochMillis: Long,
    val isPreRelease: Boolean,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val sections: List<ChangelogSection>,
    val featureCount: Int,
    val fixCount: Int,
    val optimizationCount: Int,
    val rawBody: String = "",
)

object ReleaseChangelogParser {

    fun classifyCategory(rawTitle: String): ChangelogCategory {
        val lower = rawTitle.lowercase(Locale.ROOT)
        return when {
            lower.contains("feat") || lower.contains("new") || lower.contains("add") || lower.contains("highlight") ->
                ChangelogCategory.NEW
            lower.contains("fix") || lower.contains("bug") ->
                ChangelogCategory.FIXES
            lower.contains("perf") || lower.contains("optim") || lower.contains("improv") || lower.contains("refactor") ->
                ChangelogCategory.PERFORMANCE
            else -> ChangelogCategory.OTHER
        }
    }

    private val conventionalPrefixRegex = Regex(
        pattern = "^(feat|feature|add|added|new|fix|fixed|bugfix|hotfix|perf|optim|refactor|docs|chore)(?:\\([^)]*\\))?!?:\\s*",
        option = RegexOption.IGNORE_CASE,
    )

    private val fullChangelogLineRegex = Regex(
        pattern = "^\\*{0,2}full\\s+changelog\\*{0,2}:?\\s*https?://\\S+$",
        option = RegexOption.IGNORE_CASE,
    )

    private fun inferInlineCategory(item: String): Pair<ChangelogCategory?, String> {
        val match = conventionalPrefixRegex.find(item) ?: return null to item
        val keyword = match.groupValues[1].lowercase(Locale.ROOT)
        val stripped = item.removeRange(match.range).trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        val category = when (keyword) {
            "feat", "feature", "add", "added", "new" -> ChangelogCategory.NEW
            "fix", "fixed", "bugfix", "hotfix" -> ChangelogCategory.FIXES
            "perf", "optim", "refactor" -> ChangelogCategory.PERFORMANCE
            else -> ChangelogCategory.OTHER
        }
        return category to stripped
    }

    fun parseSections(markdownBody: String): List<ChangelogSection> {
        val grouped = linkedMapOf<ChangelogCategory, MutableList<String>>()
        var currentHeaderCategory: ChangelogCategory? = null
        var isGenericHeader = true

        markdownBody.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || fullChangelogLineRegex.matches(line)) return@forEach

            when {
                line.startsWith("### ") || line.startsWith("## ") -> {
                    val title = line.removePrefix("### ").removePrefix("## ").trim()
                    val lower = title.lowercase(Locale.ROOT)
                    if (lower.contains("what's changed") || lower.contains("whats changed") || lower == "changelog") {
                        isGenericHeader = true
                        currentHeaderCategory = null
                    } else {
                        isGenericHeader = false
                        currentHeaderCategory = classifyCategory(title)
                    }
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    // Convert markdown PR links ([#1473](https://...)) -> (#1473), GitHub "by @user in .../pull/123" -> (#123), strip commit hashes
                    val cleaned = line.drop(2)
                        .replace(Regex("\\s+by\\s+@[\\w-]+\\s+in\\s+https?://github\\.com/[^\\s)]+/pull/([0-9]+)"), " (#$1)")
                        .replace(Regex("\\[\\s*(#[0-9]+)\\s*\\]\\([^)]+\\)"), "$1")
                        .replace(Regex("\\s*\\([a-f0-9]{7,40}\\)"), "")
                        .replace(Regex("\\s*\\[[a-f0-9]{7,40}\\]\\([^)]+\\)"), "")
                        .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
                        .trim()

                    if (cleaned.isEmpty() || fullChangelogLineRegex.matches(cleaned)) return@forEach

                    val (inlineCategory, normalizedText) = inferInlineCategory(cleaned)
                    val headerCategory = currentHeaderCategory
                    val targetCategory = when {
                        !isGenericHeader && headerCategory != null -> headerCategory
                        inlineCategory != null -> inlineCategory
                        else -> ChangelogCategory.NEW
                    }
                    val finalText = if (isGenericHeader && inlineCategory != null) normalizedText else cleaned
                    if (finalText.isNotEmpty()) {
                        grouped.getOrPut(targetCategory) { mutableListOf() }.add(finalText)
                    }
                }
            }
        }

        return grouped.entries
            .sortedBy { it.key.ordinal }
            .map { (cat, items) ->
                ChangelogSection(
                    title = cat.displayTitle,
                    category = cat,
                    items = items.toList(),
                )
            }
    }

    suspend fun fetchAllReleases(
        context: Context,
        repoOwner: String = "G0DBeasT",
        repoName: String = "bytemonitor_lab",
        forceRefresh: Boolean = false,
    ): List<AppReleaseInfo> = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, "releases_cache.json")
        val etagFile = File(context.filesDir, "releases_etag.txt")
        val cacheTtlMillis = TimeUnit.HOURS.toMillis(6)
        val now = System.currentTimeMillis()

        if (!forceRefresh && cacheFile.exists() && (now - cacheFile.lastModified() < cacheTtlMillis)) {
            runCatching { parseReleasesJson(cacheFile.readText()) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return@withContext it }
        }

        val jsonContent: String = try {
            val url = URL("https://api.github.com/repos/$repoOwner/$repoName/releases?per_page=50")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ByteMonitor-Android-App")
                if (!forceRefresh && etagFile.exists() && cacheFile.exists()) {
                    val etag = etagFile.readText().trim()
                    if (etag.isNotEmpty()) setRequestProperty("If-None-Match", etag)
                }
                connectTimeout = 12_000
                readTimeout = 12_000
            }

            try {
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
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e("ReleaseChangelogParser", "Failed to fetch releases from GitHub", e)
            if (cacheFile.exists()) cacheFile.readText() else throw e
        }

        parseReleasesJson(jsonContent)
    }

    internal fun formatRelativeDate(
        instant: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): String {
        val releaseDate = instant.atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(releaseDate, today)
        return when {
            days <= 0L -> "Today"
            days == 1L -> "Yesterday"
            days in 2L..10L -> "$days days ago"
            else -> DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH).format(releaseDate)
        }
    }

    private fun parseReleasesJson(jsonStr: String): List<AppReleaseInfo> {
        val array = JSONArray(jsonStr)
        val zone = ZoneId.systemDefault()
        val fullFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH).withZone(zone)

        return List(array.length()) { idx ->
            val obj = array.getJSONObject(idx)
            val tag = obj.getString("tag_name")
            val body = obj.optString("body", "")
            val sections = parseSections(body)
            val assets = obj.optJSONArray("assets")
            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.getString("browser_download_url")
                        apkName = name
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            val featureCount = sections.filter { it.category == ChangelogCategory.NEW }.sumOf { it.items.size }
            val fixCount = sections.filter { it.category == ChangelogCategory.FIXES }.sumOf { it.items.size }
            val optCount = sections.filter { it.category == ChangelogCategory.PERFORMANCE }.sumOf { it.items.size }

            val publishedInstant = runCatching {
                val raw = obj.optString("published_at", "")
                if (raw.isNotEmpty()) Instant.parse(raw) else null
            }.getOrNull()

            AppReleaseInfo(
                tagName = tag,
                versionClean = tag.removePrefix("v").removePrefix("V"),
                publishedDate = publishedInstant?.let { fullFormatter.format(it) }.orEmpty(),
                relativeDate = publishedInstant?.let { formatRelativeDate(it, zone) }.orEmpty(),
                publishedEpochMillis = publishedInstant?.toEpochMilli() ?: 0L,
                isPreRelease = obj.optBoolean("prerelease", false),
                htmlUrl = obj.optString("html_url", "https://github.com/G0DBeasT/bytemonitor_lab/releases"),
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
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
