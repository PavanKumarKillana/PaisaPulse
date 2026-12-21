package com.roastspend.app

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.remote.DeleteAccountOutcome
import com.roastspend.app.data.remote.GoogleAuthHelper
import com.roastspend.app.data.remote.LinkAccountOutcome
import com.roastspend.app.data.remote.SyncOutcome
import com.roastspend.app.data.update.UpdateCheckWorker
import com.roastspend.app.data.update.UpdateUiState
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.service.NotificationListenerHealth
import com.roastspend.app.ui.home.HomeScreen
import com.roastspend.app.ui.insights.InsightsScreen
import com.roastspend.app.ui.insights.AskPaisaPulseScreen
import com.roastspend.app.ui.onboarding.OnboardingScreen
import com.roastspend.app.ui.onboarding.SetupTestScreen
import com.roastspend.app.ui.settings.SettingsScreen
import com.roastspend.app.ui.theme.RoastSpendTheme
import com.roastspend.app.ui.update.UpdateDialog
import com.roastspend.app.widget.SpendPulseWidget
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = (application as RoastSpendApp).container
        UpdateCheckWorker.schedule(this)

        setContent {
            val defaultPrefs = remember {
                UserPrefs(
                    installationUuid = "",
                    dailyLimitPaise = 50_000L,
                    monthlyLimitPaise = 1_500_000L,
                    presetChipsJson = UserPreferencesDataStore.DEFAULT_PRESETS_JSON,
                    voiceEnabled = true,
                    quietStartHour = 23,
                    quietEndHour = 7,
                    insightsConsent = false,
                    insightsConsentAtMs = null,
                    confirmed18Plus = false,
                    onboardingCompleted = false
                )
            }
            val prefs by container.userPreferences.prefsFlow.collectAsState(initial = defaultPrefs)

            RoastSpendTheme(themeMode = prefs.themeMode) {
                val scope = rememberCoroutineScope()
                var listenerEnabled by remember {
                    mutableStateOf(NotificationListenerHealth.isEnabled(this))
                }
                var smsPermissionGranted by remember {
                    mutableStateOf(NotificationListenerHealth.hasReceiveSmsPermission(this))
                }
                var showSetupTest by remember { mutableStateOf(false) }
                BackHandler(enabled = showSetupTest) { showSetupTest = false }
                val smsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    smsPermissionGranted = granted
                }
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            listenerEnabled = NotificationListenerHealth.isEnabled(this@MainActivity)
                            smsPermissionGranted = NotificationListenerHealth.hasReceiveSmsPermission(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(Unit) {
                    container.userPreferences.getOrCreateInstallationUuid()
                    container.updateManager.checkForUpdates(force = false)
                }

                val updateUiState by container.updateManager.uiState.collectAsState()
                val downloadState by container.updateManager.downloadState.collectAsState()
                val showUpdateDialog by container.updateManager.showDialog.collectAsState()
                val availableUpdate = updateUiState as? UpdateUiState.Available
                if (showUpdateDialog && availableUpdate != null) {
                    UpdateDialog(
                        metadata = availableUpdate.metadata,
                        isMandatory = availableUpdate.isMandatory,
                        downloadState = downloadState,
                        onStartDownload = { container.updateManager.startDownload(availableUpdate.metadata) },
                        onCancelDownload = { container.updateManager.cancelDownload() },
                        onInstallApk = { apkFile -> container.updateManager.installDownloadedApk(apkFile) },
                        onDismiss = { container.updateManager.dismissOptionalUpdate(availableUpdate.metadata.versionCode) }
                    )
                }

                if (showSetupTest) {
                    SetupTestScreen(
                        listenerEnabled = listenerEnabled,
                        smsPermissionGranted = smsPermissionGranted,
                        onRequestSmsPermission = { smsLauncher.launch(Manifest.permission.RECEIVE_SMS) },
                        onClose = { showSetupTest = false }
                    )
                } else if (!prefs.onboardingCompleted) {
                    OnboardingScreen(
                        listenerEnabled = listenerEnabled,
                        smsPermissionGranted = smsPermissionGranted,
                        onSmsPermissionResult = { granted -> smsPermissionGranted = granted },
                        onOpenSetupTest = { showSetupTest = true },
                        onContinue = {
                            scope.launch {
                                container.userPreferences.completeOnboarding(confirmed18Plus = true)
                            }
                        }
                    )
                } else {
                    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                    BackHandler(enabled = selectedTab != 0) { selectedTab = 0 }
                    val startOfDayMs = remember {
                        LocalDate.now(ZoneId.systemDefault())
                            .atStartOfDay(ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                    }
                    val thirtyDaysAgoMs = remember(startOfDayMs) {
                        startOfDayMs - 30L * 24L * 60L * 60L * 1000L
                    }

                    val todaySpentPaise by container.database
                        .transactionDao()
                        .observeTodaySpentPaise(startOfDayMs)
                        .collectAsState(initial = 0L)
                    val todayTransactions by container.database
                        .transactionDao()
                        .observeTodayTransactions(startOfDayMs)
                        .collectAsState(initial = emptyList())
                    val recentTransactions by container.database
                        .transactionDao()
                        .observeNormalTransactionsSince(thirtyDaysAgoMs)
                        .collectAsState(initial = emptyList())
                    val latestRoast by container.database
                        .roastLogDao()
                        .observeLatest()
                        .collectAsState(initial = null)

                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") },
                                    label = { Text("Home") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Rounded.Info, contentDescription = "Spending") },
                                    label = { Text("Spending") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = { Text("?", style = MaterialTheme.typography.titleMedium) },
                                    label = { Text("Ask") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 3,
                                    onClick = { selectedTab = 3 },
                                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                                    label = { Text("Settings") }
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(modifier = Modifier.padding(innerPadding)) {
                            when (selectedTab) {
                                0 -> HomeScreen(
                                    todaySpentPaise = todaySpentPaise,
                                    todayTransactions = todayTransactions,
                                    latestRoast = latestRoast,
                                    prefs = prefs,
                                    voiceProvider = container.roastVoiceProvider,
                                    bannerNotifier = container.roastBannerNotifier,
                                    onQuickPresetTap = { preset ->
                                        container.spendRepository.recordManualSpend(
                                            amountPaise = preset.amountPaise,
                                            label = preset.label,
                                            category = preset.category,
                                            source = TransactionSource.WIDGET_PRESET
                                        )
                                    },
                                    onUpdateMapping = { txId, raw, newLabel, newCat ->
                                        container.spendRepository.updateTransactionMapping(txId, raw, newLabel, newCat)
                                    }
                                )
                                1 -> InsightsScreen(recentTransactions = recentTransactions, prefs = prefs, transactionDao = container.database.transactionDao())
                                2 -> AskPaisaPulseScreen(recentTransactions = recentTransactions, prefs = prefs)
                                else -> SettingsScreen(
                                    prefs = prefs,
                                    listenerEnabled = listenerEnabled,
                                    smsPermissionGranted = smsPermissionGranted,
                                    cloudConfigured = container.cloudSyncGateway.isConfigured,
                                    updateUiState = updateUiState,
                                    onCheckForUpdates = {
                                        scope.launch { container.updateManager.checkForUpdates(force = true) }
                                    },
                                    onOpenUpdateDialog = {
                                        container.updateManager.openUpdateDialog()
                                    },
                                    onOpenSetupTest = {
                                        showSetupTest = true
                                    },
                                    onSaveBudgets = { d, m ->
                                        container.userPreferences.updateBudgets(d, m)
                                        runCatching { SpendPulseWidget().updateAll(this@MainActivity) }
                                    },
                                    onSaveApproxBalance = { b ->
                                        container.userPreferences.updateApproxBalance(b)
                                    },
                                    onSaveVoice = { v, qs, qe, mode, personality, notifsEnabled ->
                                        container.userPreferences.updateVoiceSettings(
                                            voiceEnabled = v,
                                            quietStartHour = qs,
                                            quietEndHour = qe,
                                            voiceMode = mode,
                                            personality = personality,
                                            roastNotificationsEnabled = notifsEnabled
                                        )
                                    },
                                    onSaveTheme = { mode ->
                                        container.userPreferences.updateThemeMode(mode)
                                    },
                                    onSavePresets = { chips ->
                                        container.userPreferences.updatePresets(chips)
                                        runCatching { SpendPulseWidget().updateAll(this@MainActivity) }
                                    },
                                    onToggleConsent = { granted ->
                                        container.userPreferences.updateInsightsConsent(granted)
                                    },
                                    onSyncNow = {
                                        when (val r = container.syncOrchestrator.syncPending()) {
                                            is SyncOutcome.NotConfigured -> "Cloud sync not configured."
                                            is SyncOutcome.Success -> "Synced ${r.uploadedCount} transaction(s)."
                                            is SyncOutcome.RetryableError -> "Sync failed: ${r.message}"
                                        }
                                    },
                                    onLinkGoogle = {
                                        runCatching {
                                            val token = GoogleAuthHelper.requestGoogleIdToken(this@MainActivity)
                                            when (val linkRes = container.syncOrchestrator.linkGoogleAccount(token)) {
                                                is LinkAccountOutcome.Linked -> "Google account linked!"
                                                is LinkAccountOutcome.ConflictNeedsUserMerge -> {
                                                    when (val merged = container.syncOrchestrator.signInAndMergeExistingGoogleAccount(token)) {
                                                        is LinkAccountOutcome.MergedExistingAccount ->
                                                            "Merged! Uploaded ${merged.uploadedCount}, pulled ${merged.pulledCount}."
                                                        is LinkAccountOutcome.Failed -> merged.message
                                                        else -> "Merge completed."
                                                    }
                                                }
                                                is LinkAccountOutcome.MergedExistingAccount -> "Account merged."
                                                is LinkAccountOutcome.Failed -> linkRes.message
                                            }
                                        }.getOrElse { it.message ?: "Google sign-in canceled or failed." }
                                    },
                                    onDeleteAccount = {
                                        when (val del = container.syncOrchestrator.deleteAccountAndLocalData()) {
                                            is DeleteAccountOutcome.Deleted -> {
                                                runCatching { SpendPulseWidget().updateAll(this@MainActivity) }
                                                "All cloud and local data deleted."
                                            }
                                            is DeleteAccountOutcome.Failed -> del.message
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
