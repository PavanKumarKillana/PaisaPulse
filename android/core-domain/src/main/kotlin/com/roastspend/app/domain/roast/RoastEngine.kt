package com.roastspend.app.domain.roast

import com.roastspend.app.domain.habit.DetectedHabit

enum class RoastTrigger(val clipCode: String) {
    CHILL_SAVE("chill_save"),
    WATCH_OUT("watch_out"),
    DANGER("danger"),
    OVERSPEND("overspend"),
    HABIT_REPEAT("habit_repeat")
}

enum class VoiceMode {
    FRUSTRATED,
    NORMAL
}

enum class RoastPersonality(val displayName: String, val subtitle: String) {
    DRAMATIC_TELUGU("Dramatic Telugu", "Expressive, relatable Tenglish reactions"),
    SARCASTIC_BUDDY("Sarcastic Buddy", "Witty teasing on everyday spends"),
    STRICT_COACH("Strict Coach", "Direct, no-nonsense budget discipline")
}

enum class RoastIntensity {
    LIGHT,
    MEDIUM,
    SPICY
}

data class RoastResult(
    val trigger: RoastTrigger,
    val message: String,
    val audioClipName: String,
    val intensity: RoastIntensity = RoastIntensity.LIGHT
)

/**
 * Rule-based contextual roast generator (zero LLM/API cost).
 * Reacts from the very first small spend using personality, spend reason, and budget context,
 * while avoiding back-to-back duplicate messages or audio clips.
 */
object RoastEngine {

    private const val FRUSTRATED_CLIP_COUNT = 8

    fun evaluate(
        todaySpentPaise: Long,
        dailyLimitPaise: Long,
        detectedHabit: DetectedHabit?,
        variantIndex: Int = 1,
        voiceMode: VoiceMode = VoiceMode.FRUSTRATED,
        personality: RoastPersonality = RoastPersonality.DRAMATIC_TELUGU,
        priorConsecutiveWarnings: Int = 0,
        lastFrustratedClipName: String? = null,
        lastMessage: String? = null,
        latestTxAmountPaise: Long = 0L,
        latestTxLabel: String? = null,
        sameDaySameLabelCount: Int = 1,
        todayTxCount: Int = 1
    ): RoastResult {
        val safeLimit = dailyLimitPaise.coerceAtLeast(1L)
        val burnPct = (todaySpentPaise * 100.0) / safeLimit
        val singleTxPct = (latestTxAmountPaise * 100.0) / safeLimit
        val isBigSingleSpend = singleTxPct >= 50.0
        val isSameDayRepeat = sameDaySameLabelCount >= 2
        val isFrequentTapsToday = todayTxCount >= 3
        val remainingRupees = ((safeLimit - todaySpentPaise) / 100L).coerceAtLeast(0L)
        val overRupees = ((todaySpentPaise - safeLimit) / 100L).coerceAtLeast(0L)
        val txRupees = (latestTxAmountPaise / 100L).coerceAtLeast(1L)
        val reason = latestTxLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "that"
        val variant = if (variantIndex % 2 == 0) "02" else "01"

        val trigger: RoastTrigger
        val intensity: RoastIntensity
        val candidates: List<String>

        when {
            burnPct >= 100.0 -> {
                trigger = RoastTrigger.OVERSPEND
                intensity = RoastIntensity.SPICY
                candidates = overspendLines(personality, overRupees, reason)
            }
            detectedHabit != null -> {
                trigger = RoastTrigger.HABIT_REPEAT
                intensity = RoastIntensity.SPICY
                candidates = habitLines(personality, detectedHabit, remainingRupees)
            }
            burnPct >= 80.0 -> {
                trigger = RoastTrigger.DANGER
                intensity = RoastIntensity.SPICY
                candidates = dangerLines(personality, remainingRupees, txRupees, reason, isBigSingleSpend, singleTxPct.toInt())
            }
            burnPct >= 51.0 -> {
                trigger = RoastTrigger.WATCH_OUT
                intensity = if (isBigSingleSpend) RoastIntensity.SPICY else RoastIntensity.MEDIUM
                candidates = watchOutLines(personality, remainingRupees, txRupees, reason, isBigSingleSpend, singleTxPct.toInt())
            }
            isSameDayRepeat -> {
                trigger = RoastTrigger.CHILL_SAVE
                intensity = RoastIntensity.MEDIUM
                candidates = sameDayRepeatLines(personality, reason, sameDaySameLabelCount, txRupees, remainingRupees)
            }
            isFrequentTapsToday -> {
                trigger = RoastTrigger.CHILL_SAVE
                intensity = RoastIntensity.MEDIUM
                candidates = frequentTapLines(personality, todayTxCount, txRupees, reason, remainingRupees)
            }
            else -> {
                trigger = RoastTrigger.CHILL_SAVE
                intensity = RoastIntensity.LIGHT
                candidates = smallSpendLines(personality, remainingRupees, txRupees, reason)
            }
        }

        val message = pickNonRepeatingMessage(candidates, variantIndex, lastMessage)

        val totalWarningsIncludingCurrent = if (trigger == RoastTrigger.CHILL_SAVE) {
            0
        } else {
            priorConsecutiveWarnings.coerceAtLeast(0) + 1
        }

        val isRepeatedSmallSpend = trigger == RoastTrigger.CHILL_SAVE && variantIndex >= 2
        val useFrustratedBank = voiceMode == VoiceMode.FRUSTRATED && (
            trigger == RoastTrigger.OVERSPEND ||
                trigger == RoastTrigger.HABIT_REPEAT ||
                isBigSingleSpend ||
                totalWarningsIncludingCurrent >= 2 ||
                isSameDayRepeat ||
                todayTxCount >= 6 ||
                (isRepeatedSmallSpend && latestTxAmountPaise >= 5_000L)
            )

        val clipName = if (useFrustratedBank) {
            pickFrustratedClip(variantIndex, lastFrustratedClipName)
        } else {
            "roast_te_normal_${trigger.clipCode}_$variant"
        }

        return RoastResult(
            trigger = trigger,
            message = message,
            audioClipName = clipName,
            intensity = intensity
        )
    }

