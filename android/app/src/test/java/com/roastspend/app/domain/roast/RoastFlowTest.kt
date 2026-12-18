package com.roastspend.app.domain.roast

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.UserPrefs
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
        voiceMode: VoiceMode = VoiceMode.FRUSTRATED,
        quietStart: Int = 23,
        quietEnd: Int = 7
    ) = UserPrefs(
        installationUuid = "test-uuid",
        dailyLimitPaise = 50_000L,
        monthlyLimitPaise = 1_500_000L,
        presetChipsJson = UserPreferencesDataStore.DEFAULT_PRESETS_JSON,
        voiceEnabled = voiceEnabled,
        voiceMode = voiceMode,
        quietStartHour = quietStart,
        quietEndHour = quietEnd,
        insightsConsent = false,
        insightsConsentAtMs = null,
        confirmed18Plus = true
    )

    @Test
    fun `voice provider falls back when voice disabled quiet hours or clip missing`() = runBlocking {
        val roast = RoastEngine.evaluate(10_000L, 50_000L, null, variantIndex = 1)

        val disabledProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 14 })
        assertEquals(
            VoicePlaybackOutcome.FallbackRequired("VOICE_DISABLED"),
            disabledProvider.playRoast(roast, basePrefs(voiceEnabled = false), bypassCooldown = true)
        )

        val quietProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 1 })
        assertEquals(
            VoicePlaybackOutcome.FallbackRequired("QUIET_HOURS"),
            quietProvider.playRoast(roast, basePrefs(voiceEnabled = true, quietStart = 23, quietEnd = 7), bypassCooldown = true)
        )

        assertFalse(LocalMp3RoastVoiceProvider.isWithinQuietHours(14, 23, 7))
        assertTrue(LocalMp3RoastVoiceProvider.isWithinQuietHours(23, 23, 7))

        val missingClipProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 14 })
        val nonexistentRoast = roast.copy(audioClipName = "roast_nonexistent_clip_99")
        assertEquals(
            VoicePlaybackOutcome.FallbackRequired("CLIP_MISSING"),
            missingClipProvider.playRoast(nonexistentRoast, basePrefs(voiceEnabled = true))
        )
    }

    @Test
    fun `automatic 60s cooldown suppresses rapid playback while manual replay bypasses cooldown`() = runBlocking {
        var fakeNow = 1_000_000L
        val provider = LocalMp3RoastVoiceProvider(
            context = context,
            currentHourProvider = { 14 },
            nowMsProvider = { fakeNow },
            rawResIdResolver = { 12345 },
            mediaStarter = { true }
        )

        val roast = RoastEngine.evaluate(10_000L, 50_000L, null, variantIndex = 1)
        val p = basePrefs(voiceEnabled = true)

        // First automatic play succeeds
        assertTrue(provider.playRoast(roast, p, bypassCooldown = false) is VoicePlaybackOutcome.Played)

        // 20 seconds later: automatic play hits COOLDOWN
        fakeNow += 20_000L
        assertEquals(
            VoicePlaybackOutcome.FallbackRequired("COOLDOWN"),
            provider.playRoast(roast, p, bypassCooldown = false)
        )

        // Manual Replay Voice bypasses cooldown
        assertTrue(provider.playRoast(roast, p, bypassCooldown = true) is VoicePlaybackOutcome.Played)

        // Manual Replay Voice still respects voiceEnabled = false
        assertEquals(
            VoicePlaybackOutcome.FallbackRequired("VOICE_DISABLED"),
            provider.playRoast(roast, basePrefs(voiceEnabled = false), bypassCooldown = true)
        )

        // After 60 seconds, automatic play works again
        fakeNow += 61_000L
        assertTrue(provider.playRoast(roast, p, bypassCooldown = false) is VoicePlaybackOutcome.Played)
    }

    @Test
    fun `consecutive warnings switch to frustrated on 2nd warning and CHILL_SAVE resets count`() = runBlocking {
        val repo = SpendRepository(
            db = db,
            prefs = prefs,
            voiceProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 14 }),
            bannerNotifier = object : RoastBannerNotifier {
                override fun showFallbackBanner(roast: RoastResult, silent: Boolean) = true
            }
        )

        prefs.updateBudgets(dailyLimitPaise = 10_000L, monthlyLimitPaise = 300_000L) // ₹100 daily
        prefs.updateVoiceSettings(voiceEnabled = true, quietStartHour = 23, quietEndHour = 7, voiceMode = VoiceMode.FRUSTRATED)

        val zone = ZoneId.systemDefault()
        val baseMs = LocalDateTime.of(2026, 12, 18, 14, 0).atZone(zone).toInstant().toEpochMilli()

        // Baseline CHILL_SAVE spend: ₹30 / ₹100 (30%)
        repo.recordManualSpend(3000L, "Snack0", "FOOD", TransactionSource.QUICK_ADD, baseMs)
        // 1st warning: +₹25 = ₹55 / ₹100 (55% -> WATCH_OUT, single tx 25% < 50%) -> normal watch_out clip
        repo.recordManualSpend(2500L, "Snack1", "FOOD", TransactionSource.QUICK_ADD, baseMs + 500L)
        val log1 = db.roastLogDao().observeLatest().first()!!
        assertEquals("WATCH_OUT", log1.triggerType)
        assertTrue(log1.audioClipName!!.startsWith("roast_te_normal_watch_out_"))

        // 2nd consecutive warning: +₹25 = ₹85 / ₹100 (85% -> DANGER) -> frustrated clip!
        repo.recordManualSpend(2500L, "Snack2", "FOOD", TransactionSource.QUICK_ADD, baseMs + 1000L)
        val log2 = db.roastLogDao().observeLatest().first()!!
        assertEquals("DANGER", log2.triggerType)
        assertTrue(log2.audioClipName!!.startsWith("roast_te_frustrated_"))

        // Increase daily limit so next spend is CHILL_SAVE (₹95 / ₹500 = 19%) -> resets consecutive warnings
        prefs.updateBudgets(dailyLimitPaise = 50_000L, monthlyLimitPaise = 1_500_000L)
        repo.recordManualSpend(1000L, "Water", "OTHER", TransactionSource.QUICK_ADD, baseMs + 2000L)
        val log3 = db.roastLogDao().observeLatest().first()!!
        assertEquals("CHILL_SAVE", log3.triggerType)
        assertTrue(log3.audioClipName!!.startsWith("roast_te_normal_chill_save_"))

        // Next warning after CHILL_SAVE reset: +₹200 = ₹295 / ₹500 (59% -> WATCH_OUT) -> normal watch_out again!
        repo.recordManualSpend(20_000L, "Lunch", "FOOD", TransactionSource.QUICK_ADD, baseMs + 3000L)
        val log4 = db.roastLogDao().observeLatest().first()!!
        assertEquals("WATCH_OUT", log4.triggerType)
        assertTrue(log4.audioClipName!!.startsWith("roast_te_normal_watch_out_"))
    }

    @Test
    fun `end-to-end habit detection persists roast log and triggers banner fallback`() = runBlocking {
        val shownBanners = mutableListOf<RoastResult>()
        val repo = SpendRepository(
            db = db,
            prefs = prefs,
            voiceProvider = LocalMp3RoastVoiceProvider(context, currentHourProvider = { 18 }),
            bannerNotifier = object : RoastBannerNotifier {
                override fun showFallbackBanner(roast: RoastResult, silent: Boolean): Boolean {
                    shownBanners.add(roast)
                    return true
                }
            }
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

    @Test
    fun `all 18 raw audio resources exist in R raw and open as non-empty streams`() {
        val rawFields = com.roastspend.app.R.raw::class.java.fields
            .filter { it.name.startsWith("roast_te_") }
        assertEquals("Expected 18 roast_te_* resources in R.raw", 18, rawFields.size)

        for (field in rawFields) {
            val resId = context.resources.getIdentifier(field.name, "raw", context.packageName)
            assertTrue("Missing resource for ${field.name}", resId != 0)
            val byteCount = context.resources.openRawResource(resId).use { stream ->
                stream.readBytes().size
            }
            assertTrue("Empty stream for ${field.name}", byteCount > 0)
        }

        // Also verify every RoastEngine trigger & mode resolves to a real packaged resource
        val sampleOutputs = listOf(
            RoastEngine.evaluate(10_000L, 50_000L, null, 1, VoiceMode.NORMAL),
            RoastEngine.evaluate(26_000L, 50_000L, null, 1, VoiceMode.NORMAL),
            RoastEngine.evaluate(42_000L, 50_000L, null, 1, VoiceMode.NORMAL),
            RoastEngine.evaluate(55_000L, 50_000L, null, 1, VoiceMode.NORMAL),
            RoastEngine.evaluate(55_000L, 50_000L, null, 1, VoiceMode.FRUSTRATED, priorConsecutiveWarnings = 1)
        )
        for (roast in sampleOutputs) {
            val id = context.resources.getIdentifier(roast.audioClipName, "raw", context.packageName)
            assertTrue("Unresolved clip ${roast.audioClipName}", id != 0)
        }
    }

    @Test
    fun `roast banner still shows when voice is on cooldown and respects roastNotificationsEnabled`() = runBlocking {
        var fakeNow = 2_000_000L
        val shownBanners = mutableListOf<Pair<RoastResult, Boolean>>()
        val voiceProvider = LocalMp3RoastVoiceProvider(
            context = context,
            currentHourProvider = { 14 },
            nowMsProvider = { fakeNow },
            rawResIdResolver = { 12345 },
            mediaStarter = { true }
        )
        val bannerNotifier = object : RoastBannerNotifier {
            override fun showFallbackBanner(roast: RoastResult, silent: Boolean): Boolean {
                shownBanners.add(roast to silent)
                return true
            }
        }
        val repo = SpendRepository(db, prefs, voiceProvider, bannerNotifier, nowMsProvider = { fakeNow })

        // 1st notification: voice plays -> banner shown silently
        val p1 = com.roastspend.app.domain.parser.NotificationParser.parse(
            "com.phonepe.app", null, "Paid ₹20 to Tea Stall", null, fakeNow
        )!!
        repo.ingestNotification(p1)
        assertEquals(1, shownBanners.size)
        assertTrue(shownBanners[0].second) // silent = true because voice played

        // 20s later: voice hits 60s COOLDOWN, banner passes 15s cooldown -> banner still shows!
        fakeNow += 20_000L
        val p2 = com.roastspend.app.domain.parser.NotificationParser.parse(
            "com.phonepe.app", null, "Paid ₹45 to Bakery", null, fakeNow
        )!!
        repo.ingestNotification(p2)
        assertEquals(2, shownBanners.size)
        assertFalse(shownBanners[1].second) // silent = false because voice was on cooldown

        // Disable roast notifications -> no banner shown
        prefs.updateVoiceSettings(
            voiceEnabled = true,
            quietStartHour = 23,
            quietEndHour = 7,
            roastNotificationsEnabled = false
        )
        fakeNow += 20_000L
        val p3 = com.roastspend.app.domain.parser.NotificationParser.parse(
            "com.phonepe.app", null, "Paid ₹30 to Juice", null, fakeNow
        )!!
        repo.ingestNotification(p3)
        assertEquals(2, shownBanners.size)
    }
}
