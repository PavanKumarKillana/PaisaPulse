package com.roastspend.app.domain.roast

import com.roastspend.app.domain.habit.DetectedHabit
import org.junit.Assert.assertEquals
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
    fun `returns CHILL_SAVE at 50 percent burn`() {
        val res = RoastEngine.evaluate(todaySpentPaise = 25000L, dailyLimitPaise = 50000L, detectedHabit = null, variantIndex = 1)
        assertEquals(RoastTrigger.CHILL_SAVE, res.trigger)
        assertEquals("roast_te_normal_chill_save_01", res.audioClipName)
        assertTrue(res.message.contains("₹250 left"))
    }

    @Test
    fun `returns WATCH_OUT at 51 to 79 percent burn`() {
        val res = RoastEngine.evaluate(todaySpentPaise = 25500L, dailyLimitPaise = 50000L, detectedHabit = null, variantIndex = 2)
        assertEquals(RoastTrigger.WATCH_OUT, res.trigger)
        assertEquals("roast_te_normal_watchout_02", res.audioClipName)
    }

    @Test
    fun `returns DANGER at 80 to 99 percent burn`() {
        val res = RoastEngine.evaluate(todaySpentPaise = 40000L, dailyLimitPaise = 50000L, detectedHabit = null, variantIndex = 1)
        assertEquals(RoastTrigger.DANGER, res.trigger)
        assertEquals("roast_te_normal_danger_01", res.audioClipName)
    }

    @Test
    fun `returns HABIT_REPEAT when habit detected and under 100 percent`() {
        val res = RoastEngine.evaluate(todaySpentPaise = 10000L, dailyLimitPaise = 50000L, detectedHabit = sampleHabit, variantIndex = 2)
        assertEquals(RoastTrigger.HABIT_REPEAT, res.trigger)
        assertEquals("roast_te_normal_habit_repeat_02", res.audioClipName)
        assertTrue(res.message.contains("Tea"))
    }

    @Test
    fun `OVERSPEND takes priority over habit when at or above 100 percent`() {
        val res = RoastEngine.evaluate(todaySpentPaise = 55000L, dailyLimitPaise = 50000L, detectedHabit = sampleHabit, variantIndex = 1)
        assertEquals(RoastTrigger.OVERSPEND, res.trigger)
        assertEquals("roast_te_normal_overspend_01", res.audioClipName)
        assertTrue(res.message.contains("₹50 OVER"))
    }
}
