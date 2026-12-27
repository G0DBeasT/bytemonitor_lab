package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.content.Context
import android.util.LruCache

/** Fallback for detail entries that did not carry the original UID set. */
internal object AppUidResolver {
    private val cache = LruCache<String, Set<Int>>(256)
    private val locks = Array(16) { Any() }

    fun clear() = cache.evictAll()

    fun resolve(context: Context, pkg: String): Set<Int> {
        cache.get(pkg)?.let { return it }
        return synchronized(locks[pkg.hashCode() and 15]) {
            cache.get(pkg) ?: lookup(context, pkg).also { cache.put(pkg, it) }
        }
    }

    private fun lookup(context: Context, pkg: String): Set<Int> {
        val uids = mutableSetOf<Int>()

        when (pkg) {
            "tethering" -> uids.add(NetworkStats.Bucket.UID_TETHERING)
            "removed_apps" -> uids.add(NetworkStats.Bucket.UID_REMOVED)
            "root_0" -> uids.add(0)
            "android.system" -> uids.add(1000)
            "android.dns" -> { uids.add(1051); uids.add(1052) }
            "android.mdns" -> uids.add(1020)
            "android.gps" -> uids.add(1021)
            "android.media" -> uids.add(1013)
            "android.ota" -> { uids.add(1061); uids.add(2904) }
        }
        if (pkg.startsWith("tethering")) {
            uids.add(NetworkStats.Bucket.UID_TETHERING)
        }
        if (pkg.startsWith("removed")) {
            uids.add(NetworkStats.Bucket.UID_REMOVED)
        }
        if (pkg.startsWith("sys_")) {
            pkg.removePrefix("sys_").toIntOrNull()?.let { uids.add(it) }
        }

        try {
            val uid = context.packageManager.getPackageUid(pkg, 0)
            uids.add(uid)
        } catch (_: Exception) {
        }

        try {
            uids.addAll(UsageHistoryDb.get(context).uidsForPackage(pkg))
        } catch (_: Exception) {
        }

        return uids
    }
}