    private fun pickNonRepeatingMessage(
        candidates: List<String>,
        variantIndex: Int,
        lastMessage: String?
    ): String {
        val idx = Math.floorMod(variantIndex - 1, candidates.size)
        val first = candidates[idx]
        if (first != lastMessage || candidates.size == 1) return first
        return candidates[(idx + 1) % candidates.size]
    }

    private fun pickFrustratedClip(variantIndex: Int, lastFrustratedClipName: String?): String {
        val baseIndex = (Math.floorMod(variantIndex - 1, FRUSTRATED_CLIP_COUNT)) + 1
        val candidate = "roast_te_frustrated_%02d".format(baseIndex)
        if (candidate != lastFrustratedClipName) return candidate
        val nextIndex = (baseIndex % FRUSTRATED_CLIP_COUNT) + 1
        return "roast_te_frustrated_%02d".format(nextIndex)
    }

    private fun smallSpendLines(
        personality: RoastPersonality,
        remainingRupees: Long,
        txRupees: Long,
        reason: String
    ): List<String> = when (personality) {
        RoastPersonality.DRAMATIC_TELUGU -> listOf(
            "₹$txRupees on $reason already? Okay okay, ₹$remainingRupees left today.",
            "Again $reason for ₹$txRupees? Pocket watching you closely — ₹$remainingRupees left.",
            "₹$txRupees gone for $reason. Small leaks sink big ships bro — ₹$remainingRupees left.",
            "Logged ₹$txRupees ($reason). Pace yourself, ₹$remainingRupees still safe."
        )
        RoastPersonality.SARCASTIC_BUDDY -> listOf(
            "₹$txRupees on $reason — living large today? ₹$remainingRupees left.",
            "$reason got ₹$txRupees richer. Your wallet has ₹$remainingRupees left.",
            "Another ₹$txRupees for $reason. At least ₹$remainingRupees is still breathing."
        )
        RoastPersonality.STRICT_COACH -> listOf(
            "Tracked ₹$txRupees ($reason). Keep ₹$remainingRupees intact.",
            "₹$txRupees spent on $reason. Remaining today: ₹$remainingRupees.",
            "₹$txRupees logged for $reason — stay disciplined with ₹$remainingRupees left."
        )
    }

    private fun sameDayRepeatLines(
        personality: RoastPersonality,
        reason: String,
        countToday: Int,
        txRupees: Long,
        remainingRupees: Long
    ): List<String> = when (personality) {
        RoastPersonality.DRAMATIC_TELUGU -> listOf(
            "Ayyo, ${countToday}x $reason today?! ₹$txRupees again — ₹$remainingRupees left.",
            "Same $reason ${countToday} times in one day bro? ₹$remainingRupees left!"
        )
        RoastPersonality.SARCASTIC_BUDDY -> listOf(
            "$reason again (#$countToday today)? Loyal customer award loading. ₹$remainingRupees left.",
            "Round $countToday of $reason (₹$txRupees). Your wallet is taking notes — ₹$remainingRupees left."
        )
        RoastPersonality.STRICT_COACH -> listOf(
            "Repeat spend today: $reason (${countToday}x, ₹$txRupees). ₹$remainingRupees remaining.",
            "Avoid back-to-back $reason spends (${countToday}x today). ₹$remainingRupees left."
        )
    }

    private fun frequentTapLines(
        personality: RoastPersonality,
        txCount: Int,
        txRupees: Long,
        reason: String,
        remainingRupees: Long
    ): List<String> = when (personality) {
        RoastPersonality.DRAMATIC_TELUGU -> listOf(
            "Transaction #$txCount today (₹$txRupees on $reason)! UPI app ni konchem rest ivvu bro — ₹$remainingRupees left.",
            "${txCount}th spend today already! Small ₹$txRupees taps add up fast — ₹$remainingRupees left."
        )
        RoastPersonality.SARCASTIC_BUDDY -> listOf(
            "Spend #$txCount today (₹$txRupees for $reason). Speed-running today's budget? ₹$remainingRupees left.",
            "$txCount transactions today — your UPI PIN deserves overtime pay. ₹$remainingRupees left."
        )
        RoastPersonality.STRICT_COACH -> listOf(
            "High frequency: $txCount transactions today (₹$txRupees on $reason). ₹$remainingRupees left.",
            "Transaction #$txCount logged. Consolidate small spends — ₹$remainingRupees remaining."
        )
    }

