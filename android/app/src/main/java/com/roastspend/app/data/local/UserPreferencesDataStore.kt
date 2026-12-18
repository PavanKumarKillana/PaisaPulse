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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

@Serializable
data class PresetChip(
    val label: String,
    val amountPaise: Long,
    val category: String = "OTHER"
)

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
    val confirmed18Plus: Boolean,
    val onboardingCompleted: Boolean = false,
    val supabaseUserId: String? = null,
    val isGoogleLinked: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val consentSyncedAtMs: Long? = null
) {
    fun parsedPresets(): List<PresetChip> {
        return runCatching { Json.decodeFromString<List<PresetChip>>(presetChipsJson) }
            .getOrDefault(UserPreferencesDataStore.DEFAULT_PRESETS)
            .take(3)
    }
}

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
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val SUPABASE_USER_ID = stringPreferencesKey("supabase_user_id")
        val IS_GOOGLE_LINKED = booleanPreferencesKey("is_google_linked")
        val LAST_SYNCED_AT_MS = longPreferencesKey("last_synced_at_ms")
        val CONSENT_SYNCED_AT_MS = longPreferencesKey("consent_synced_at_ms")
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
            confirmed18Plus = prefs[Keys.CONFIRMED_18_PLUS] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            supabaseUserId = prefs[Keys.SUPABASE_USER_ID],
            isGoogleLinked = prefs[Keys.IS_GOOGLE_LINKED] ?: false,
            lastSyncedAtMs = prefs[Keys.LAST_SYNCED_AT_MS],
            consentSyncedAtMs = prefs[Keys.CONSENT_SYNCED_AT_MS]
        )
    }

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

    suspend fun completeOnboarding(confirmed18Plus: Boolean) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.CONFIRMED_18_PLUS] = confirmed18Plus
            prefs[Keys.ONBOARDING_COMPLETED] = confirmed18Plus
        }
    }

    suspend fun updateBudgets(dailyLimitPaise: Long, monthlyLimitPaise: Long) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.DAILY_LIMIT_PAISE] = dailyLimitPaise.coerceAtLeast(100L)
            prefs[Keys.MONTHLY_LIMIT_PAISE] = monthlyLimitPaise.coerceAtLeast(100L)
        }
    }

    suspend fun updateVoiceSettings(voiceEnabled: Boolean, quietStartHour: Int, quietEndHour: Int) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.VOICE_ENABLED] = voiceEnabled
            prefs[Keys.QUIET_START_HOUR] = quietStartHour.coerceIn(0, 23)
            prefs[Keys.QUIET_END_HOUR] = quietEndHour.coerceIn(0, 23)
        }
    }

    suspend fun updatePresets(chips: List<PresetChip>) {
        val json = Json.encodeToString(chips.take(3))
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.PRESET_CHIPS_JSON] = json
        }
    }

    suspend fun updateCloudSession(supabaseUserId: String, isGoogleLinked: Boolean) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.SUPABASE_USER_ID] = supabaseUserId
            prefs[Keys.IS_GOOGLE_LINKED] = isGoogleLinked
        }
    }

    suspend fun markLastSynced(timestampMs: Long) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_SYNCED_AT_MS] = timestampMs
        }
    }

    suspend fun markConsentSynced(timestampMs: Long) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.CONSENT_SYNCED_AT_MS] = timestampMs
        }
    }

    suspend fun clearAllForAccountDeletion() {
        context.userPrefsDataStore.edit { it.clear() }
    }

    companion object {
        val DEFAULT_PRESETS = listOf(
            PresetChip("Tea", 2000L, "TEA_SNACKS"),
            PresetChip("Auto", 5000L, "TRANSPORT"),
            PresetChip("Food", 12000L, "FOOD")
        )
        const val DEFAULT_PRESETS_JSON =
            """[{"label":"Tea","amountPaise":2000,"category":"TEA_SNACKS"},{"label":"Auto","amountPaise":5000,"category":"TRANSPORT"},{"label":"Food","amountPaise":12000,"category":"FOOD"}]"""
    }
}
