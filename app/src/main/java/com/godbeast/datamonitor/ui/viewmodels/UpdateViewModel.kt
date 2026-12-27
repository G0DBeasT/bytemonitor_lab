package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.update.ApkDownloader
import com.godbeast.datamonitor.data.update.ApkInstaller
import com.godbeast.datamonitor.data.update.AppReleaseInfo
import com.godbeast.datamonitor.data.update.AppUpdateHelper
import com.godbeast.datamonitor.data.update.DownloadEvent
import com.godbeast.datamonitor.data.update.InstallEventBus
import com.godbeast.datamonitor.data.update.InstallStatusEvent
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import com.godbeast.datamonitor.data.update.UpdateNotificationHelper
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RESUME_COOLDOWN_MS = 60_000L
private const val FOREGROUND_INTERVAL_MS = 15 * 60_000L
private const val RETRY_INTERVAL_MS = 2 * 60_000L

sealed interface UpdatePhase {
    data object Overview : UpdatePhase
    data class Downloading(val progress: DownloadEvent.Progress) : UpdatePhase
    data object Installing : UpdatePhase
    data class Error(val message: String) : UpdatePhase
}

data class UpdateUiState(
    val isChecking: Boolean = false,
    val isUpdateAvailable: Boolean = false,
    val showTopUpdatePopup: Boolean = false,
    val isUpdateScreenOpen: Boolean = false,
    val latestRelease: AppReleaseInfo? = null,
    val phase: UpdatePhase = UpdatePhase.Overview,
    val downloadedApk: File? = null,
    val needsInstallPermissionPrompt: Boolean = false,
)

