package com.godbeast.datamonitor.data.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.ByteMonitorApplication
import com.godbeast.datamonitor.data.UserPreferencesRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = UserPreferencesRepository(applicationContext)
        val onboardingCompleted = runCatching { repo.onboardingCompleted.first() }.getOrDefault(false)
        val autoCheck = runCatching { repo.checkUpdatesAutomatically.first() }.getOrDefault(true)
        val notifEnabled = runCatching { repo.updateNotificationsEnabled.first() }.getOrDefault(true)

        if (!onboardingCompleted || !autoCheck || !notifEnabled) {
            return Result.success()
        }

        return try {
            val latest = ReleaseChangelogParser.fetchLatestRelease(applicationContext, forceRefresh = true)
            repo.setLastUpdateCheckTime(System.currentTimeMillis())

            if (latest == null || !AppUpdateHelper.isNewerVersion(BuildConfig.VERSION_NAME, latest.versionClean)) {
                UpdateNotificationHelper.cancel(applicationContext)
            } else if (
                latest.tagName != repo.ignoredUpdateVersion.first() &&
                latest.tagName != repo.lastNotifiedUpdateTag.first() &&
                !ByteMonitorApplication.isAppInForeground
            ) {
                val posted = UpdateNotificationHelper.showUpdateAvailableNotification(applicationContext, latest)
                if (posted) repo.setLastNotifiedUpdateTag(latest.tagName)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object UpdateCheckScheduler {
    private const val UNIQUE_WORK_NAME = "ByteMonitorUpdateCheckWorker"

    fun schedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            12, TimeUnit.HOURS,
            2, TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
