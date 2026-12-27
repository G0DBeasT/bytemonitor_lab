package com.godbeast.datamonitor.data.update

import android.content.Context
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

enum class ChangelogCategory(val displayTitle: String) {
    NEW("New"),
    FIXES("Fixes"),
    PERFORMANCE("Performance"),
    OTHER("Changes"),
}

@Serializable
data class ChangelogSection(
    val title: String,
    val category: ChangelogCategory,
    val items: List<String>,
)

@Serializable
data class AppReleaseInfo(
    val tagName: String,
    val publishedEpochMillis: Long,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val sections: List<ChangelogSection>,
) {
    val versionClean: String get() = tagName.removePrefix("v").removePrefix("V")

    // Compute this on every cache load so yesterday's "Today" never persists.
    @Transient
    val relativeDate = if (publishedEpochMillis > 0L) {
        ReleaseChangelogParser.formatRelativeDate(Instant.ofEpochMilli(publishedEpochMillis))
    } else ""
}

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val body: String? = null,
    val assets: List<Asset> = emptyList(),
)

@Serializable
private data class Asset(
    val name: String,
    @SerialName("browser_download_url") val url: String = "",
    val size: Long = 0,
)

object ReleaseChangelogParser {
    private const val CACHE_FILE = "latest_release_cache.json"
    private const val ETAG_FILE = "latest_release_etag.txt"
    private val cacheTtlMillis = TimeUnit.HOURS.toMillis(3)
    private val json = Json { ignoreUnknownKeys = true }
    private val stableTag = Regex("""[vV]?\d+(\.\d+){0,2}(\+[0-9A-Za-z.-]+)?""")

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
        pattern = "^\\*{0,2}full\\s+changelog\\*{0,2}:?(?:\\s*https?://\\S+)?$",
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

    fun clearCache(context: Context) {
        for (name in listOf(CACHE_FILE, ETAG_FILE, "releases_cache.json", "releases_etag.txt")) {
            File(context.filesDir, name).delete()
        }
    }

    private fun readCache(file: File): AppReleaseInfo? =
        if (file.isFile) runCatching { json.decodeFromString<AppReleaseInfo>(file.readText()) }.getOrNull()
        else null

    private fun File.isFresh() = System.currentTimeMillis() - lastModified() in 0 until cacheTtlMillis

    internal suspend fun cachedRelease(context: Context): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, CACHE_FILE)
        if (file.isFresh()) readCache(file) else null
    }

    suspend fun fetchLatestRelease(
        context: Context,
        repoOwner: String = "G0DBeasT",
        repoName: String = "bytemonitor_lab",
        forceRefresh: Boolean = false,
    ): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, CACHE_FILE)
        val etagFile = File(context.filesDir, ETAG_FILE)
        val cached = if (forceRefresh) null else readCache(cacheFile)
        if (cached != null && cacheFile.isFresh()) {
            return@withContext cached
        }

        val url = URL("https://api.github.com/repos/$repoOwner/$repoName/releases?per_page=10")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "ByteMonitor-Android-App")
            if (cached != null && etagFile.isFile) {
                conn.setRequestProperty("If-None-Match", etagFile.readText().trim())
            }
            conn.connectTimeout = 12_000
            conn.readTimeout = 12_000
            val latest = when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED if cached != null -> {
                    cacheFile.setLastModified(System.currentTimeMillis())
                    return@withContext cached
                }
                HttpURLConnection.HTTP_OK -> conn.inputStream.bufferedReader().use {
                    parseLatestRelease(it.readText())
                }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("GitHub API returned HTTP $code")
            }
            ensureActive()
            // Cache only the selected release. A forced check must never report stale data.
            etagFile.delete()
            if (latest == null) {
                cacheFile.delete()
            } else {
                cacheFile.writeText(json.encodeToString(latest))
                conn.getHeaderField("ETag")?.takeIf { it.isNotBlank() }?.let { etagFile.writeText(it) }
            }
            latest
        } catch (e: IOException) {
            cached ?: throw e
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseLatestRelease(response: String): AppReleaseInfo? {
        val releases = json.decodeFromString<List<GitHubRelease>>(response)
        val stable = releases.filter { !it.draft && !it.prerelease && stableTag.matches(it.tag) }
        val candidates = stable.map { release ->
            val apks = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) && it.url.isNotBlank() }
            val apk = apks.firstOrNull {
                !it.name.contains("debug", ignoreCase = true) && !it.name.contains("unsigned", ignoreCase = true)
            } ?: apks.firstOrNull()
            AppReleaseInfo(
                tagName = release.tag,
                publishedEpochMillis = release.publishedAt?.let {
                    runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
                } ?: 0L,
                apkDownloadUrl = apk?.url,
                apkFileName = apk?.name,
                apkSizeBytes = apk?.size ?: 0L,
                sections = parseSections(release.body.orEmpty()),
            )
        }
        return AppUpdateHelper.sortReleasesNewestFirst(candidates).firstOrNull()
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
}
