package com.roastspend.app.di

import android.content.Context
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.repository.SpendRepository

/**
 * Lightweight manual dependency container for V1.
 */
class AppContainer(context: Context) {
    val database: AppDatabase by lazy { AppDatabase.build(context) }
    val userPreferences: UserPreferencesDataStore by lazy { UserPreferencesDataStore(context) }
    val spendRepository: SpendRepository by lazy { SpendRepository(database, userPreferences) }
}
