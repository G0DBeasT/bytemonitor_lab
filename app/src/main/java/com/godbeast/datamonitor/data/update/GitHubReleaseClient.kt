package com.godbeast.datamonitor.data.update

/**
 * SemVer comparison and release ordering utilities for ByteMonitor in-app updates.
 */
object AppUpdateHelper {

    fun isNewerVersion(current: String, latest: String): Boolean =
        compareVersions(latest, current) > 0

    /**
     * SemVer comparator: returns > 0 if [a] is newer than [b], < 0 if older, 0 if equal.
     */
    fun compareVersions(a: String, b: String): Int {
        val aClean = a.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val bClean = b.trim().removePrefix("v").removePrefix("V").substringBefore('+')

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
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1
                bNum != null -> 1
                else -> aP.compareTo(bP)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}
