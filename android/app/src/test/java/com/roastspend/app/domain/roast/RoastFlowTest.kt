package com.roastspend.app.domain.roast

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.repository.SpendRepository
import com.roastspend.app.domain.parser.TransactionSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoastFlowTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: UserPreferencesDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesDataStore(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun basePrefs(
        voiceEnabled: Boolean = true,
        quietStart: Int = 23,
        quietEnd: Int = 7
    ) = UserPrefs(
        installationUuid = "test-uuid",
        dailyLimitPaise = 50_000L,
        monthlyLimitPaise = 1_500_000L,
        presetChipsJson = UserPreferencesDataStore.DEFAULT_PRESETS_JSON,
        voiceEnabled = voiceEnabled,
        quietStartHour = quietStart,
        quietEndHour = quietEnd,
        insightsConsent = false,
        insightsConsentAtMs = null,
        confirmed18Plus = true
    )

    @Test
    fun `voice provider falls back when voice is disabled or in quiet hours or clip is missing`() = runBlocking {
        val roast = RoastEngine.evaluate(10_000L, 50_000L, null, variantIndex = 1)

        val disabledProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 14 })
        val r1 = disabledProvider.playRoast(roast, basePrefs(voiceEnabled = false))
        assertEquals(VoicePlaybackOutcome.FallbackRequired("VOICE_DISABLED"), r1)

        val quietProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 1 }) // 1 AM in 23..7
        val r2 = quietProvider.playRoast(roast, basePrefs(voiceEnabled = true, quietStart = 23, quietEnd = 7))
        assertEquals(VoicePlaybackOutcome.FallbackRequired("QUIET_HOURS"), r2)

        assertFalse(LocalMp3RoastVoiceProvider.isWithinQuietHours(14, 23, 7))
        assertTrue(LocalMp3RoastVoiceProvider.isWithinQuietHours(23, 23, 7))

        val missingClipProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 14 })
        val r3 = missingClipProvider.playRoast(roast, basePrefs(voiceEnabled = true))
        assertEquals(VoicePlaybackOutcome.FallbackRequired("CLIP_MISSING"), r3)
    }

    @Test
    fun `end-to-end habit detection persists roast log and triggers banner fallback`() = runBlocking {
        val shownBanners = mutableListOf<RoastResult>()
        val fakeBanner = object : RoastBannerNotifier {
            override fun showFallbackBanner(roast: RoastResult): Boolean {
                shownBanners.add(roast)
                return true
            }
        }

        val repo = SpendRepository(
            db = db,
            prefs = prefs,
            voiceProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 18 }),
            bannerNotifier = fakeBanner
        )

        val zone = ZoneId.systemDefault()
        val d1 = LocalDateTime.of(2026, 12, 10, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val d2 = LocalDateTime.of(2026, 12, 12, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val d3 = LocalDateTime.of(2026, 12, 15, 18, 0).atZone(zone).toInstant().toEpochMilli()

        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.WIDGET_PRESET, d1)
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.WIDGET_PRESET, d2)
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.WIDGET_PRESET, d3)

        val latestRoast = db.roastLogDao().observeLatest().first()
        assertNotNull(latestRoast)
        assertEquals("HABIT_REPEAT", latestRoast!!.triggerType)
        assertTrue(latestRoast.message.contains("Tea"))
        assertEquals(3, shownBanners.size)
        assertEquals(RoastTrigger.HABIT_REPEAT, shownBanners.last().trigger)
    }
}
