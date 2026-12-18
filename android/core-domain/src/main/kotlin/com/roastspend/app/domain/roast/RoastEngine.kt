package com.roastspend.app.domain.roast

import com.roastspend.app.domain.habit.DetectedHabit

enum class RoastTrigger(val clipCode: String) {
    CHILL_SAVE("chill_save"),
    WATCH_OUT("watchout"),
    DANGER("danger"),
    OVERSPEND("overspend"),
    HABIT_REPEAT("habit_repeat")
}

data class RoastResult(
    val trigger: RoastTrigger,
    val message: String,
    val audioClipName: String
)

/**
 * Rule-based Telugu/Tenglish roast generator (zero LLM/API cost).
 * Audio clips are generic per (trigger, variant); specific amounts/counts live in text.
 */
object RoastEngine {

    fun evaluate(
        todaySpentPaise: Long,
        dailyLimitPaise: Long,
        detectedHabit: DetectedHabit?,
        variantIndex: Int = 1
    ): RoastResult {
        val safeLimit = dailyLimitPaise.coerceAtLeast(1L)
        val burnPct = (todaySpentPaise * 100.0) / safeLimit
        val remainingRupees = (safeLimit - todaySpentPaise) / 100L
        val overRupees = (todaySpentPaise - safeLimit) / 100L
        val variant = if (variantIndex % 2 == 0) "02" else "01"

        val trigger: RoastTrigger
        val message: String

        when {
            burnPct >= 100.0 -> {
                trigger = RoastTrigger.OVERSPEND
                message = "₹$overRupees OVER limit — bro, phone lock chesi kurchoni aalochinchu!"
            }
            detectedHabit != null -> {
                trigger = RoastTrigger.HABIT_REPEAT
                message = "${detectedHabit.label} again (${detectedHabit.distinctDaysCount} days in 2 wks) — ₹${detectedHabit.avgAmountPaise / 100} habit leak!"
            }
            burnPct >= 80.0 -> {
                trigger = RoastTrigger.DANGER
                message = "₹${remainingRupees.coerceAtLeast(0L)} left — pocket on life support bro!"
            }
            burnPct >= 51.0 -> {
                trigger = RoastTrigger.WATCH_OUT
                message = "Easy now — ₹${remainingRupees.coerceAtLeast(0L)} left, evening tea reserve tight."
            }
            else -> {
                trigger = RoastTrigger.CHILL_SAVE
                message = "Chill bro — ₹${remainingRupees.coerceAtLeast(0L)} left, safe for evening tea."
            }
        }

        val clipName = "roast_te_normal_${trigger.clipCode}_$variant"
        return RoastResult(
            trigger = trigger,
            message = message,
            audioClipName = clipName
        )
    }
}
