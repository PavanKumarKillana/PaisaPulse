package com.roastspend.app.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.data.repository.RoomTransactionStore
import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.habit.DetectedHabit
import com.roastspend.app.domain.habit.HabitDetector
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus
import com.roastspend.app.ui.theme.categoryEmoji
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class CategorySpend(
    val category: String,
    val totalPaise: Long
)

data class DailyBar(
    val dayLabel: String,
    val totalPaise: Long
)

data class InsightsSummary(
    val total30DaysPaise: Long,
    val dailyBars: List<DailyBar>,
    val topCategories: List<CategorySpend>,
    val habits: List<DetectedHabit>,
    val recommendation: String,
    val extraSuggestions: List<String>
)

object InsightsCalculator {

    fun compute(
        transactions: List<TransactionEntity>,
        dailyLimitPaise: Long = 50_000L,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId)
    ): InsightsSummary {
        val active = transactions.filter { !it.deleted && it.transactionStatus == "NORMAL" }
        val total30DaysPaise = active.sumOf { it.amountPaise }

        val byDate = active.groupBy {
            Instant.ofEpochMilli(it.spentAtMs).atZone(zoneId).toLocalDate()
        }
        val dailyBars = (6 downTo 0).map { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            val label = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(3)
            val total = byDate[date]?.sumOf { it.amountPaise } ?: 0L
            DailyBar(label, total)
        }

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

        val extraSuggestions = buildList {
            val overLimitDays = dailyBars.count { it.totalPaise > dailyLimitPaise }
            if (overLimitDays > 0) {
                add("You exceeded your ₹${dailyLimitPaise / 100L} daily limit on $overLimitDays of the last 7 days.")
            }
            val lateNightCount = active.count { it.timeBucket == "LATE_NIGHT" }
            if (lateNightCount >= 2) {
                add("$lateNightCount late-night spends detected. Late-night orders tend to be impulse buys.")
            }
            if (topCategories.size >= 2) {
                val second = topCategories[1]
                add("${second.category.replace("_", " ")} is your #2 spend at ₹${second.totalPaise / 100L}. Setting a weekly cap helps.")
            }
        }

        return InsightsSummary(
            total30DaysPaise = total30DaysPaise,
            dailyBars = dailyBars,
            topCategories = topCategories,
            habits = habits,
            recommendation = recommendation,
            extraSuggestions = extraSuggestions
        )
    }
}

@Composable
fun InsightsScreen(
    recentTransactions: List<TransactionEntity>,
    prefs: UserPrefs
) {
    val summary = InsightsCalculator.compute(recentTransactions, prefs.dailyLimitPaise)
    val maxCatPaise = summary.topCategories.maxOfOrNull { it.totalPaise }?.coerceAtLeast(1L) ?: 1L
    val maxBarPaise = maxOf(
        summary.dailyBars.maxOfOrNull { it.totalPaise } ?: 0L,
        prefs.dailyLimitPaise
    ).coerceAtLeast(1L)
    val monthlyLimit = prefs.monthlyLimitPaise.coerceAtLeast(1L)
    val monthlyPct = ((summary.total30DaysPaise * 100f) / monthlyLimit).toInt().coerceIn(0, 100)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Spending Insights", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text(
                    "30-day breakdown, daily trend, and where to cut down",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            val todayTotal = summary.dailyBars.lastOrNull()?.totalPaise ?: 0L
            val weekTotal = summary.dailyBars.sumOf { it.totalPaise }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Today", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("₹${todayTotal / 100L}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Last 7 Days", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("₹${weekTotal / 100L}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("30-Day Spend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "₹${summary.total30DaysPaise / 100L} / ₹${monthlyLimit / 100L}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { monthlyPct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                    )
                    Text(
                        "$monthlyPct% of your monthly budget used",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            val todayTotal = summary.dailyBars.lastOrNull()?.totalPaise ?: 0L
            val weekTotal = summary.dailyBars.sumOf { it.totalPaise }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Today", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("₹${todayTotal / 100L}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Card(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Last 7 Days", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("₹${weekTotal / 100L}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Last 7 Days", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Daily limit: ₹${prefs.dailyLimitPaise / 100L}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        summary.dailyBars.forEach { bar ->
                            val ratio = (bar.totalPaise.toFloat() / maxBarPaise.toFloat()).coerceIn(0f, 1f)
                            val overLimit = bar.totalPaise > prefs.dailyLimitPaise
                            val barColor = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (bar.totalPaise > 0) "₹${bar.totalPaise / 100L}" else "",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(18.dp)
                                        .height((ratio * 82f).dp.coerceAtLeast(4.dp))
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(barColor)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = bar.dayLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Where to Cut Down",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(summary.recommendation, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    summary.extraSuggestions.forEach { tip ->
                        Text("• $tip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Text("Top Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (summary.topCategories.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(
                        "No category data yet. Log a spend on Home to see your breakdown.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(summary.topCategories) { cat ->
                val sharePct = if (summary.total30DaysPaise > 0L) {
                    ((cat.totalPaise * 100L) / summary.total30DaysPaise).toInt()
                } else 0
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${categoryEmoji(cat.category)} ${cat.category.replace("_", " ")} ($sharePct%)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("₹${cat.totalPaise / 100L}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        LinearProgressIndicator(
                            progress = { (cat.totalPaise.toFloat() / maxCatPaise.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }
            }
        }

        item {
            Text("Recurring Habits (14 Days)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (summary.habits.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(
                        "No recurring habits detected yet (needs ≥3 distinct days in 14 days).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(summary.habits) { habit ->
                val monthlyProj = ((habit.avgAmountPaise * habit.frequencyPerWeek * 4f) / 100f).toLong()
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${categoryEmoji(habit.category)} ${habit.label}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${habit.timeBucket} • ~₹${habit.avgAmountPaise / 100L} avg • ~₹$monthlyProj/mo",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "${habit.distinctDaysCount} days / 2w",
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
