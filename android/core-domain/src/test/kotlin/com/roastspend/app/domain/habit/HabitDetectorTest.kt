package com.roastspend.app.domain.habit

import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus
import com.roastspend.app.domain.parser.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HabitDetectorTest {

    private val zone = ZoneId.of("Asia/Kolkata")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int): Long {
        return LocalDateTime.of(year, month, day, hour, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }

    private fun bucket(ms: Long): String {
        val hour = java.time.Instant.ofEpochMilli(ms).atZone(zone).hour
        return when (hour) {
            in 5..11 -> "MORNING"
            in 12..16 -> "AFTERNOON"
            in 17..21 -> "EVENING"
            else -> "LATE_NIGHT"
        }
    }

    private fun tx(
        id: String,
        day: Int,
        hour: Int = 18,
        amountPaise: Long = 2000L,
        label: String = "Tea",
        category: String = "TEA_SNACKS",
        status: TransactionStatus = TransactionStatus.NORMAL,
        deleted: Boolean = false
    ) = TransactionRecord(
        clientTxId = id,
        userId = "u1",
        amountPaise = amountPaise,
        merchantRaw = label,
        label = label,
        category = category,
        source = TransactionSource.NOTIFICATION,
        transactionStatus = status,
        transactionType = TransactionType.DEBIT,
        spentAtMs = epochMs(2026, 12, day, hour),
        deleted = deleted
    )

    @Test
    fun `detects habit when 3 distinct days in 14 days match bucket label and amount tolerance`() {
        val d1 = tx("1", day = 10, amountPaise = 2000L)
        val d2 = tx("2", day = 12, amountPaise = 2200L)
        val d3 = tx("3", day = 15, amountPaise = 2000L, label = "  tea ")

        val habit = HabitDetector.detectForTransaction(
            latest = d3,
            history = listOf(d1, d2, d3),
            timeBucketOf = ::bucket,
            zoneId = zone
        )

        assertNotNull(habit)
        assertEquals(3, habit!!.distinctDaysCount)
        assertEquals(1.5f, habit.frequencyPerWeek, 0.01f)
        assertEquals(2000L, habit.medianAmountPaise)
        assertEquals("EVENING", habit.timeBucket)
    }

    @Test
    fun `does not detect habit when 3 transactions occur on fewer than 3 distinct days`() {
        val t1 = tx("1", day = 15, hour = 17)
        val t2 = tx("2", day = 15, hour = 19)
        val t3 = tx("3", day = 16, hour = 18)

        val habit = HabitDetector.detectForTransaction(
            latest = t3,
            history = listOf(t1, t2, t3),
            timeBucketOf = ::bucket,
            zoneId = zone
        )

        assertNull(habit)
    }

    @Test
    fun `excludes refunds reversals deleted rows and out-of-window entries`() {
        val old = tx("old", day = 1, amountPaise = 2000L) // > 14 days before Dec 18
        val refund = tx("ref", day = 12, status = TransactionStatus.REFUND)
        val reversed = tx("rev", day = 13, status = TransactionStatus.REVERSED)
        val deleted = tx("del", day = 14, deleted = true)
        val valid1 = tx("v1", day = 16)
        val valid2 = tx("v2", day = 18)

        val habit = HabitDetector.detectForTransaction(
            latest = valid2,
            history = listOf(old, refund, reversed, deleted, valid1, valid2),
            timeBucketOf = ::bucket,
            zoneId = zone
        )

        assertNull(habit)
    }

    @Test
    fun `rejects habit when latest amount exceeds 35 percent median tolerance`() {
        val d1 = tx("1", day = 10, amountPaise = 2000L)
        val d2 = tx("2", day = 12, amountPaise = 2000L)
        val d3 = tx("3", day = 15, amountPaise = 5000L) // +150% above median 2000

        val habit = HabitDetector.detectForTransaction(
            latest = d3,
            history = listOf(d1, d2, d3),
            timeBucketOf = ::bucket,
            zoneId = zone
        )

        assertNull(habit)
    }
}
