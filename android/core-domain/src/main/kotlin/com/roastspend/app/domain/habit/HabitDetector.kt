package com.roastspend.app.domain.habit

import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.parser.TransactionStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

data class DetectedHabit(
    val label: String,
    val category: String,
    val timeBucket: String,
    val avgAmountPaise: Long,
    val medianAmountPaise: Long,
    val distinctDaysCount: Int,
    val frequencyPerWeek: Float
)

/**
 * Detects recurring spending habits from a rolling 14-day window.
 *
 * Rules:
 * - Excludes deleted, REFUND, and REVERSED transactions.
 * - Groups by (timeBucket, normalizedLabel, category).
 * - Requires >= 3 occurrences on distinct calendar days within 14 days.
 * - Requires the latest transaction's amount to be within ±35% of the group's median amount.
 */
object HabitDetector {

    private const val WINDOW_MS = 14L * 24L * 60L * 60L * 1000L
    private const val MIN_DISTINCT_DAYS = 3
    private const val AMOUNT_TOLERANCE_RATIO = 0.35

    fun detectForTransaction(
        latest: TransactionRecord,
        history: List<TransactionRecord>,
        timeBucketOf: (Long) -> String,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): DetectedHabit? {
        if (latest.deleted || latest.transactionStatus != TransactionStatus.NORMAL) return null

        val windowStartMs = latest.spentAtMs - WINDOW_MS
        val latestBucket = timeBucketOf(latest.spentAtMs)
        val latestNormLabel = normalizeLabel(latest.label)
        val latestCategory = latest.category

        val allCandidates = history.filterNot { it.clientTxId == latest.clientTxId } + latest
        val matching = allCandidates.filter { tx ->
            !tx.deleted &&
                tx.transactionStatus == TransactionStatus.NORMAL &&
                tx.spentAtMs in windowStartMs..latest.spentAtMs &&
                timeBucketOf(tx.spentAtMs) == latestBucket &&
                normalizeLabel(tx.label) == latestNormLabel &&
                tx.category == latestCategory
        }

        val distinctDays = matching
            .map { Instant.ofEpochMilli(it.spentAtMs).atZone(zoneId).toLocalDate() }
            .distinct()
            .size

        if (distinctDays < MIN_DISTINCT_DAYS) return null

        val sortedAmounts = matching.map { it.amountPaise }.sorted()
        val median = sortedAmounts[sortedAmounts.size / 2]
        if (median <= 0L) return null

        val diffRatio = abs(latest.amountPaise - median).toDouble() / median.toDouble()
        if (diffRatio > AMOUNT_TOLERANCE_RATIO) return null

        val avg = matching.map { it.amountPaise }.average().toLong()
        return DetectedHabit(
            label = latest.label.trim(),
            category = latestCategory,
            timeBucket = latestBucket,
            avgAmountPaise = avg,
            medianAmountPaise = median,
            distinctDaysCount = distinctDays,
            frequencyPerWeek = distinctDays / 2.0f
        )
    }

    fun normalizeLabel(raw: String): String {
        return raw.trim().lowercase().replace(Regex("""\s+"""), " ")
    }
}
