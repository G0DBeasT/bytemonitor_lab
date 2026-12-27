package com.godbeast.datamonitor.receiver

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.update.ApkDownloader
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import com.godbeast.datamonitor.data.update.UpdateCheckScheduler
import com.godbeast.datamonitor.data.update.UpdateNotificationHelper
import com.godbeast.datamonitor.utils.NotificationCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Bound the broadcast lifetime even when a platform call blocks an I/O worker. */
internal fun BroadcastReceiver.runReceiverWork(tag: String, operation: String, block: suspend () -> Unit) {
    val pending = goAsync()
    val scope = BaseUsageWidgetProvider.widgetScope
    val work = scope.launch {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(tag, "Error in $operation", error)
        }
    }
    // Start the deadline immediately. A timeout releases the broadcast while the
    // supervised work can finish scheduling jobs or rendering a shared batch.
    scope.launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            withTimeoutOrNull(8_000L) { work.join() }
        } finally {
            pending?.finish()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val appContext = context.applicationContext
        runReceiverWork("BootReceiver", "schedule background work") {
            NotificationCleanup.removeLegacyNotifications(appContext)
            UsageHistoryScheduler.schedule(appContext)
            UsageHistoryScheduler.bootstrap(appContext, forceCatchUp = true)
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                UpdateNotificationHelper.cancel(appContext)
                ReleaseChangelogParser.clearCache(appContext)
                ApkDownloader.clearCache(appContext)
            }
            val repo = UserPreferencesRepository(appContext)
            val autoCheck = runCatching { repo.checkUpdatesAutomatically.first() }.getOrDefault(true)
            val notifEnabled = runCatching { repo.updateNotificationsEnabled.first() }.getOrDefault(true)
            UpdateCheckScheduler.schedule(appContext, enabled = autoCheck && notifEnabled)
        }
    }
}

class MonitoringBootstrapWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NotificationCleanup.removeLegacyNotifications(applicationContext)
        val repository = UserPreferencesRepository(applicationContext)
        val onboardingCompleted = try {
            repository.onboardingCompleted.first()
        } catch (_: Exception) {
            false
        }
        if (!onboardingCompleted) {
            return Result.success()
        }

        UsageHistoryScheduler.schedule(applicationContext)
        val autoCheck = runCatching { repository.checkUpdatesAutomatically.first() }.getOrDefault(true)
        val notifEnabled = runCatching { repository.updateNotificationsEnabled.first() }.getOrDefault(true)
        UpdateCheckScheduler.schedule(applicationContext, enabled = autoCheck && notifEnabled)
        val hasWidgets = hasAnyPlacedWidgets(applicationContext)
        WidgetUpdateScheduler.schedule(applicationContext, enabled = hasWidgets)
        if (hasWidgets) {
            refreshPlacedWidgets(applicationContext, force = false)
        }

        val force = inputData.getBoolean(KEY_FORCE_CATCH_UP, false)
        val resetHour = repository.resetTimeHour.first()
        val resetMinute = repository.resetTimeMinute.first()
        ArchiveBackup.autoRestoreIfNeeded(applicationContext)
        val totals = UsageArchive.backfillTotals(applicationContext, resetHour, resetMinute)
        val appDays = AppUsageArchive.backfillAppDays(applicationContext)
        val appHours = AppUsageArchive.backfillAppHours(applicationContext)
        val hours = AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute, force)
        val rolled = AppUsageArchive.rollup(applicationContext, force)
        ArchiveBackup.syncAutoBackup(applicationContext, force = false)
        return if (totals && appDays && appHours && hours && rolled) Result.success() else Result.retry()
    }

    companion object {
        const val KEY_FORCE_CATCH_UP = "force_catch_up"
    }
}

// Smart widget worker: skips when no widgets exist, screen is off, or user is
// actively viewing the home screen (never refreshes in front of the user's eyes).
class WidgetUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NotificationCleanup.removeLegacyNotifications(applicationContext)
        if (!hasAnyPlacedWidgets(applicationContext)) {
            WidgetUpdateScheduler.schedule(applicationContext, enabled = false)
            return Result.success()
        }

        val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager != null && !powerManager.isInteractive) {
            return Result.success()
        }

        if (isLauncherInForeground(applicationContext)) {
            val isDeferredRetry = inputData.getBoolean(KEY_IS_DEFERRED_RETRY, false)
            if (!isDeferredRetry) {
                WidgetUpdateScheduler.scheduleDeferredRetry(applicationContext)
            }
            return Result.success()
        }

        refreshPlacedWidgets(applicationContext, force = false)
        return Result.success()
    }

    companion object {
        const val KEY_IS_DEFERRED_RETRY = "is_deferred_retry"
    }
}

class UsageHistoryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NotificationCleanup.removeLegacyNotifications(applicationContext)
        val repository = UserPreferencesRepository(applicationContext)
        val onboardingCompleted = try {
            repository.onboardingCompleted.first()
        } catch (_: Exception) {
            false
        }
        if (!onboardingCompleted) return Result.success()
        val resetHour = repository.resetTimeHour.first()
        val resetMinute = repository.resetTimeMinute.first()
        val recorded = AppUsageArchive.onTick(applicationContext, resetHour, resetMinute)
        return if (recorded) Result.success() else Result.retry()
    }
}

object UsageHistoryScheduler {
    private const val PERIODIC_WORK = "UsageHistoryWorker"
    private const val BOOTSTRAP_WORK = "MonitoringBootstrapWorker"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<UsageHistoryWorker>(
            60, TimeUnit.MINUTES,
            15, TimeUnit.MINUTES
        ).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun bootstrap(context: Context, forceCatchUp: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<MonitoringBootstrapWorker>()
            .setInputData(workDataOf(MonitoringBootstrapWorker.KEY_FORCE_CATCH_UP to forceCatchUp))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            BOOTSTRAP_WORK,
            if (forceCatchUp) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }
}

internal fun hasAnyPlacedWidgets(context: Context): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    return manager.getAppWidgetIds(ComponentName(context, DailyUsageWidget::class.java)).isNotEmpty() ||
        manager.getAppWidgetIds(ComponentName(context, MonthlyUsageWidget::class.java)).isNotEmpty() ||
        manager.getAppWidgetIds(ComponentName(context, CircularUsageWidget::class.java)).isNotEmpty()
}

internal fun isLauncherInForeground(context: Context): Boolean = runCatching {
    val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.resolveActivity(
            homeIntent,
            PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }
    val launcherPackage = resolveInfo?.activityInfo?.packageName ?: return false

    val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        ?: return false
    val now = System.currentTimeMillis()
    val events = usageStatsManager.queryEvents(now - 5 * 60_000L, now) ?: return false
    val event = UsageEvents.Event()
    var lastResumedPackage: String? = null
    while (events.hasNextEvent()) {
        events.getNextEvent(event)
        val isForegroundEvent = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
        if (isForegroundEvent && !event.packageName.isNullOrEmpty()) {
            lastResumedPackage = event.packageName
        }
    }
    lastResumedPackage == launcherPackage
}.getOrDefault(false)

internal fun refreshAllWidgets(context: Context, force: Boolean = true) {
    val app = context.applicationContext
    BaseUsageWidgetProvider.widgetScope.launch { refreshPlacedWidgets(app, force) }
}

private suspend fun refreshPlacedWidgets(context: Context, force: Boolean) = withContext(Dispatchers.IO) {
    val manager = AppWidgetManager.getInstance(context)
    val requests = buildList {
        for (provider in listOf(DailyUsageWidget(), MonthlyUsageWidget(), CircularUsageWidget())) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider.javaClass))
            for (id in ids) add(WidgetRequest(provider, id, force || provider !is CircularUsageWidget))
        }
    }
    WidgetRefresh.submit(context, manager, requests)
}

object WidgetUpdateScheduler {
    private const val PERIODIC_WORK = "WidgetUpdateWorker"
    private const val DEFERRED_RETRY_WORK = "WidgetUpdateDeferredRetry"
    private const val SMART_INTERVAL_MINUTES = 15L
    private const val DEFERRED_RETRY_DELAY_MINUTES = 3L

    fun schedule(context: Context, enabled: Boolean = true, updateExisting: Boolean = false) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK)
            workManager.cancelUniqueWork(DEFERRED_RETRY_WORK)
            return
        }

        val widgetWorkRequest = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(
            SMART_INTERVAL_MINUTES, TimeUnit.MINUTES
        ).build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            if (updateExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            widgetWorkRequest
        )
    }

    fun scheduleDeferredRetry(context: Context) {
        val retryRequest = OneTimeWorkRequestBuilder<WidgetUpdateWorker>()
            .setInitialDelay(DEFERRED_RETRY_DELAY_MINUTES, TimeUnit.MINUTES)
            .setInputData(workDataOf(WidgetUpdateWorker.KEY_IS_DEFERRED_RETRY to true))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            DEFERRED_RETRY_WORK,
            ExistingWorkPolicy.REPLACE,
            retryRequest
        )
    }
}
