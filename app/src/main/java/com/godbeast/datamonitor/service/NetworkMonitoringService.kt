package com.godbeast.datamonitor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.LiveUsage
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

// Foreground service that keeps a rolling tally of today's (and this cycle's) data usage
// and surfaces it in an ongoing notification, in the usage widgets and in the app itself.
class NetworkMonitoringService : Service() {

    companion object {

        @Volatile
        var isRunning = false

        private const val CHANNEL_ID = "USAGE_MONITOR_V1"

        private const val NOTIFICATION_ID = 1
    }

    private var isForeground = false

    private var cachedWifiUsage: Long = 0
    private var cachedMobileUsage: Long = 0
    private var cachedMonthlyWifiUsage: Long = 0
    private var cachedMonthlyMobileUsage: Long = 0
    private var lastUsageQueryTime: Long = 0
    private var lastDisplayKey: String = ""
    private var lastWidgetPushAt: Long = 0

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var monitorJob: Job? = null

    private lateinit var repository: UserPreferencesRepository
    private var resetHour = 0
    private var resetMinute = 0
    private var monthlyResetDay = 1
    private var widgetUsageType = "DAILY"

    private var isScreenOn = true

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    startMonitoring()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                }
            }
        }
    }

    private val statsMutex = Mutex()

    // Wrap context to apply the selected language to notifications and service elements.
    override fun attachBaseContext(newBase: Context) {
        val repository = UserPreferencesRepository(newBase)
        val languageCode = kotlinx.coroutines.runBlocking {
            try {
                repository.language.first()
            } catch (_: Exception) {
                ""
            }
        }
        val context = com.godbeast.datamonitor.utils.LocaleHelper.applyLocale(newBase, languageCode)
        super.attachBaseContext(context)
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        repository = UserPreferencesRepository(applicationContext)

        createNotificationChannel()

        serviceScope.launch { repository.resetTimeHour.collect { resetHour = it } }
        serviceScope.launch { repository.resetTimeMinute.collect { resetMinute = it } }
        serviceScope.launch { repository.monthlyResetDay.collect { monthlyResetDay = it } }
        serviceScope.launch { repository.widgetUsageType.collect { widgetUsageType = it } }

        // Keep a permanent daily archive: the OS only remembers a few months, and the
        // chart falls back to whatever the archive still holds.
        serviceScope.launch(Dispatchers.IO) { UsageArchive.backfill(applicationContext) }

        // Hour-by-hour per-app detail cannot be recovered later: the OS only keeps it
        // for a few hours, so it is recorded as it happens.
        serviceScope.launch(Dispatchers.IO) {
            AppUsageArchive.catchUp(applicationContext)
            AppUsageArchive.rollup(applicationContext)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenStateReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isForeground) {
            safeStartForeground(createNotification(buildNotificationLayout()))
            isForeground = true

            serviceScope.launch {
                updateDailyUsage()
                updateDisplay()
            }
        }

        startMonitoring()

        return START_STICKY
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) return

        monitorJob = serviceScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                if ((now - lastUsageQueryTime) > 2000) {
                    updateDailyUsage()
                }

                updateDisplay()

                // Slow down the loop when the screen is off to save battery.
                delay(if (isScreenOn) 1000.milliseconds else 10000.milliseconds)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        monitorJob?.cancel()
        serviceJob.cancel()
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: Exception) {}
    }

    private suspend fun updateDailyUsage() = withContext(Dispatchers.IO) {
        try {
            val networkStatsManager = getSystemService(NetworkStatsManager::class.java)
            val calendar = Calendar.getInstance()
            val currentTime = System.currentTimeMillis()

            fun getStartTime(period: String): Long {
                calendar.timeInMillis = currentTime
                if (period == "monthly") {
                    val clampedDay = monthlyResetDay.coerceAtMost(calendar.getActualMaximum(Calendar.DAY_OF_MONTH))
                    calendar[Calendar.DAY_OF_MONTH] = clampedDay
                }
                calendar[Calendar.HOUR_OF_DAY] = resetHour
                calendar[Calendar.MINUTE] = resetMinute
                calendar[Calendar.SECOND] = 0
                calendar[Calendar.MILLISECOND] = 0

                var startTime = calendar.timeInMillis

                if (currentTime < startTime) {
                    if (period == "monthly") {
                        calendar.add(Calendar.MONTH, -1)
                        val prevMaxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                        calendar[Calendar.DAY_OF_MONTH] = monthlyResetDay.coerceAtMost(prevMaxDay)
                    } else {
                        calendar.add(Calendar.DAY_OF_YEAR, -1)
                    }
                    startTime = calendar.timeInMillis
                }
                return startTime
            }

            fun getSumUsage(transportType: Int, period: String): Long {
                var total = 0L
                val start = getStartTime(period)
                try {
                    val stats = networkStatsManager.querySummary(transportType, null, start, currentTime)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        total += bucket.rxBytes + bucket.txBytes
                    }
                    stats.close()
                } catch (_: Exception) {
                    // ignore
                }
                return total
            }

            cachedWifiUsage = getSumUsage(NetworkCapabilities.TRANSPORT_WIFI, "daily")
            cachedMobileUsage = getSumUsage(NetworkCapabilities.TRANSPORT_CELLULAR, "daily")
            cachedMonthlyWifiUsage = getSumUsage(NetworkCapabilities.TRANSPORT_WIFI, "monthly")
            cachedMonthlyMobileUsage = getSumUsage(NetworkCapabilities.TRANSPORT_CELLULAR, "monthly")

            lastUsageQueryTime = System.currentTimeMillis()

            // The screens tick off these values instead of re-querying the system.
            LiveUsage.publish(
                dailyMobile = cachedMobileUsage,
                dailyWifi = cachedWifiUsage,
                monthlyMobile = cachedMonthlyMobileUsage,
                monthlyWifi = cachedMonthlyWifiUsage
            )

            // Throttled inside the archive to one write a minute, and forced through
            // whenever the day rolls over.
            UsageArchive.recordToday(applicationContext, resetHour, resetMinute)
            AppUsageArchive.onTick(applicationContext, resetHour, resetMinute)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // Builds the ongoing notification layout showing today's Wi-Fi and mobile usage.
    private fun buildNotificationLayout(): RemoteViews {
        val layout = RemoteViews(packageName, R.layout.notification_compact_usage)
        layout.setTextViewText(R.id.text_today_label, getString(R.string.label_today_colon))
        layout.setTextViewText(R.id.text_usage_separator, getString(R.string.label_separator))
        layout.setTextViewText(R.id.text_wifi_usage, SizeFormatter.format(cachedWifiUsage))
        layout.setTextViewText(R.id.text_mobile_usage, SizeFormatter.format(cachedMobileUsage))
        return layout
    }

    private suspend fun updateDisplay() {
        statsMutex.withLock {
            // Only re-post when a figure actually moved: rebuilding RemoteViews and
            // notifying once a second with identical numbers is pure battery cost.
            val key = "$cachedWifiUsage|$cachedMobileUsage|$cachedMonthlyWifiUsage|$cachedMonthlyMobileUsage"
            val changed = key != lastDisplayKey

            if (!isForeground) {
                try {
                    safeStartForeground(createNotification(buildNotificationLayout()))
                    isForeground = true
                    lastDisplayKey = key
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else if (changed) {
                val manager = getSystemService(NotificationManager::class.java)
                manager.safeNotify(NOTIFICATION_ID, createNotification(buildNotificationLayout()))
                lastDisplayKey = key
            }

            updateWidget()
        }
    }

    private fun updateWidget() {
        // Launchers coalesce widget updates anyway; pushing every second only wakes
        // the widget's process for nothing. 5 s visible, 60 s with the screen off.
        val now = System.currentTimeMillis()
        val minGap = if (isScreenOn) 5_000L else 60_000L
        if (now - lastWidgetPushAt < minGap) return
        lastWidgetPushAt = now

        val dailyUsage = cachedWifiUsage + cachedMobileUsage
        val monthlyUsage = cachedMonthlyWifiUsage + cachedMonthlyMobileUsage

        val intent = Intent(com.godbeast.datamonitor.receiver.DailyUsageWidget.ACTION_UPDATE_WIDGET).apply {
            setPackage(packageName)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_DAILY_USAGE, dailyUsage)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_MONTHLY_USAGE, monthlyUsage)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        try {
            // Remove channels left behind by earlier versions of the app.
            listOf(
                "NetworkMonitoringActive",
                "NetworkMonitoringActive_HIGH",
                "NetworkMonitoringActive_LOW",
                "SPEED_METER_V2_HIGH", "SPEED_METER_V2_DEFAULT",
                "SPEED_METER_V3_HIGH", "SPEED_METER_V3_DEFAULT",
                "SPEED_METER_V4_HIGH", "SPEED_METER_V4_DEFAULT",
                "SPEED_METER_V5_HIGH", "SPEED_METER_V5_DEFAULT",
                "SPEED_METER_V6_HIGH", "SPEED_METER_V6_DEFAULT",
                "SPEED_METER_V7_HIGH", "SPEED_METER_V7_DEFAULT",
            ).forEach { manager.deleteNotificationChannel(it) }

            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_usage_monitor_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableLights(false)
                enableVibration(false)
                setBypassDnd(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = getString(R.string.channel_usage_monitor_desc)
            }

            manager.createNotificationChannel(channel)
        } catch (e: Exception) {
            Log.e("NetworkMonitoringService", "Failed to create/delete notification channels", e)
        }
    }

    private fun createNotification(customLayout: RemoteViews): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setCustomContentView(customLayout)
            .setCustomBigContentView(customLayout)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLocalOnly(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.foregroundServiceBehavior = NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
        }

        return builder.build()
    }

    private fun safeStartForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } catch (e: Exception) {
                    Log.w("NetworkMonitoringService", "startForeground with SPECIAL_USE failed, falling back", e)
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e("NetworkMonitoringService", "safeStartForeground failed", e)
        }
    }

    private fun NotificationManager?.safeNotify(id: Int, notification: Notification) {
        try {
            this?.notify(id, notification)
        } catch (e: Exception) {
            Log.e("NetworkMonitoringService", "NotificationManager.notify failed for id $id", e)
        }
    }
}
