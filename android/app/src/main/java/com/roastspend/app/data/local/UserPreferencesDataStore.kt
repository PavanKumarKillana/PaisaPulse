package com.roastspend.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

data class UserPrefs(
    val installationUuid: String,
    val dailyLimitPaise: Long,
    val monthlyLimitPaise: Long,
    val presetChipsJson: String,
    val voiceEnabled: Boolean,
    val quietStartHour: Int,
    val quietEndHour: Int,
    val insightsConsent: Boolean,
    val insightsConsentAtMs: Long?,
    val confirmed18Plus: Boolean
)

class UserPreferencesDataStore(private val context: Context) {

    private object Keys {
        val INSTALLATION_UUID = stringPreferencesKey("installation_uuid")
        val DAILY_LIMIT_PAISE = longPreferencesKey("daily_limit_paise")
        val MONTHLY_LIMIT_PAISE = longPreferencesKey("monthly_limit_paise")
        val PRESET_CHIPS_JSON = stringPreferencesKey("preset_chips_json")
        val VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
        val QUIET_START_HOUR = intPreferencesKey("quiet_start_hour")
        val QUIET_END_HOUR = intPreferencesKey("quiet_end_hour")
        val INSIGHTS_CONSENT = booleanPreferencesKey("insights_consent")
        val INSIGHTS_CONSENT_AT_MS = longPreferencesKey("insights_consent_at_ms")
        val CONFIRMED_18_PLUS = booleanPreferencesKey("confirmed_18_plus")
    }

    val prefsFlow: Flow<UserPrefs> = context.userPrefsDataStore.data.map { prefs ->
        UserPrefs(
            installationUuid = prefs[Keys.INSTALLATION_UUID] ?: "",
            dailyLimitPaise = prefs[Keys.DAILY_LIMIT_PAISE] ?: 50_000L,
            monthlyLimitPaise = prefs[Keys.MONTHLY_LIMIT_PAISE] ?: 1_500_000L,
            presetChipsJson = prefs[Keys.PRESET_CHIPS_JSON] ?: DEFAULT_PRESETS_JSON,
            voiceEnabled = prefs[Keys.VOICE_ENABLED] ?: true,
            quietStartHour = prefs[Keys.QUIET_START_HOUR] ?: 23,
            quietEndHour = prefs[Keys.QUIET_END_HOUR] ?: 7,
            insightsConsent = prefs[Keys.INSIGHTS_CONSENT] ?: false,
            insightsConsentAtMs = prefs[Keys.INSIGHTS_CONSENT_AT_MS],
            confirmed18Plus = prefs[Keys.CONFIRMED_18_PLUS] ?: false
        )
    }

    /**
     * Generates and persists a local installation UUID on first launch so the app
     * works 100% offline without requiring internet or Supabase authentication.
     */
    suspend fun getOrCreateInstallationUuid(): String {
        val existing = context.userPrefsDataStore.data.first()[Keys.INSTALLATION_UUID]
        if (!existing.isNullOrBlank()) return existing

        val generated = UUID.randomUUID().toString()
        context.userPrefsDataStore.edit { prefs ->
            if (prefs[Keys.INSTALLATION_UUID].isNullOrBlank()) {
                prefs[Keys.INSTALLATION_UUID] = generated
            }
        }
        return context.userPrefsDataStore.data.first()[Keys.INSTALLATION_UUID] ?: generated
    }

    suspend fun updateInsightsConsent(granted: Boolean, timestampMs: Long = System.currentTimeMillis()) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.INSIGHTS_CONSENT] = granted
            prefs[Keys.INSIGHTS_CONSENT_AT_MS] = timestampMs
        }
    }

    companion object {
        const val DEFAULT_PRESETS_JSON =
            """[{"label":"Tea","amountPaise":2000},{"label":"Auto","amountPaise":5000},{"label":"Food","amountPaise":12000}]"""
    }
}
