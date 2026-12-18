package com.roastspend.app.widget

import com.roastspend.app.data.local.PresetChip

enum class WidgetMood(
    val badgeText: String,
    val bgHex: Long,
    val accentHex: Long
) {
    CHILL("CHILL", 0xFF064E3B, 0xFF10B981),
    WATCH_OUT("WATCH OUT", 0xFF78350F, 0xFFF59E0B),
    DANGER("DANGER", 0xFF7C2D12, 0xFFF97316),
    BUSTED("BUSTED", 0xFF7F1D1D, 0xFFEF4444)
}

data class WidgetUiState(
    val mood: WidgetMood,
    val burnPct: Int,
    val remainingText: String,
    val spentSubtext: String,
    val roastLine: String,
    val presets: List<PresetChip>
)

object WidgetStateCalculator {

    fun compute(
        todaySpentPaise: Long,
        dailyLimitPaise: Long,
        latestRoastMessage: String?,
        presets: List<PresetChip>
    ): WidgetUiState {
        val safeLimit = dailyLimitPaise.coerceAtLeast(1L)
        val burnPct = ((todaySpentPaise * 100.0) / safeLimit).toInt().coerceAtLeast(0)
        val remainingPaise = safeLimit - todaySpentPaise
        val spentRupees = todaySpentPaise / 100L

        val mood = when {
            burnPct >= 100 -> WidgetMood.BUSTED
            burnPct >= 80 -> WidgetMood.DANGER
            burnPct >= 51 -> WidgetMood.WATCH_OUT
            else -> WidgetMood.CHILL
        }

        val remainingText = if (remainingPaise >= 0L) {
            "₹${remainingPaise / 100L} LEFT"
        } else {
            "₹${(-remainingPaise) / 100L} OVER"
        }

        val defaultRoast = when (mood) {
            WidgetMood.CHILL -> "Chill bro — safe for evening tea."
            WidgetMood.WATCH_OUT -> "Easy now — evening tea reserve tight."
            WidgetMood.DANGER -> "Pocket on life support bro!"
            WidgetMood.BUSTED -> "Stop tapping Pay today!"
        }

        return WidgetUiState(
            mood = mood,
            burnPct = burnPct.coerceIn(0, 100),
            remainingText = remainingText,
            spentSubtext = "Spent ₹$spentRupees / ₹${safeLimit / 100L}",
            roastLine = latestRoastMessage?.takeIf { it.isNotBlank() } ?: defaultRoast,
            presets = presets.take(3)
        )
    }
}
