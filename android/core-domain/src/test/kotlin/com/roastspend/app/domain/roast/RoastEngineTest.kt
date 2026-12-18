package com.roastspend.app.domain.roast

import com.roastspend.app.domain.habit.DetectedHabit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoastEngineTest {

    private val sampleHabit = DetectedHabit(
        label = "Tea",
        category = "TEA_SNACKS",
        timeBucket = "EVENING",
        avgAmountPaise = 2000L,
        medianAmountPaise = 2000L,
        distinctDaysCount = 4,
        frequencyPerWeek = 2.0f
    )

    @Test
    fun `CHILL_SAVE never uses frustrated audio even in FRUSTRATED mode`() {
        val res = RoastEngine.evaluate(
            todaySpentPaise = 25000L,
            dailyLimitPaise = 50000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 5
        )
        assertEquals(RoastTrigger.CHILL_SAVE, res.trigger)
        assertEquals("roast_te_normal_chill_save_01", res.audioClipName)
    }

    @Test
    fun `first WATCH_OUT or DANGER after CHILL_SAVE uses normal clip with watch_out underscore`() {
        val watchOut = RoastEngine.evaluate(
            todaySpentPaise = 25500L,
            dailyLimitPaise = 50000L,
            detectedHabit = null,
            variantIndex = 2,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 0
        )
        assertEquals(RoastTrigger.WATCH_OUT, watchOut.trigger)
        assertEquals("roast_te_normal_watch_out_02", watchOut.audioClipName)

        val danger = RoastEngine.evaluate(
            todaySpentPaise = 40000L,
            dailyLimitPaise = 50000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 0
        )
        assertEquals(RoastTrigger.DANGER, danger.trigger)
        assertEquals("roast_te_normal_danger_01", danger.audioClipName)
    }

    @Test
    fun `second warning in FRUSTRATED mode switches to frustrated bank and avoids back-to-back repeats`() {
        val secondWarning = RoastEngine.evaluate(
            todaySpentPaise = 30000L,
            dailyLimitPaise = 50000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 1
        )
        assertEquals(RoastTrigger.WATCH_OUT, secondWarning.trigger)
        assertEquals("roast_te_frustrated_01", secondWarning.audioClipName)

        val thirdWarningSameIndex = RoastEngine.evaluate(
            todaySpentPaise = 40000L,
            dailyLimitPaise = 50000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 2,
            lastFrustratedClipName = secondWarning.audioClipName
        )
        assertEquals(RoastTrigger.DANGER, thirdWarningSameIndex.trigger)
        assertNotEquals(secondWarning.audioClipName, thirdWarningSameIndex.audioClipName)
        assertEquals("roast_te_frustrated_02", thirdWarningSameIndex.audioClipName)
    }

    @Test
    fun `NORMAL mode always uses normal trigger-specific clips even on overspend or habit`() {
        val habit = RoastEngine.evaluate(
            todaySpentPaise = 10000L,
            dailyLimitPaise = 50000L,
            detectedHabit = sampleHabit,
            variantIndex = 2,
            voiceMode = VoiceMode.NORMAL,
            priorConsecutiveWarnings = 3
        )
        assertEquals(RoastTrigger.HABIT_REPEAT, habit.trigger)
        assertEquals("roast_te_normal_habit_repeat_02", habit.audioClipName)

        val overspend = RoastEngine.evaluate(
            todaySpentPaise = 55000L,
            dailyLimitPaise = 50000L,
            detectedHabit = sampleHabit,
            variantIndex = 1,
            voiceMode = VoiceMode.NORMAL,
            priorConsecutiveWarnings = 3
        )
        assertEquals(RoastTrigger.OVERSPEND, overspend.trigger)
        assertEquals("roast_te_normal_overspend_01", overspend.audioClipName)
        assertTrue(overspend.message.contains("₹50 OVER"))
    }

    @Test
    fun `single payment of 50 percent or more of daily limit triggers frustrated clip and includes reason`() {
        // ₹700 out of ₹1000 daily limit = 70% in a single transaction -> WATCH_OUT + frustrated clip
        val res = RoastEngine.evaluate(
            todaySpentPaise = 70_000L,
            dailyLimitPaise = 100_000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            priorConsecutiveWarnings = 0,
            latestTxAmountPaise = 70_000L,
            latestTxLabel = "Shopping"
        )
        assertEquals(RoastTrigger.WATCH_OUT, res.trigger)
        assertEquals("roast_te_frustrated_01", res.audioClipName)
        assertTrue(res.message.contains("Shopping"))
        assertTrue(res.message.contains("70%"))
    }

    @Test
    fun `small expenses trigger personality-based roasts and never repeat lastMessage`() {
        val r1 = RoastEngine.evaluate(
            todaySpentPaise = 2_000L,
            dailyLimitPaise = 50_000L,
            detectedHabit = null,
            variantIndex = 1,
            personality = RoastPersonality.SARCASTIC_BUDDY,
            latestTxAmountPaise = 2_000L,
            latestTxLabel = "Tea"
        )
        assertEquals(RoastTrigger.CHILL_SAVE, r1.trigger)
        assertEquals(RoastIntensity.LIGHT, r1.intensity)
        assertTrue(r1.message.contains("Tea"))

        val r2SameIndex = RoastEngine.evaluate(
            todaySpentPaise = 4_000L,
            dailyLimitPaise = 50_000L,
            detectedHabit = null,
            variantIndex = 1,
            personality = RoastPersonality.SARCASTIC_BUDDY,
            lastMessage = r1.message,
            latestTxAmountPaise = 2_000L,
            latestTxLabel = "Tea"
        )
        assertNotEquals(r1.message, r2SameIndex.message)
    }

    @Test
    fun `repeated small spend of 50 rupees or more triggers frustrated voice in FRUSTRATED mode`() {
        val res = RoastEngine.evaluate(
            todaySpentPaise = 10_000L,
            dailyLimitPaise = 50_000L,
            detectedHabit = null,
            variantIndex = 2,
            voiceMode = VoiceMode.FRUSTRATED,
            latestTxAmountPaise = 5_000L,
            latestTxLabel = "Snacks"
        )
        assertEquals(RoastTrigger.CHILL_SAVE, res.trigger)
        assertTrue(res.audioClipName.startsWith("roast_te_frustrated_"))
    }

    @Test
    fun `same-day repeat and frequent small taps escalate intensity and trigger frustrated voice`() {
        val repeatTea = RoastEngine.evaluate(
            todaySpentPaise = 4_000L,
            dailyLimitPaise = 50_000L,
            detectedHabit = null,
            variantIndex = 1,
            voiceMode = VoiceMode.FRUSTRATED,
            personality = RoastPersonality.DRAMATIC_TELUGU,
            latestTxAmountPaise = 2_000L,
            latestTxLabel = "Tea",
            sameDaySameLabelCount = 2,
            todayTxCount = 2
        )
        assertEquals(RoastIntensity.MEDIUM, repeatTea.intensity)
        assertTrue(repeatTea.audioClipName.startsWith("roast_te_frustrated_"))
        assertTrue(repeatTea.message.contains("2x") || repeatTea.message.contains("2 times"))

        val frequentTap = RoastEngine.evaluate(
            todaySpentPaise = 6_000L,
            dailyLimitPaise = 50_000L,
            detectedHabit = null,
            variantIndex = 2,
            voiceMode = VoiceMode.FRUSTRATED,
            personality = RoastPersonality.STRICT_COACH,
            latestTxAmountPaise = 1_500L,
            latestTxLabel = "Snacks",
            sameDaySameLabelCount = 1,
            todayTxCount = 6
        )
        assertEquals(RoastIntensity.MEDIUM, frequentTap.intensity)
        assertTrue(frequentTap.audioClipName.startsWith("roast_te_frustrated_"))
        assertTrue(frequentTap.message.contains("6") || frequentTap.message.contains("#6"))
    }
}
