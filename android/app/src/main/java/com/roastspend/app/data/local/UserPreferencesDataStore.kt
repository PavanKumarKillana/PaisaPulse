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
import com.roastspend.app.domain.roast.RoastPersonality
import com.roastspend.app.domain.roast.VoiceMode
import com.roastspend.app.ui.theme.ThemeMode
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
    val voiceMode: VoiceMode = VoiceMode.FRUSTRATED,
    val roastPersonality: RoastPersonality = RoastPersonality.DRAMATIC_TELUGU,
    val roastNotificationsEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val quietStartHour: Int,
    val quietEndHour: Int,
    val insightsConsent: Boolean,
    val insightsConsentAtMs: Long?,
    val confirmed18Plus: Boolean,
    val onboardingCompleted: Boolean = false,
    val supabaseUserId: String? = null,
    val isGoogleLinked: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val consentSyncedAtMs: Long? = null,
    val lastUpdateCheckMs: Long? = null,
    val cachedUpdateJson: String? = null,
    val dismissedUpdateVersionCode: Int? = null,
    val approxBalancePaise: Long? = null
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
        val VOICE_MODE = stringPreferencesKey("voice_mode")
        val ROAST_PERSONALITY = stringPreferencesKey("roast_personality")
        val ROAST_NOTIFICATIONS_ENABLED = booleanPreferencesKey("roast_notifications_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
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
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val CACHED_UPDATE_JSON = stringPreferencesKey("cached_update_json")
        val DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
        val APPROX_BALANCE_PAISE = longPreferencesKey("approx_balance_paise")
    }

    val prefsFlow: Flow<UserPrefs> = context.userPrefsDataStore.data.map { prefs ->
        UserPrefs(
            installationUuid = prefs[Keys.INSTALLATION_UUID] ?: "",
            dailyLimitPaise = prefs[Keys.DAILY_LIMIT_PAISE] ?: 50_000L,
            monthlyLimitPaise = prefs[Keys.MONTHLY_LIMIT_PAISE] ?: 1_500_000L,
            presetChipsJson = prefs[Keys.PRESET_CHIPS_JSON] ?: DEFAULT_PRESETS_JSON,
            voiceEnabled = prefs[Keys.VOICE_ENABLED] ?: true,
            voiceMode = prefs[Keys.VOICE_MODE]?.let {
                runCatching { VoiceMode.valueOf(it) }.getOrNull()
            } ?: VoiceMode.FRUSTRATED,
            roastPersonality = prefs[Keys.ROAST_PERSONALITY]?.let {
                runCatching { RoastPersonality.valueOf(it) }.getOrNull()
            } ?: RoastPersonality.DRAMATIC_TELUGU,
            roastNotificationsEnabled = prefs[Keys.ROAST_NOTIFICATIONS_ENABLED] ?: true,
            themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { ThemeMode.valueOf(it) }.getOrNull()
            } ?: ThemeMode.SYSTEM,
            quietStartHour = prefs[Keys.QUIET_START_HOUR] ?: 23,
            quietEndHour = prefs[Keys.QUIET_END_HOUR] ?: 7,
            insightsConsent = prefs[Keys.INSIGHTS_CONSENT] ?: false,
            insightsConsentAtMs = prefs[Keys.INSIGHTS_CONSENT_AT_MS],
            confirmed18Plus = prefs[Keys.CONFIRMED_18_PLUS] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            supabaseUserId = prefs[Keys.SUPABASE_USER_ID],
            isGoogleLinked = prefs[Keys.IS_GOOGLE_LINKED] ?: false,
            lastSyncedAtMs = prefs[Keys.LAST_SYNCED_AT_MS],
            consentSyncedAtMs = prefs[Keys.CONSENT_SYNCED_AT_MS],
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS],
            cachedUpdateJson = prefs[Keys.CACHED_UPDATE_JSON],
            dismissedUpdateVersionCode = prefs[Keys.DISMISSED_UPDATE_VERSION_CODE],
            approxBalancePaise = prefs[Keys.APPROX_BALANCE_PAISE]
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

    suspend fun updateVoiceSettings(
        voiceEnabled: Boolean,
        quietStartHour: Int,
        quietEndHour: Int,
        voiceMode: VoiceMode = VoiceMode.FRUSTRATED,
        personality: RoastPersonality = RoastPersonality.DRAMATIC_TELUGU,
        roastNotificationsEnabled: Boolean = true
    ) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.VOICE_ENABLED] = voiceEnabled
            prefs[Keys.VOICE_MODE] = voiceMode.name
            prefs[Keys.ROAST_PERSONALITY] = personality.name
            prefs[Keys.ROAST_NOTIFICATIONS_ENABLED] = roastNotificationsEnabled
            prefs[Keys.QUIET_START_HOUR] = quietStartHour.coerceIn(0, 23)
            prefs[Keys.QUIET_END_HOUR] = quietEndHour.coerceIn(0, 23)
        }
    }

    suspend fun updateThemeMode(themeMode: ThemeMode) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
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

    suspend fun saveUpdateCheckResult(checkedAtMs: Long, cachedJson: String?) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_MS] = checkedAtMs
            if (cachedJson != null) {
                prefs[Keys.CACHED_UPDATE_JSON] = cachedJson
            } else {
                prefs.remove(Keys.CACHED_UPDATE_JSON)
            }
        }
    }

    suspend fun dismissUpdateVersion(versionCode: Int) {
        context.userPrefsDataStore.edit { prefs ->
            prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] = versionCode
        }
    }

    suspend fun updateApproxBalance(balancePaise: Long?) {
        context.userPrefsDataStore.edit { prefs ->
            if (balancePaise != null) {
                prefs[Keys.APPROX_BALANCE_PAISE] = balancePaise
            } else {
                prefs.remove(Keys.APPROX_BALANCE_PAISE)
            }
        }
    }

    suspend fun adjustApproxBalance(deltaPaise: Long) {
        context.userPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.APPROX_BALANCE_PAISE] ?: return@edit
            prefs[Keys.APPROX_BALANCE_PAISE] = current + deltaPaise
        }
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