class UpdateViewModel(
    private val appContext: Context,
    private val repository: UserPreferencesRepository,
    private val fetchRelease: suspend (Boolean) -> AppReleaseInfo? = { forceRefresh ->
        ReleaseChangelogParser.fetchLatestRelease(appContext, forceRefresh = forceRefresh)
    },
) : ViewModel() {
    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState = _uiState.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var installJob: Job? = null
    private var dismissedPopupTag: String? = null

    init {
        viewModelScope.launch {
            InstallEventBus.events.collect { event ->
                when (event) {
                    InstallStatusEvent.Succeeded -> {
                        checkJob?.cancel()
                        _uiState.value = UpdateUiState()
                        UpdateNotificationHelper.cancel(appContext)
                        withContext(Dispatchers.IO) {
                            ReleaseChangelogParser.clearCache(appContext)
                            ApkDownloader.clearCache(appContext)
                        }
                    }
                    InstallStatusEvent.Cancelled -> {
                        _uiState.update { it.copy(phase = UpdatePhase.Overview) }
                    }
                    is InstallStatusEvent.Failed -> {
                        _uiState.update { it.copy(phase = UpdatePhase.Error(event.message)) }
                    }
                }
            }
        }
    }

    // Collected only while resumed. The worker also saves the release before writing
    // lastUpdateCheckTime, so its result can reach an open app without a notification.
    internal suspend fun observeAutomaticUpdates() {
        var resuming = true
        repository.lastUpdateCheckTime.collectLatest { checkedAt ->
            val cached = ReleaseChangelogParser.cachedRelease(appContext)
            if (cached != null) offerCachedUpdate(cached)

            val interval = when {
                !resuming -> FOREGROUND_INTERVAL_MS
                cached != null -> RESUME_COOLDOWN_MS
                else -> 0L
            }
            resuming = false
            val elapsed = System.currentTimeMillis() - checkedAt
            if (elapsed in 0 until interval) delay(interval - elapsed)
            // A successful check advances the timestamp and restarts this collector.
            // A failed connection leaves it unchanged, so retry while still visible.
            while (true) {
                checkForUpdates(forceRefresh = true, showPopupIfAvailable = true)
                delay(RETRY_INTERVAL_MS)
            }
        }
    }

    private suspend fun offerCachedUpdate(release: AppReleaseInfo) {
        if (!AppUpdateHelper.isNewerVersion(BuildConfig.VERSION_NAME, release.versionClean) ||
            release.tagName == repository.ignoredUpdateVersion.first()
        ) return
        val state = uiState.value
        if (state.isChecking || state.isUpdateScreenOpen || release.tagName == dismissedPopupTag) return
        val current = state.latestRelease
        if (current != null && !AppUpdateHelper.isNewerVersion(current.versionClean, release.versionClean)) return
        _uiState.value = UpdateUiState(
            isUpdateAvailable = true,
            latestRelease = release,
            showTopUpdatePopup = true,
        )
    }

    fun checkForUpdates(
        forceRefresh: Boolean = false,
        openScreenIfAvailable: Boolean = false,
        showPopupIfAvailable: Boolean = false,
        onUpToDate: (() -> Unit)? = null,
        onError: (() -> Unit)? = null,
    ) {
        // Configuration changes and startup checks must not interrupt a manual check or install.
        if (uiState.value.isUpdateScreenOpen || (uiState.value.isChecking && !openScreenIfAvailable)) return
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            _uiState.update { it.copy(isChecking = true) }
            try {
                val latest = fetchRelease(forceRefresh)
                repository.setLastUpdateCheckTime(System.currentTimeMillis())
                if (latest == null || !AppUpdateHelper.isNewerVersion(BuildConfig.VERSION_NAME, latest.versionClean)) {
                    UpdateNotificationHelper.cancel(appContext)
                    _uiState.value = UpdateUiState()
                    onUpToDate?.invoke()
                    return@launch
                }

                val showPopup = showPopupIfAvailable && !openScreenIfAvailable &&
                    repository.checkUpdatesAutomatically.first() &&
                    latest.tagName != repository.ignoredUpdateVersion.first() && latest.tagName != dismissedPopupTag
                if (openScreenIfAvailable) {
                    dismissedPopupTag = latest.tagName
                    UpdateNotificationHelper.cancel(appContext)
                }
                _uiState.value = UpdateUiState(
                    isUpdateAvailable = true,
                    latestRelease = latest,
                    showTopUpdatePopup = showPopup,
                    isUpdateScreenOpen = openScreenIfAvailable,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isChecking = false) }
                onError?.invoke()
            }
        }
    }

    fun dismissTopUpdatePopup() {
        dismissedPopupTag = uiState.value.latestRelease?.tagName
        _uiState.update { it.copy(showTopUpdatePopup = false) }
    }

    fun openUpdateScreen(notifiedTag: String? = null) {
        // Notification actions don't auto-cancel. Clear the card even on a cold
        // start, before waiting for the cached release or a network fallback.
        UpdateNotificationHelper.cancel(appContext)
        val state = uiState.value
        val current = state.latestRelease
        // While the activity was stopped the worker may have cached a newer APK.
        // Use the tag only to invalidate stale UI. Load the APK URL from the release cache.
        val stale = notifiedTag != null && current != null &&
            AppUpdateHelper.isNewerVersion(current.versionClean, notifiedTag)
        if (stale) {
            if (state.phase is UpdatePhase.Downloading || state.phase == UpdatePhase.Installing ||
                state.needsInstallPermissionPrompt
            ) return
            _uiState.value = UpdateUiState()
        }
        if (stale || !state.isUpdateAvailable) {
            checkForUpdates(forceRefresh = false, openScreenIfAvailable = true)
            return
        }
        checkJob?.cancel()
        dismissedPopupTag = current?.tagName
        _uiState.update {
            it.copy(isChecking = false, isUpdateScreenOpen = true, showTopUpdatePopup = false)
        }
    }

    fun closeUpdateScreen() {
        downloadJob?.cancel()
        installJob?.cancel()
        _uiState.update {
            it.copy(
                isUpdateScreenOpen = false,
                phase = UpdatePhase.Overview,
                needsInstallPermissionPrompt = false,
            )
        }
    }

    fun startDownload() {
        val release = uiState.value.latestRelease ?: return
        val apkUrl = release.apkDownloadUrl ?: return
        val fileName = release.apkFileName ?: "ByteMonitor-${release.tagName}.apk"
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    phase = UpdatePhase.Downloading(DownloadEvent.Progress(0L, release.apkSizeBytes)),
                    downloadedApk = null,
                )
            }
            try {
                ApkDownloader.download(appContext, apkUrl, fileName, release.apkSizeBytes).collect { event ->
                    when (event) {
                        is DownloadEvent.Progress -> {
                            _uiState.update { it.copy(phase = UpdatePhase.Downloading(event)) }
                        }
                        is DownloadEvent.Completed -> {
                            _uiState.update { it.copy(downloadedApk = event.apkFile) }
                            triggerInstall()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = UpdatePhase.Error(e.message ?: "Download failed")) }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        _uiState.update { it.copy(phase = UpdatePhase.Overview) }
    }

    fun triggerInstall() {
        val state = uiState.value
        val file = state.downloadedApk ?: return
        val release = state.latestRelease ?: return
        if (state.phase == UpdatePhase.Installing || installJob?.isActive == true) return
        if (!ApkInstaller.canRequestPackageInstalls(appContext)) {
            _uiState.update { it.copy(phase = UpdatePhase.Overview, needsInstallPermissionPrompt = true) }
            return
        }
        _uiState.update { it.copy(phase = UpdatePhase.Installing, needsInstallPermissionPrompt = false) }
        installJob = viewModelScope.launch {
            try {
                ApkInstaller.commitInstallSession(appContext, file, release.versionClean)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = UpdatePhase.Error(e.message ?: "Install failed")) }
            }
        }
    }

    fun dismissInstallPermissionPrompt() {
        _uiState.update { it.copy(needsInstallPermissionPrompt = false) }
    }

    fun onReturnedFromInstallSettings() {
        if (uiState.value.needsInstallPermissionPrompt && ApkInstaller.canRequestPackageInstalls(appContext)) {
            triggerInstall()
        }
    }
}
