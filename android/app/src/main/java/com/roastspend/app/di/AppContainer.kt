package com.roastspend.app.di

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.remote.CloudSyncGateway
import com.roastspend.app.data.remote.SupabaseCloudSyncGateway
import com.roastspend.app.data.remote.SyncOrchestrator
import com.roastspend.app.data.repository.SpendRepository
import com.roastspend.app.data.update.UpdateManager
import com.roastspend.app.domain.roast.AndroidRoastBannerNotifier
import com.roastspend.app.domain.roast.LocalMp3RoastVoiceProvider
import com.roastspend.app.domain.roast.RoastBannerNotifier
import com.roastspend.app.domain.roast.RoastVoiceProvider
import com.roastspend.app.widget.SpendPulseWidget
import com.roastspend.app.worker.SyncWorker

/**
 * Lightweight manual dependency container for V1.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val userPreferences: UserPreferencesDataStore by lazy { UserPreferencesDataStore(appContext) }
    val roastVoiceProvider: RoastVoiceProvider by lazy { LocalMp3RoastVoiceProvider(appContext) }
    val roastBannerNotifier: RoastBannerNotifier by lazy { AndroidRoastBannerNotifier(appContext) }
    val cloudSyncGateway: CloudSyncGateway by lazy { SupabaseCloudSyncGateway() }
    val syncOrchestrator: SyncOrchestrator by lazy {
        SyncOrchestrator(database, userPreferences, cloudSyncGateway)
    }
    val spendRepository: SpendRepository by lazy {
        SpendRepository(
            db = database,
            prefs = userPreferences,
            voiceProvider = roastVoiceProvider,
            bannerNotifier = roastBannerNotifier,
            onDataChanged = {
                runCatching { SpendPulseWidget().updateAll(appContext) }
                if (cloudSyncGateway.isConfigured) {
                    SyncWorker.enqueue(appContext)
                }
            }
        )
    }
    val updateManager: UpdateManager by lazy {
        UpdateManager(appContext, userPreferences)
    }
}
