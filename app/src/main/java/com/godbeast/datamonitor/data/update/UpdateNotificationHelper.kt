package com.godbeast.datamonitor.data.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.godbeast.datamonitor.ByteMonitorApplication
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R

object UpdateNotificationHelper {
    const val CHANNEL_ID = "bytemonitor_app_updates"
    const val NOTIFICATION_ID = 2001
    const val EXTRA_UPDATE_NAV_TARGET = "extra_update_nav_target"
    const val EXTRA_UPDATE_TAG = "extra_update_tag"
    const val TARGET_HOME = "home"
    const val TARGET_UPDATE_SCREEN = "update_screen"

    private const val ACTION_OPEN_UPDATE_BODY = "com.godbeast.datamonitor.ACTION_OPEN_UPDATE_BODY"
    private const val ACTION_OPEN_UPDATE_WHATS_NEW = "com.godbeast.datamonitor.ACTION_OPEN_UPDATE_WHATS_NEW"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_updates_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        val manager = NotificationManagerCompat.from(context)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun updateIntent(context: Context, requestCode: Int, action: String, tag: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_UPDATE_NAV_TARGET, TARGET_UPDATE_SCREEN)
            putExtra(EXTRA_UPDATE_TAG, tag)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun showUpdateAvailableNotification(context: Context, release: AppReleaseInfo): Boolean {
        return try {
            if (!canPostNotifications(context)) return false
            ensureChannel(context)

            val contentPendingIntent = updateIntent(
                context, NOTIFICATION_ID, ACTION_OPEN_UPDATE_BODY, release.tagName,
            )
            val whatsNewPendingIntent = updateIntent(
                context, NOTIFICATION_ID + 1, ACTION_OPEN_UPDATE_WHATS_NEW, release.tagName,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_bytemonitor)
                .setContentTitle(context.getString(R.string.notif_update_title))
                .setContentText(context.getString(R.string.notif_update_body, release.versionClean))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setAutoCancel(true)
                .setOngoing(false)
                .setContentIntent(contentPendingIntent)
                .addAction(0, context.getString(R.string.notif_action_whats_new), whatsNewPendingIntent)
                .build()

            // The app may have opened while the system prepared the channel and intents.
            if (ByteMonitorApplication.isAppInForeground) return false
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            // Permission may be revoked between the check and notify().
            false
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
