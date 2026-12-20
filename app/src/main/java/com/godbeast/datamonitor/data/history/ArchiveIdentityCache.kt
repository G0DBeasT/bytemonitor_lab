package com.godbeast.datamonitor.data.history

import android.content.Context
import android.util.LruCache
import com.godbeast.datamonitor.data.history.db.AppIdentity
import com.godbeast.datamonitor.data.history.db.inTransaction

internal object ArchiveIdentityCache {
    private val identities = LruCache<Int, AppIdentity>(512)

    fun clear() = identities.evictAll()

    fun rememberUids(context: Context, db: UsageHistoryDb, uids: Collection<Int>) {
        if (uids.isEmpty()) return
        // Resolve labels before starting a write transaction. Binder calls can block.
        val resolved = LinkedHashMap<Int, AppIdentity>(uids.size)
        for (uid in uids) {
            resolved[uid] = identities.get(uid) ?: resolve(context, uid)?.also {
                identities.put(uid, it)
            } ?: continue
        }
        if (resolved.isEmpty()) return
        val now = System.currentTimeMillis()
        try {
            db.writableDatabase.inTransaction {
                resolved.forEach { (uid, identity) ->
                    db.rememberUid(uid, identity.packageName, identity.label, now)
                }
            }
        } catch (_: android.database.sqlite.SQLiteException) {
            // A missing label must not prevent recording the usage itself.
        }
    }

    private fun resolve(context: Context, uid: Int): AppIdentity? {
        val pm = context.packageManager
        val packageName = runCatching { pm.getNameForUid(uid) }.getOrNull() ?: return null
        val label = runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrNull()
        return AppIdentity(packageName, label)
    }
}
