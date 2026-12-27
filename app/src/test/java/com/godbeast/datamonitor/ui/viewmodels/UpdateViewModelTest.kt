package com.godbeast.datamonitor.ui.viewmodels

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.update.AppReleaseInfo
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdateViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val repo = UserPreferencesRepository(context)
    private val latest = AppReleaseInfo("v99.1.1", 0, null, null, 0, emptyList())
    private val current = latest.copy(tagName = "v${BuildConfig.VERSION_NAME}")
    private val cache = File(context.filesDir, "latest_release_cache.json")
    private lateinit var vm: UpdateViewModel

    @Before fun setup() = runBlocking {
        ReleaseChangelogParser.clearCache(context)
        repo.setLastUpdateCheckTime(0L)
        repo.setCheckUpdatesAutomatically(true)
        repo.setIgnoredUpdateVersion("")
    }

    @After fun cleanup() {
        if (::vm.isInitialized) vm.viewModelScope.cancel()
        ReleaseChangelogParser.clearCache(context)
    }

    private suspend fun awaitState(condition: (UpdateUiState) -> Boolean) {
        withTimeout(5000) {
            while (!condition(vm.uiState.value)) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(5)
            }
        }
    }

    @Test fun returnToForegroundRechecksRecentNegativeCacheWithoutNotificationPermission() = runBlocking {
        repo.setUpdateNotificationsEnabled(false)
        cache.writeText(Json.encodeToString(current))
        repo.setLastUpdateCheckTime(System.currentTimeMillis() - 90_000L)
        val requests = mutableListOf<Boolean>()
        vm = UpdateViewModel(context, repo) { force -> requests.add(force); latest }
        val observer = launch { vm.observeAutomaticUpdates() }
        awaitState { it.showTopUpdatePopup }
        assertEquals(listOf(true), requests)
        assertFalse(vm.uiState.value.isUpdateScreenOpen)
        observer.cancelAndJoin()
    }

    @Test fun workerCanOfferNewTagWhileOpenAndDismissalSurvivesResume() = runBlocking {
        val requests = mutableListOf<Boolean>()
        vm = UpdateViewModel(context, repo) { force -> requests.add(force); current }
        cache.writeText(Json.encodeToString(latest))
        repo.setLastUpdateCheckTime(System.currentTimeMillis() - 1000L)
        val first = launch { vm.observeAutomaticUpdates() }
        awaitState { it.showTopUpdatePopup }
        first.cancelAndJoin()
        vm.dismissTopUpdatePopup()
        val resumed = launch { vm.observeAutomaticUpdates() }
        // Let the resumed collector process the same cached tag.
        delay(100)
        assertFalse(vm.uiState.value.showTopUpdatePopup)
        cache.writeText(Json.encodeToString(latest.copy(tagName = "v99.1.2")))
        repo.setLastUpdateCheckTime(System.currentTimeMillis())
        awaitState { it.showTopUpdatePopup && it.latestRelease?.tagName == "v99.1.2" }
        assertTrue(requests.isEmpty())
        vm.openUpdateScreen()
        assertTrue(vm.uiState.value.isUpdateScreenOpen)
        assertFalse(vm.uiState.value.showTopUpdatePopup)
        resumed.cancelAndJoin()
    }

    @Test fun disablingAutomaticChecksDuringRequestSuppressesPopupButAllowsManualChecks() = runBlocking {
        val response = CompletableDeferred<AppReleaseInfo>()
        vm = UpdateViewModel(context, repo) { response.await() }
        vm.checkForUpdates(forceRefresh = true, showPopupIfAvailable = true)
        awaitState { it.isChecking }
        repo.setCheckUpdatesAutomatically(false)
        response.complete(latest)
        awaitState { !it.isChecking && it.isUpdateAvailable }
        assertFalse(vm.uiState.value.showTopUpdatePopup)
        vm.checkForUpdates(forceRefresh = true, openScreenIfAvailable = true)
        awaitState { it.isUpdateScreenOpen }
        assertFalse(vm.uiState.value.showTopUpdatePopup)
    }

    @Test fun notificationTakesPriorityOverPendingAutomaticCheck() = runBlocking {
        val automatic = CompletableDeferred<AppReleaseInfo>()
        vm = UpdateViewModel(context, repo) { force -> if (force) automatic.await() else latest }
        vm.checkForUpdates(forceRefresh = true, showPopupIfAvailable = true)
        awaitState { it.isChecking }
        vm.openUpdateScreen(notifiedTag = latest.tagName)
        awaitState { it.isUpdateScreenOpen }
        automatic.complete(current)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(vm.uiState.value.isUpdateScreenOpen)
        assertFalse(vm.uiState.value.showTopUpdatePopup)
    }
}