    private fun watchOutLines(
        personality: RoastPersonality,
        remainingRupees: Long,
        txRupees: Long,
        reason: String,
        isBigSingleSpend: Boolean,
        singleTxPct: Int
    ): List<String> {
        if (isBigSingleSpend) {
            return listOf(
                "₹$txRupees on $reason — $singleTxPct% of today's budget in one shot! ₹$remainingRupees left.",
                "Whoa, ₹$txRupees just for $reason? Half the day's budget gone! ₹$remainingRupees left."
            )
        }
        return when (personality) {
            RoastPersonality.DRAMATIC_TELUGU -> listOf(
                "Half budget gone already! ₹$txRupees on $reason — only ₹$remainingRupees left.",
                "Easy bro, ₹$txRupees for $reason pushed you past 50%. ₹$remainingRupees left."
            )
            RoastPersonality.SARCASTIC_BUDDY -> listOf(
                "₹$txRupees on $reason and half your daily budget vanished. ₹$remainingRupees left.",
                "Speeding through today's budget with $reason — ₹$remainingRupees remaining."
            )
            RoastPersonality.STRICT_COACH -> listOf(
                "Past 50% limit after ₹$txRupees on $reason. ₹$remainingRupees remaining.",
                "Slow down: ₹$remainingRupees left for the rest of the day."
            )
        }
    }

    private fun dangerLines(
        personality: RoastPersonality,
        remainingRupees: Long,
        txRupees: Long,
        reason: String,
        isBigSingleSpend: Boolean,
        singleTxPct: Int
    ): List<String> {
        if (isBigSingleSpend) {
            return listOf(
                "₹$txRupees on $reason ($singleTxPct% of budget)! Only ₹$remainingRupees left!",
                "Big hit: ₹$txRupees for $reason — budget on life support with ₹$remainingRupees left."
            )
        }
        return when (personality) {
            RoastPersonality.DRAMATIC_TELUGU -> listOf(
                "Ayyo! ₹$txRupees on $reason — only ₹$remainingRupees left, lock the UPI app!",
                "Danger zone! ₹$remainingRupees left after ₹$txRupees on $reason."
            )
            RoastPersonality.SARCASTIC_BUDDY -> listOf(
                "₹$remainingRupees left. Maybe give your UPI PIN a break after $reason?",
                "Wallet on 1% battery after ₹$txRupees on $reason — ₹$remainingRupees left."
            )
            RoastPersonality.STRICT_COACH -> listOf(
                "Critical: 80%+ spent. Only ₹$remainingRupees left after $reason.",
                "Budget alert: ₹$remainingRupees remaining. Pause non-essential spends."
            )
        }
    }

    private fun overspendLines(
        personality: RoastPersonality,
        overRupees: Long,
        reason: String
    ): List<String> = when (personality) {
        RoastPersonality.DRAMATIC_TELUGU -> listOf(
            "₹$overRupees OVER limit on $reason! Bro, put the phone down right now!",
            "Budget crossed by ₹$overRupees ($reason) — tomorrow's wallet is crying!"
        )
        RoastPersonality.SARCASTIC_BUDDY -> listOf(
            "₹$overRupees over budget thanks to $reason. Bold financial strategy.",
            "Daily limit officially broken by ₹$overRupees ($reason). Time to hide the QR scanner."
        )
        RoastPersonality.STRICT_COACH -> listOf(
            "₹$overRupees over your daily limit ($reason). Stop spending for today.",
            "Limit exceeded by ₹$overRupees after $reason. Review today's transactions."
        )
    }

    private fun habitLines(
        personality: RoastPersonality,
        habit: DetectedHabit,
        remainingRupees: Long
    ): List<String> = when (personality) {
        RoastPersonality.DRAMATIC_TELUGU -> listOf(
            "${habit.label} again? ${habit.distinctDaysCount} days in 2 weeks (~₹${habit.avgAmountPaise / 100} each)! ₹$remainingRupees left.",
            "Same ${habit.label} habit (${habit.distinctDaysCount}x in 14d)! Daily leak alert — ₹$remainingRupees left."
        )
        RoastPersonality.SARCASTIC_BUDDY -> listOf(
            "Your ${habit.label} subscription strikes again (${habit.distinctDaysCount} days in 2 wks). ₹$remainingRupees left.",
            "Another ${habit.label} (~₹${habit.avgAmountPaise / 100}) — at this point they should give you shares."
        )
        RoastPersonality.STRICT_COACH -> listOf(
            "Recurring habit: ${habit.label} (${habit.distinctDaysCount} days in 14d, avg ₹${habit.avgAmountPaise / 100}).",
            "Habit alert on ${habit.label}. Cutting this saves ~₹${(habit.avgAmountPaise * habit.distinctDaysCount) / 100} every 2 weeks."
        )
    }
}
