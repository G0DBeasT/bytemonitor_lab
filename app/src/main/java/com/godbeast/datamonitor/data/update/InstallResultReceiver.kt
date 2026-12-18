package com.godbeast.datamonitor.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface InstallStatusEvent {
    data object Succeeded : InstallStatusEvent
    data class Failed(val message: String) : InstallStatusEvent
    data object Cancelled : InstallStatusEvent
}

object InstallEventBus {
    private val _events = MutableSharedFlow<InstallStatusEvent>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    internal fun emit(event: InstallStatusEvent) {
        _events.tryEmit(event)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                val launched = confirmIntent != null && runCatching {
                    context.startActivity(confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
                if (!launched) {
                    InstallEventBus.emit(InstallStatusEvent.Failed("Could not open Android's install prompt."))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                UpdateNotificationHelper.cancel(context)
                InstallEventBus.emit(InstallStatusEvent.Succeeded)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                InstallEventBus.emit(InstallStatusEvent.Cancelled)
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "Installation failed (status $status)"
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                InstallEventBus.emit(InstallStatusEvent.Failed(msg))
            }
        }
    }
}
