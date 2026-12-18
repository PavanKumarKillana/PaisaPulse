package com.roastspend.app.ui.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.data.repository.RoomTransactionStore
import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.habit.DetectedHabit
import com.roastspend.app.domain.habit.HabitDetector
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus

data class CategorySpend(
    val category: String,
    val totalPaise: Long
)

data class InsightsSummary(
    val topCategories: List<CategorySpend>,
    val habits: List<DetectedHabit>,
    val recommendation: String
)

object InsightsCalculator {

    fun compute(transactions: List<TransactionEntity>): InsightsSummary {
        val active = transactions.filter { !it.deleted && it.transactionStatus == "NORMAL" }

        val topCategories = active
            .groupBy { it.category }
            .map { (cat, rows) -> CategorySpend(cat, rows.sumOf { it.amountPaise }) }
            .sortedByDescending { it.totalPaise }
            .take(3)

        val records = active.map { e ->
            TransactionRecord(
                clientTxId = e.clientTxId,
                userId = e.userId,
                amountPaise = e.amountPaise,
                merchantRaw = e.merchantRaw,
                label = e.label,
                category = e.category,
                source = runCatching { TransactionSource.valueOf(e.source) }.getOrDefault(TransactionSource.NOTIFICATION),
                transactionStatus = runCatching { TransactionStatus.valueOf(e.transactionStatus) }.getOrDefault(TransactionStatus.NORMAL),
                utr = e.utr,
                spentAtMs = e.spentAtMs,
                updatedAtMs = e.updatedAtMs,
                syncedAtMs = e.syncedAtMs,
                deleted = e.deleted
            )
        }

        val habits = records
            .groupBy {
                Triple(
                    RoomTransactionStore.classifyTimeBucket(it.spentAtMs),
                    HabitDetector.normalizeLabel(it.label),
                    it.category
                )
            }
            .values
            .mapNotNull { group ->
                val latest = group.maxByOrNull { it.spentAtMs } ?: return@mapNotNull null
                HabitDetector.detectForTransaction(
                    latest = latest,
                    history = records,
                    timeBucketOf = RoomTransactionStore::classifyTimeBucket
                )
            }
            .sortedByDescending { it.avgAmountPaise * it.frequencyPerWeek }

        val recommendation = when {
            habits.isNotEmpty() -> {
                val top = habits.first()
                val monthlySavingsRupees = ((top.avgAmountPaise * top.frequencyPerWeek * 4f) / 2f / 100f).toLong()
                "Cut '${top.label}' (${top.timeBucket.lowercase()}) in half to save ~₹$monthlySavingsRupees/month."
            }
            topCategories.isNotEmpty() -> {
                val top = topCategories.first()
                val cutRupees = (top.totalPaise / 5L) / 100L
                "Trimming ${top.category.replace("_", " ")} by 20% saves ~₹$cutRupees this month."
            }
            else -> "Log a few days of UPI spends to unlock habit leaks and savings tips."
        }

        return InsightsSummary(topCategories, habits, recommendation)
    }
}

@Composable
fun InsightsScreen(recentTransactions: List<TransactionEntity>) {
    val summary = InsightsCalculator.compute(recentTransactions)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Money Leaks & Habits", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cut-Down Tip", style = MaterialTheme.typography.titleSmall)
                    Text(summary.recommendation, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        item {
            Text("Top 3 Categories (Last 30 Days)", style = MaterialTheme.typography.titleMedium)
        }

        if (summary.topCategories.isEmpty()) {
            item { Text("No category data yet.", style = MaterialTheme.typography.bodySmall) }
        } else {
            items(summary.topCategories) { cat ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(cat.category.replace("_", " "), style = MaterialTheme.typography.titleSmall)
                        Text("₹${cat.totalPaise / 100L}", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        item {
            Text("Detected Recurring Habits (14 Days)", style = MaterialTheme.typography.titleMedium)
        }

        if (summary.habits.isEmpty()) {
            item {
                Text("No habits detected yet (requires ≥3 distinct days in 14 days).", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            items(summary.habits) { habit ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("${habit.label} (${habit.timeBucket})", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "~₹${habit.avgAmountPaise / 100L} avg • ${habit.distinctDaysCount} days in 2 wks",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
