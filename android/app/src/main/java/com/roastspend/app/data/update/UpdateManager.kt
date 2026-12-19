package com.roastspend.app.data.update

import android.content.Context
import com.roastspend.app.BuildConfig
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.domain.update.UpdateDecision
import com.roastspend.domain.update.UpdateMetadata
import com.roastspend.domain.update.UpdatePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val checkedAtMs: Long) : UpdateUiState
    data class Available(
        val decision: UpdateDecision,
        val metadata: UpdateMetadata,
        val isMandatory: Boolean
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

class UpdateManager(
    private val context: Context,
    private val prefsDataStore: UserPreferencesDataStore,
    private val updateService: GitHubUpdateService = GitHubUpdateService(),
    private val apkDownloader: ApkDownloader = ApkDownloader(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private val _showDialog = MutableStateFlow(false)
    val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()

    suspend fun checkForUpdates(force: Boolean) {
        val prefs = prefsDataStore.prefsFlow.first()
        val now = System.currentTimeMillis()
        val lastCheck = prefs.lastUpdateCheckMs ?: 0L
        if (!force && (now - lastCheck) < CHECK_INTERVAL_MS) {
            return
        }

        _uiState.value = UpdateUiState.Checking
        when (val result = updateService.fetchLatestRelease()) {
            is UpdateCheckResult.Success -> {
                prefsDataStore.saveUpdateCheckResult(now, result.rawJson)
                val decision = UpdatePolicy.evaluate(
                    installedVersionCode = BuildConfig.VERSION_CODE,
                    latest = result.metadata,
                    dismissedVersionCode = if (force) null else prefs.dismissedUpdateVersionCode
                )
                when (decision) {
                    is UpdateDecision.NoUpdate -> {
                        _uiState.value = UpdateUiState.UpToDate(now)
                    }
                    is UpdateDecision.OptionalUpdate -> {
                        _uiState.value = UpdateUiState.Available(decision, decision.metadata, isMandatory = false)
                        _showDialog.value = true
                    }
                    is UpdateDecision.MandatoryUpdate -> {
                        _uiState.value = UpdateUiState.Available(decision, decision.metadata, isMandatory = true)
                        _showDialog.value = true
                    }
                }
            }
            is UpdateCheckResult.Error -> {
                _uiState.value = UpdateUiState.Error(result.message)
            }
        }
    }

    fun startDownload(metadata: UpdateMetadata) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            apkDownloader.downloadApk(metadata).collect { state ->
                _downloadState.value = state
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadState.value = DownloadState.Idle
    }

    fun dismissOptionalUpdate(versionCode: Int) {
        _showDialog.value = false
        scope.launch {
            prefsDataStore.dismissUpdateVersion(versionCode)
        }
    }

    fun openUpdateDialog() {
        _showDialog.value = true
    }

    fun installDownloadedApk(apkFile: File): Boolean {
        if (!ApkInstaller.canInstallPackages(context)) {
            ApkInstaller.openInstallPermissionSettings(context)
            return false
        }
        return ApkInstaller.launchInstaller(context, apkFile)
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L // 12 hours
    }
}
