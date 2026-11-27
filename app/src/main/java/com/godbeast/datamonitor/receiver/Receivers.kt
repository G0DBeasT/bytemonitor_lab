package com.godbeast.datamonitor.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.utils.NotificationCleanup
import kotlinx.coroutines.flow.first
import androidx.work.CoroutineWorker
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.PowerManager

// System boot / package-update entry points. These restore widget scheduling;
// they never start a foreground service or post an ongoing notification.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        // Do not wait for onboarding, a placed widget or the activity: an upgraded
        // installation may already have the old usage card in the shade.
        NotificationCleanup.removeLegacyNotifications(context)
        UsageHistoryScheduler.schedule(context)
        UsageHistoryScheduler.bootstrap(context, forceCatchUp = true)
    }
}

class MonitoringBootstrapWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Also covers workers restored from an older installation. Cleanup is
        // independent of onboarding and never creates a replacement notification.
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
        val intervalMinutes = try {
            repository.widgetUpdateInterval.first()
        } catch (_: Exception) {
            30
        }
        WidgetUpdateScheduler.schedule(applicationContext, intervalMinutes)
        refreshAllWidgets(applicationContext)

        // Boot/startup maintenance for the existing three-tier archive. The forced
        // boot pass covers an overnight-off phone; rollup enforces the 5-year cap.
        val force = inputData.getBoolean(KEY_FORCE_CATCH_UP, false)
        val resetHour = repository.resetTimeHour.first()
        val resetMinute = repository.resetTimeMinute.first()
        ArchiveBackup.autoRestoreIfNeeded(applicationContext)
        val totals = UsageArchive.backfillTotals(applicationContext, resetHour, resetMinute)
        val appDays = AppUsageArchive.backfillAppDays(applicationContext)
        val hours = AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute, force)
        val rolled = AppUsageArchive.rollup(applicationContext, force)
        ArchiveBackup.syncAutoBackup(applicationContext, force = false)
        return if (totals && appDays && hours && rolled) Result.success() else Result.retry()
    }

    companion object {
        const val KEY_FORCE_CATCH_UP = "force_catch_up"
    }
}

// Periodic widget worker. Skips work completely when no widgets are placed or
// when the device screen is off to conserve battery and binder memory.
class WidgetUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NotificationCleanup.removeLegacyNotifications(applicationContext)
        if (!hasAnyPlacedWidgets(applicationContext)) {
            return Result.success()
        }
        val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager != null && !powerManager.isInteractive) {
            return Result.success()
        }
        refreshAllWidgets(applicationContext, force = false)
        return Result.success()
    }
}

// Notification-free history recorder. WorkManager's 15-minute floor is fine: it
// only writes closed hours, while the visible app refreshes the live hour faster.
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

    /** Independent of the widget interval, so Widgets → Off cannot stop history. */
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

    /** Immediate first-run backfill / boot catch-up without any foreground work. */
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

// Pushes a fresh usage snapshot to every placed widget instance.
internal fun refreshAllWidgets(context: Context, force: Boolean = true) {
    val appWidgetManager = AppWidgetManager.getInstance(context)

    // 1. DailyUsageWidget
    val dailyIds = appWidgetManager.getAppWidgetIds(ComponentName(context, DailyUsageWidget::class.java))
    for (id in dailyIds) {
        DailyUsageWidget.updateAppWidget(context, appWidgetManager, id)
    }

    // 2. MonthlyUsageWidget
    val monthlyIds = appWidgetManager.getAppWidgetIds(ComponentName(context, MonthlyUsageWidget::class.java))
    for (id in monthlyIds) {
        MonthlyUsageWidget.updateAppWidget(context, appWidgetManager, id)
    }

    // 3. CircularUsageWidget
    val circularIds = appWidgetManager.getAppWidgetIds(ComponentName(context, CircularUsageWidget::class.java))
    for (id in circularIds) {
        CircularUsageWidget.updateAppWidget(context, appWidgetManager, id, force = force)
    }
}

// Helper to manage widget background periodic updates scheduler.
object WidgetUpdateScheduler {
    fun schedule(context: Context, intervalMinutes: Int, updateExisting: Boolean = false) {
        val workManager = WorkManager.getInstance(context)
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork("WidgetUpdateWorker")
            return
        }

        val widgetWorkRequest = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(
            intervalMinutes.toLong(), TimeUnit.MINUTES
        ).build()

        workManager.enqueueUniquePeriodicWork(
            "WidgetUpdateWorker",
            if (updateExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            widgetWorkRequest
        )
    }
}
