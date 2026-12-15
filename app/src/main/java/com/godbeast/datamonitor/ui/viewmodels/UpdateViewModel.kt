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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UpdatePhase {
    data object Overview : UpdatePhase
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float,
    ) : UpdatePhase
    data class Installing(val apkFile: File) : UpdatePhase
    data class Error(val message: String) : UpdatePhase
}

data class UpdateUiState(
    val isChecking: Boolean = false,
    val isUpdateAvailable: Boolean = false,
    val showHomeBanner: Boolean = false,
    val showTopUpdatePopup: Boolean = false,
    val isUpdateScreenOpen: Boolean = false,
    val latestRelease: AppReleaseInfo? = null,
    val allReleases: List<AppReleaseInfo> = emptyList(),
    val newReleaseCount: Int = 0,
    val aggregateFeatures: Int = 0,
    val aggregateFixes: Int = 0,
    val aggregateOptimizations: Int = 0,
    val phase: UpdatePhase = UpdatePhase.Overview,
    val downloadedApk: File? = null,
    val needsInstallPermissionPrompt: Boolean = false,
)

class UpdateViewModel(
    private val appContext: Context,
    private val repository: UserPreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            InstallEventBus.events.collect { event ->
                when (event) {
                    InstallStatusEvent.Succeeded -> {
                        _uiState.update { it.copy(phase = UpdatePhase.Overview, isUpdateScreenOpen = false) }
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

    fun checkForUpdates(
        forceRefresh: Boolean = false,
        openScreenOnResult: Boolean = false,
        showPopupIfAvailable: Boolean = false,
        onUpToDate: (() -> Unit)? = null,
        onUpdateFound: ((AppReleaseInfo) -> Unit)? = null,
        onError: (() -> Unit)? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isChecking = true) }
            try {
                val ignoredTag = repository.ignoredUpdateVersion.first()
                val rawReleases = ReleaseChangelogParser.fetchAllReleases(
                    context = appContext,
                    forceRefresh = forceRefresh,
                )
                val sortedReleases = AppUpdateHelper.sortReleasesNewestFirst(
                    rawReleases.filterNot { it.isPreRelease },
                )
                val latest = sortedReleases.firstOrNull()

                if (latest == null) {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            isUpdateAvailable = false,
                            showHomeBanner = false,
                            showTopUpdatePopup = false,
                            allReleases = emptyList(),
                        )
                    }
                    onUpToDate?.invoke()
                    return@launch
                }

                repository.setLastUpdateCheckTime(System.currentTimeMillis())

                val current = BuildConfig.VERSION_NAME
                // Always compare installed version against the highest SemVer release directly
                val isNewer = AppUpdateHelper.isNewerVersion(current, latest.versionClean)
                val newerReleases = sortedReleases.filter {
                    AppUpdateHelper.isNewerVersion(current, it.versionClean)
                }

                // Manual check (forceRefresh) always surfaces the banner/popup if an update exists
                val showBanner = isNewer && (forceRefresh || ignoredTag != latest.tagName)
                val showTopPopup = isNewer && (showPopupIfAvailable || showBanner) && !openScreenOnResult

                _uiState.update {
                    it.copy(
                        isChecking = false,
                        isUpdateAvailable = isNewer,
                        showHomeBanner = showBanner,
                        showTopUpdatePopup = if (it.isUpdateScreenOpen) false else showTopPopup,
                        isUpdateScreenOpen = if (openScreenOnResult) true else it.isUpdateScreenOpen,
                        latestRelease = latest,
                        allReleases = sortedReleases,
                        newReleaseCount = newerReleases.size,
                        aggregateFeatures = newerReleases.sumOf { r -> r.featureCount },
                        aggregateFixes = newerReleases.sumOf { r -> r.fixCount },
                        aggregateOptimizations = newerReleases.sumOf { r -> r.optimizationCount },
                    )
                }

                if (isNewer) {
                    onUpdateFound?.invoke(latest)
                } else if (!openScreenOnResult) {
                    onUpToDate?.invoke()
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isChecking = false) }
                onError?.invoke()
            }
        }
    }

    fun dismissTopUpdatePopup() {
        _uiState.update { it.copy(showTopUpdatePopup = false) }
    }

    fun openUpdateScreen() {
        UpdateNotificationHelper.cancel(appContext)
        _uiState.update {
            it.copy(
                isUpdateScreenOpen = true,
                showTopUpdatePopup = false,
                phase = UpdatePhase.Overview,
            )
        }
        if (_uiState.value.allReleases.isEmpty()) {
            checkForUpdates(forceRefresh = false, openScreenOnResult = true)
        }
    }

    fun openReleaseHistory() {
        UpdateNotificationHelper.cancel(appContext)
        _uiState.update {
            it.copy(
                isUpdateScreenOpen = true,
                showTopUpdatePopup = false,
                phase = UpdatePhase.Overview,
            )
        }
        checkForUpdates(forceRefresh = _uiState.value.allReleases.isEmpty(), openScreenOnResult = true)
    }

    fun closeUpdateScreen() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update {
            it.copy(
                isUpdateScreenOpen = false,
                phase = UpdatePhase.Overview,
                needsInstallPermissionPrompt = false,
            )
        }
    }

    fun startDownload() {
        val release = _uiState.value.latestRelease ?: return
        val apkUrl = release.apkDownloadUrl ?: run {
            _uiState.update { it.copy(phase = UpdatePhase.Error("No APK asset attached to ${release.tagName}.")) }
            return
        }
        val fileName = release.apkFileName ?: "ByteMonitor-${release.tagName}.apk"

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    phase = UpdatePhase.Downloading(0L, release.apkSizeBytes, 0f),
                )
            }
            try {
                ApkDownloader.download(
                    context = appContext,
                    downloadUrl = apkUrl,
                    fileName = fileName,
                    expectedSizeBytes = release.apkSizeBytes,
                ).collect { event ->
                    when (event) {
                        is DownloadEvent.Progress -> {
                            _uiState.update {
                                it.copy(
                                    phase = UpdatePhase.Downloading(
                                        bytesDownloaded = event.bytesDownloaded,
                                        totalBytes = event.totalBytes,
                                        progress = event.fraction,
                                    ),
                                )
                            }
                        }
                        is DownloadEvent.Completed -> {
                            _uiState.update { it.copy(downloadedApk = event.apkFile) }
                            triggerInstall(event.apkFile)
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(phase = UpdatePhase.Overview) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(phase = UpdatePhase.Error(e.message ?: "Download failed"))
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(phase = UpdatePhase.Overview) }
    }

    fun triggerInstall(apkFile: File? = _uiState.value.downloadedApk) {
        val file = apkFile ?: return
        if (!ApkInstaller.canRequestPackageInstalls(appContext)) {
            _uiState.update {
                it.copy(
                    phase = UpdatePhase.Installing(file),
                    needsInstallPermissionPrompt = true,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                phase = UpdatePhase.Installing(file),
                needsInstallPermissionPrompt = false,
            )
        }
        viewModelScope.launch {
            try {
                ApkInstaller.commitInstallSession(appContext, file)
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = UpdatePhase.Error(e.message ?: "Install failed")) }
            }
        }
    }

    fun dismissInstallPermissionPrompt() {
        _uiState.update { it.copy(needsInstallPermissionPrompt = false, phase = UpdatePhase.Overview) }
    }

    fun onReturnedFromInstallSettings() {
        val file = _uiState.value.downloadedApk ?: return
        if (ApkInstaller.canRequestPackageInstalls(appContext)) {
            triggerInstall(file)
        }
    }
}
