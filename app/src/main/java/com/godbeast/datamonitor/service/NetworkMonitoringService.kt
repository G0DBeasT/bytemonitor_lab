package com.godbeast.datamonitor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.NetworkStats
import android.util.Log
import android.app.usage.NetworkStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.withScale
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.IBinder
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.receiver.NetworkWakeupReceiver
import com.godbeast.datamonitor.utils.SpeedFormatter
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

class NetworkMonitoringService : Service() {

    companion object {

        @Volatile
        var isRunning = false

        private const val CHANNEL_ACTIVE = "NetworkMonitoringActive"

        private const val NOTIFICATION_ID = 1
    }

    private var lastRxBytes: Long = 0
    private var lastTxBytes: Long = 0
    private var lastTime: Long = 0
    private var currentRxSpeed: Long = 0
    private var currentTxSpeed: Long = 0
    private var currentTotalSpeed: Long = 0
    private var notificationStartTime: Long = 0

    private var isForeground = false

    private var cachedWifiUsage: Long = 0
    private var cachedMobileUsage: Long = 0
    private var cachedMonthlyWifiUsage: Long = 0
    private var cachedMonthlyMobileUsage: Long = 0
    private var lastUsageQueryTime: Long = 0

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isFakeBoldText = true
    }

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var monitorJob: Job? = null

    private lateinit var repository: UserPreferencesRepository
    private var showNotificationDetails = true
    private var notificationContentType = "BOTH"
    private var iconScale = 1.28f
    private var highPriority = true
    private var resetHour = 0
    private var resetMinute = 0
    private var monthlyResetDay = 1
    private var showOnlyWhenConnected = false
    private var widgetUsageType = "DAILY"
    private var widgetShowSpeed = true
    private var speedUnitStr = "BYTES"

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
        
        notificationStartTime = System.currentTimeMillis()
        createNotificationChannel()

        serviceScope.launch {
            var isFirst = true
            repository.showNotification.collect { 
                showNotificationDetails = it
                if (!isFirst) updateStats(force = true)
                isFirst = false
            } 
        }
        serviceScope.launch {
            var isFirst = true
            repository.notificationContentType.collect {
                notificationContentType = it
                if (!isFirst) updateStats(force = true)
                isFirst = false
            }
        }
        serviceScope.launch { 
            var isFirst = true
            repository.notificationIconScale.collect { 
                iconScale = it
                if (!isFirst) updateStats(force = true)
                isFirst = false
            } 
        }
        serviceScope.launch {
            repository.highPriorityNotification.collect { isHigh ->
                if (highPriority != isHigh) {
                    highPriority = isHigh
                    createNotificationChannel()
                    updateStats(force = true)
                }
            }
        }
        serviceScope.launch { repository.resetTimeHour.collect { resetHour = it } }
        serviceScope.launch { repository.resetTimeMinute.collect { resetMinute = it } }
        serviceScope.launch { repository.monthlyResetDay.collect { monthlyResetDay = it } }
        serviceScope.launch { repository.widgetUsageType.collect { widgetUsageType = it } }
        serviceScope.launch { repository.widgetShowSpeed.collect { widgetShowSpeed = it } }
        serviceScope.launch { repository.speedUnit.collect { speedUnitStr = it } }
        serviceScope.launch { 
            var isFirst = true
            repository.showOnlyWhenConnected.collect { 
                showOnlyWhenConnected = it
                if (!isFirst) updateStats(force = true)
                isFirst = false
            } 
        }

        // Initialize baseline immediately for instant first measurement
        lastRxBytes = TrafficStats.getTotalRxBytes()
        lastTxBytes = TrafficStats.getTotalTxBytes()
        lastTime = System.currentTimeMillis()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenStateReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isForeground) {
            val initialLayout = RemoteViews(packageName, R.layout.notification_compact_speed)
            initialLayout.setTextViewText(R.id.text_down, "0 KB/s")
            initialLayout.setTextViewText(R.id.text_combined, "0 KB/s")
            initialLayout.setTextViewText(R.id.text_up, "0 KB/s")
            initialLayout.setViewVisibility(R.id.layout_usage, View.GONE)

            safeStartForeground(createNotification(initialLayout, "0 KB/s"))
            isForeground = true

            serviceScope.launch {
                updateDailyUsage()
                delay(300.milliseconds)
                updateStats(force = true)
            }
        }

        cancelNetworkWakeup()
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

                if (isScreenOn) {
                    updateStats()
                    delay(1000.milliseconds)
                } else {
                    // Slow down loop when screen is off to save battery
                    delay(10000.milliseconds)
                }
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

    private fun isNetworkConnected(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.activeNetwork != null
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        val unit = if (speedUnitStr == "BITS") com.godbeast.datamonitor.utils.SpeedUnit.BITS else com.godbeast.datamonitor.utils.SpeedUnit.BYTES
        return SpeedFormatter.formatBytes(bytesPerSec, unit)
    }

    private fun formatDataUsage(bytes: Long): String = SpeedFormatter.formatUsage(bytes)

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
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun updateStats(force: Boolean = false) {
        statsMutex.withLock {
            val currentTime = System.currentTimeMillis()
            
            // Handle first run initialization
            if (lastTime == 0L) {
                lastRxBytes = TrafficStats.getTotalRxBytes()
                lastTxBytes = TrafficStats.getTotalTxBytes()
                lastTime = currentTime
                return
            }

            val timeDiffMillis = currentTime - lastTime
            
            // If forced, allow slightly more frequent updates for UI responsiveness, 
            // but still maintain a minimum threshold to avoid 0 calculations.
            val minInterval = if (force) 200L else 500L
            
            val customLayout = RemoteViews(packageName, R.layout.notification_compact_speed)

            if (!isNetworkConnected()) {
                if (showOnlyWhenConnected) {
                    if (isForeground) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        isForeground = false
                        scheduleNetworkWakeup()
                    }

                    lastTime = currentTime
                    lastRxBytes = TrafficStats.getTotalRxBytes()
                    lastTxBytes = TrafficStats.getTotalTxBytes()
                    currentRxSpeed = 0
                    currentTxSpeed = 0
                    currentTotalSpeed = 0
                    return
                } else {
                    customLayout.setTextViewText(R.id.text_down, "0 KB/s")
                    customLayout.setTextViewText(R.id.text_combined, "0 KB/s")
                    customLayout.setTextViewText(R.id.text_up, "0 KB/s")

                    if (showNotificationDetails) {
                        when (notificationContentType) {
                            "SPEED" -> {
                                customLayout.setViewVisibility(R.id.layout_speeds, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.layout_usage, View.GONE)
                            }
                            "DAILY" -> {
                                customLayout.setViewVisibility(R.id.layout_speeds, View.GONE)
                                customLayout.setViewVisibility(R.id.layout_usage, View.VISIBLE)
                                
                                customLayout.setViewVisibility(R.id.text_usage_header, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.text_today_label, View.GONE)
                                customLayout.setViewVisibility(R.id.text_wifi_label, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.icon_wifi, View.GONE)
                                customLayout.setViewVisibility(R.id.text_mobile_label, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.icon_mobile, View.GONE)
                                customLayout.setTextViewText(R.id.text_usage_separator, ", ")
                            }
                            else -> {
                                customLayout.setViewVisibility(R.id.layout_speeds, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.layout_usage, View.VISIBLE)

                                customLayout.setViewVisibility(R.id.text_usage_header, View.GONE)
                                customLayout.setViewVisibility(R.id.text_today_label, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.text_wifi_label, View.GONE)
                                customLayout.setViewVisibility(R.id.icon_wifi, View.VISIBLE)
                                customLayout.setViewVisibility(R.id.text_mobile_label, View.GONE)
                                customLayout.setViewVisibility(R.id.icon_mobile, View.VISIBLE)
                                customLayout.setTextViewText(R.id.text_usage_separator, getString(R.string.label_separator))
                            }
                        }
                        customLayout.setTextViewText(R.id.text_mobile_usage, formatDataUsage(cachedMobileUsage))
                        customLayout.setTextViewText(R.id.text_wifi_usage, formatDataUsage(cachedWifiUsage))
                    } else {
                        customLayout.setViewVisibility(R.id.layout_speeds, View.GONE)
                        customLayout.setViewVisibility(R.id.layout_usage, View.GONE)
                    }

                    if (!isForeground) {
                        try {
                            safeStartForeground(createNotification(customLayout, "0 KB/s"))
                            isForeground = true
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    } else {
                        updateNotification(customLayout, "0 KB/s")
                    }
                    updateWidget()

                    lastTime = currentTime
                    lastRxBytes = TrafficStats.getTotalRxBytes()
                    lastTxBytes = TrafficStats.getTotalTxBytes()
                    currentRxSpeed = 0
                    currentTxSpeed = 0
                    currentTotalSpeed = 0
                    return
                }
            }

            val currentRxBytes = TrafficStats.getTotalRxBytes()
            val currentTxBytes = TrafficStats.getTotalTxBytes()

            if (
                (currentRxBytes == TrafficStats.UNSUPPORTED.toLong()) ||
                (currentTxBytes == TrafficStats.UNSUPPORTED.toLong())
            ) {
                if (!isForeground) {
                    try {
                        safeStartForeground(createNotification(customLayout, "0 KB/s"))
                        isForeground = true
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                if (isForeground) {
                    customLayout.setTextViewText(R.id.text_down, getString(R.string.status_not_supported))
                    customLayout.setTextViewText(R.id.text_combined, "")
                    customLayout.setTextViewText(R.id.text_up, "")
                    customLayout.setViewVisibility(R.id.layout_usage, View.GONE)
                    updateNotification(customLayout, "0 KB/s")
                }
                return
            }

            // Perform speed calculation only if enough time has passed
            if (timeDiffMillis >= minInterval) {
                val timeDiff = timeDiffMillis / 1000.0

                currentRxSpeed = if (timeDiff > 0) ((currentRxBytes - lastRxBytes) / timeDiff).coerceAtLeast(0.0).toLong() else 0L
                currentTxSpeed = if (timeDiff > 0) ((currentTxBytes - lastTxBytes) / timeDiff).coerceAtLeast(0.0).toLong() else 0L
                currentTotalSpeed = currentRxSpeed + currentTxSpeed

                lastRxBytes = currentRxBytes
                lastTxBytes = currentTxBytes
                lastTime = currentTime
            }

            customLayout.setTextViewText(R.id.text_down, formatSpeed(currentRxSpeed))
            customLayout.setTextViewText(R.id.text_combined, formatSpeed(currentTotalSpeed))
            customLayout.setTextViewText(R.id.text_up, formatSpeed(currentTxSpeed))

            if (showNotificationDetails) {
                when (notificationContentType) {
                    "SPEED" -> {
                        customLayout.setViewVisibility(R.id.layout_speeds, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.layout_usage, View.GONE)
                    }
                    "DAILY" -> {
                        customLayout.setViewVisibility(R.id.layout_speeds, View.GONE)
                        customLayout.setViewVisibility(R.id.layout_usage, View.VISIBLE)

                        customLayout.setViewVisibility(R.id.text_usage_header, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.text_today_label, View.GONE)
                        customLayout.setViewVisibility(R.id.text_wifi_label, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.icon_wifi, View.GONE)
                        customLayout.setViewVisibility(R.id.text_mobile_label, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.icon_mobile, View.GONE)
                        customLayout.setTextViewText(R.id.text_usage_separator, ", ")
                    }
                    else -> {
                        customLayout.setViewVisibility(R.id.layout_speeds, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.layout_usage, View.VISIBLE)

                        customLayout.setViewVisibility(R.id.text_usage_header, View.GONE)
                        customLayout.setViewVisibility(R.id.text_today_label, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.text_wifi_label, View.GONE)
                        customLayout.setViewVisibility(R.id.icon_wifi, View.VISIBLE)
                        customLayout.setViewVisibility(R.id.text_mobile_label, View.GONE)
                        customLayout.setViewVisibility(R.id.icon_mobile, View.VISIBLE)
                        customLayout.setTextViewText(R.id.text_usage_separator, getString(R.string.label_separator))
                    }
                }
                customLayout.setTextViewText(R.id.text_mobile_usage, formatDataUsage(cachedMobileUsage))
                customLayout.setTextViewText(R.id.text_wifi_usage, formatDataUsage(cachedWifiUsage))
            } else {
                customLayout.setViewVisibility(R.id.layout_speeds, View.GONE)
                customLayout.setViewVisibility(R.id.layout_usage, View.GONE)
            }

            if (!isForeground) {
                try {
                    safeStartForeground(createNotification(customLayout, formatSpeed(currentTotalSpeed)))
                    isForeground = true
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else {
                updateNotification(customLayout, formatSpeed(currentTotalSpeed))
            }
            updateWidget()
        }
    }

    private fun updateWidget() {
        val dailyUsage = cachedWifiUsage + cachedMobileUsage
        val monthlyUsage = cachedMonthlyWifiUsage + cachedMonthlyMobileUsage

        val intent = Intent(com.godbeast.datamonitor.receiver.DailyUsageWidget.ACTION_UPDATE_WIDGET).apply {
            setPackage(packageName)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_RX_SPEED, currentRxSpeed)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_TX_SPEED, currentTxSpeed)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_DAILY_USAGE, dailyUsage)
            putExtra(com.godbeast.datamonitor.receiver.DailyUsageWidget.EXTRA_MONTHLY_USAGE, monthlyUsage)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        try {
            listOf(
                CHANNEL_ACTIVE, "${CHANNEL_ACTIVE}_HIGH", "${CHANNEL_ACTIVE}_LOW",
                "SPEED_METER_V2_HIGH", "SPEED_METER_V2_DEFAULT",
                "SPEED_METER_V3_HIGH", "SPEED_METER_V3_DEFAULT",
                "SPEED_METER_V4_HIGH", "SPEED_METER_V4_DEFAULT",
                "SPEED_METER_V5_HIGH", "SPEED_METER_V5_DEFAULT",
                "SPEED_METER_V6_HIGH", "SPEED_METER_V6_DEFAULT",
            ).forEach { manager.deleteNotificationChannel(it) }

            val highChannel = NotificationChannel(
                "SPEED_METER_V7_HIGH",
                "${getString(R.string.channel_speed_monitor_name)} (High Priority)",
                NotificationManager.IMPORTANCE_MAX,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableLights(false)
                enableVibration(false)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = getString(R.string.channel_speed_monitor_desc)
            }

            val defaultChannel = NotificationChannel(
                "SPEED_METER_V7_DEFAULT",
                getString(R.string.channel_speed_monitor_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableLights(false)
                enableVibration(false)
                setBypassDnd(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                description = getString(R.string.channel_speed_monitor_desc)
            }

            manager.createNotificationChannel(highChannel)
            manager.createNotificationChannel(defaultChannel)
        } catch (e: Exception) {
            Log.e("NetworkMonitoringService", "Failed to create/delete notification channels", e)
        }
    }

    private fun createSpeedIcon(speedText: String): IconCompat? {
        if (speedText.isBlank()) return null

        return try {
            val bitmap = createBitmap(64, 64)
            val canvas = Canvas(bitmap)

            val parts = speedText.split(" ")
            val valueStr = parts[0]
            val unitStr = if (parts.size > 1) parts[1] else ""

            canvas.withScale(iconScale, iconScale, canvas.width / 2f, canvas.height / 2f) {
                val xPos = canvas.width / 2f

                textPaint.textSize = when {
                    valueStr.length <= 2 -> 32f
                    valueStr.length == 3 -> 28f
                    else -> 24f
                }
                canvas.drawText(valueStr, xPos, 31f, textPaint)

                textPaint.textSize = 20f
                canvas.drawText(unitStr, xPos, 52f, textPaint)
            }

            IconCompat.createWithBitmap(bitmap)
        } catch (e: Exception) {
            Log.e("NetworkMonitoringService", "Failed to create speed icon", e)
            null
        }
    }

    private fun createNotification(customLayout: RemoteViews, iconText: String): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val activeChannelId = if (highPriority) "SPEED_METER_V7_HIGH" else "SPEED_METER_V7_DEFAULT"

        val notificationTime = if (highPriority) notificationStartTime + 10000000000L else notificationStartTime
        val sortOrder = if (highPriority) "\u0001" else null

        val builder = NotificationCompat.Builder(this, activeChannelId)
            .setCustomContentView(customLayout)
            .setCustomBigContentView(customLayout)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setWhen(notificationTime)
            .setOnlyAlertOnce(true)
            .setCategory(if (highPriority) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setLocalOnly(true)
            .setSortKey(sortOrder)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
            .setSilent(true)

        val speedIcon = createSpeedIcon(iconText)
        if (speedIcon != null) {
            builder.setSmallIcon(speedIcon)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_foreground)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.foregroundServiceBehavior = NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
        }

        return builder.build()
    }

    private fun updateNotification(customLayout: RemoteViews, iconText: String) {
        val notification = createNotification(customLayout, iconText)
        val manager = getSystemService(NotificationManager::class.java)
        manager.safeNotify(NOTIFICATION_ID, notification)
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

    private fun scheduleNetworkWakeup() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val request = android.net.NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val intent = Intent(this, NetworkWakeupReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        cm.registerNetworkCallback(request, pendingIntent)
    }

    private fun cancelNetworkWakeup() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val intent = Intent(this, NetworkWakeupReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            cm.unregisterNetworkCallback(pendingIntent)
        } catch (_: Exception) {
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
