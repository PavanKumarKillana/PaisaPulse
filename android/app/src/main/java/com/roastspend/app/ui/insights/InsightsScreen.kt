package com.roastspend.app.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.data.local.dao.TransactionDao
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
import java.text.NumberFormat
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect

data class CategorySpend(
    val category: String,
    val totalPaise: Long
)

data class DailyBar(
    val dayLabel: String,
    val totalPaise: Long,
    val date: LocalDate
)

data class CategoryChange(
    val category: String,
    val currentPaise: Long,
    val previousPaise: Long
)

data class TimeBucketSpend(
    val bucket: String,
    val displayLabel: String,
    val timeRange: String,
    val totalPaise: Long,
    val count: Int
)

data class HourSpend(val hour: Int, val totalPaise: Long, val count: Int)

private fun insightWindowTransactions(
    transactions: List<TransactionEntity>,
    today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<TransactionEntity> {
    val start = today.minusDays(29)
    return transactions.filter { tx ->
        !tx.deleted && tx.transactionStatus == "NORMAL" && tx.transactionType == "DEBIT" && tx.amountPaise > 0L &&
            Instant.ofEpochMilli(tx.spentAtMs).atZone(zoneId).toLocalDate().let { it >= start && it <= today }
    }
}

private fun timeBucketFor(spentAtMs: Long, zoneId: ZoneId): String = when (Instant.ofEpochMilli(spentAtMs).atZone(zoneId).hour) {
    in 5..11 -> "MORNING"
    in 12..16 -> "AFTERNOON"
    in 17..21 -> "EVENING"
    else -> "LATE_NIGHT"
}

data class InsightsSummary(
    val total30DaysPaise: Long,
    val dailyBars: List<DailyBar>,
    val topCategories: List<CategorySpend>,
    val timeBuckets: List<TimeBucketSpend>,
    val peakSpendingBucket: TimeBucketSpend?,
    val categoryChanges: List<CategoryChange>,
    val todayTotalPaise: Long,
    val last7DaysPaise: Long,
    val previous7DaysPaise: Long,
    val previous30DaysPaise: Long,
    val habits: List<DetectedHabit>,
    val recommendation: String,
    val extraSuggestions: List<String>
    ,val hourlySpending: List<HourSpend>
)

object InsightsCalculator {

    fun compute(
        transactions: List<TransactionEntity>,
        dailyLimitPaise: Long = 50_000L,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId)
    ): InsightsSummary {
        val currentStart = today.minusDays(29)
        val previousStart = today.minusDays(59)
        val eligible = transactions.filter { tx ->
            !tx.deleted && tx.transactionStatus == "NORMAL" && tx.transactionType == "DEBIT" && tx.amountPaise > 0L &&
                Instant.ofEpochMilli(tx.spentAtMs).atZone(zoneId).toLocalDate() >= previousStart
                    && !Instant.ofEpochMilli(tx.spentAtMs).atZone(zoneId).toLocalDate().isAfter(today)
        }
        fun localDate(tx: TransactionEntity) = Instant.ofEpochMilli(tx.spentAtMs).atZone(zoneId).toLocalDate()
        val active = eligible.filter { localDate(it) >= currentStart }
        val previous = eligible.filter { localDate(it) >= previousStart && localDate(it) < currentStart }
        val total30DaysPaise = active.sumOf { it.amountPaise }
        val previous30DaysPaise = previous.sumOf { it.amountPaise }

        val byDate = active.groupBy(::localDate)
        val dailyBars = (6 downTo 0).map { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            val label = "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(3)} ${date.dayOfMonth}"
            val total = byDate[date]?.sumOf { it.amountPaise } ?: 0L
            DailyBar(label, total, date)
        }

        val topCategories = active
            .groupBy { it.category }
            .map { (cat, rows) -> CategorySpend(cat, rows.sumOf { it.amountPaise }) }
            .sortedByDescending { it.totalPaise }
            .take(3)

        val habitHistory = active.filter { localDate(it) >= today.minusDays(13) }
        val records = habitHistory.map { e ->
            TransactionRecord(
                clientTxId = e.clientTxId,
                userId = e.userId,
                amountPaise = e.amountPaise,
                merchantRaw = e.merchantRaw,
                label = e.label,
                category = e.category,
                source = runCatching { TransactionSource.valueOf(e.source) }.getOrDefault(TransactionSource.NOTIFICATION),
                transactionStatus = runCatching { TransactionStatus.valueOf(e.transactionStatus) }.getOrDefault(TransactionStatus.NORMAL),
                transactionType = com.roastspend.app.domain.parser.TransactionType.valueOf(e.transactionType),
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

        val recommendation = topCategories.firstOrNull()?.let { top ->
            val sharePct = if (total30DaysPaise > 0L) (top.totalPaise * 100L / total30DaysPaise).toInt() else 0
            val possibleCut = top.totalPaise / 10L
            "${top.category.replace("_", " ")} is your largest category at ${formatRupees(top.totalPaise)} ($sharePct% of 30-day spending). A 10% reduction would save ${formatRupees(possibleCut)} over this period."
        } ?: "No eligible spending in the last 30 days. New debit transactions will appear here."

        val extraSuggestions = buildList {
            val overLimitDays = dailyBars.count { it.totalPaise > dailyLimitPaise }
            if (overLimitDays > 0) {
                add("You exceeded your ₹${dailyLimitPaise / 100L} daily limit on $overLimitDays of the last 7 days.")
            }
            val lateNightRows = active.filter { timeBucketFor(it.spentAtMs, zoneId) == "LATE_NIGHT" }
            if (lateNightRows.isNotEmpty()) {
                add("${formatRupees(lateNightRows.sumOf { it.amountPaise })} across ${lateNightRows.size} transactions were recorded from 10 PM to 5 AM. This describes timing only.")
            }
            if (topCategories.size >= 2) {
                val second = topCategories[1]
                add("${second.category.replace("_", " ")} is your #2 spend at ₹${second.totalPaise / 100L}. Setting a weekly cap helps.")
            }
        }

        val bucketMeta = listOf(
            Triple("MORNING", "Morning", "5 AM – 12 PM"),
            Triple("AFTERNOON", "Afternoon", "12 PM – 5 PM"),
            Triple("EVENING", "Evening", "5 PM – 10 PM"),
            Triple("LATE_NIGHT", "Night", "10 PM – 5 AM")
        )
        val timeBuckets = bucketMeta.map { (key, label, range) ->
            val rows = active.filter { timeBucketFor(it.spentAtMs, zoneId) == key }
            TimeBucketSpend(
                bucket = key,
                displayLabel = label,
                timeRange = range,
                totalPaise = rows.sumOf { it.amountPaise },
                count = rows.size
            )
        }
        val peakSpendingBucket = timeBuckets.filter { it.totalPaise > 0L }.maxByOrNull { it.totalPaise }
        val allCategories = (active.map { it.category } + previous.map { it.category }).distinct()
        val categoryChanges = allCategories.map { category ->
            CategoryChange(
                category = category,
                currentPaise = active.filter { it.category == category }.sumOf { it.amountPaise },
                previousPaise = previous.filter { it.category == category }.sumOf { it.amountPaise }
            )
        }.sortedByDescending { it.currentPaise - it.previousPaise }

        return InsightsSummary(
            total30DaysPaise = total30DaysPaise,
            dailyBars = dailyBars,
            topCategories = topCategories,
            timeBuckets = timeBuckets,
            peakSpendingBucket = peakSpendingBucket,
            categoryChanges = categoryChanges,
            todayTotalPaise = byDate[today]?.sumOf { it.amountPaise } ?: 0L,
            last7DaysPaise = dailyBars.sumOf { it.totalPaise },
            previous7DaysPaise = (7L..13L).sumOf { daysAgo ->
                byDate[today.minusDays(daysAgo)]?.sumOf { it.amountPaise } ?: 0L
            },
            previous30DaysPaise = previous30DaysPaise,
            habits = habits,
            recommendation = recommendation,
            extraSuggestions = extraSuggestions
            ,hourlySpending = (0..23).map { hour ->
                val rows = active.filter { Instant.ofEpochMilli(it.spentAtMs).atZone(zoneId).hour == hour }
                HourSpend(hour, rows.sumOf { it.amountPaise }, rows.size)
            }
        )
    }
}

fun formatRupees(paise: Long): String = NumberFormat.getCurrencyInstance(Locale("en", "IN")).format(paise / 100.0)

object InsightsAssistant {
    val QUICK_QUESTIONS = listOf(
        "Where am I spending the most?",
        "Where can I reduce spending?",
        "Which day do I spend the most?",
        "What time do I spend the most?",
        "Which category increased?",
        "Am I on track for my budget?",
        "What is my biggest habit?"
    )

    fun answer(question: String, summary: InsightsSummary, prefs: UserPrefs): String {
        val q = question.trim().lowercase()
        return when {
            q.contains("category") && (q.contains("increased") || q.contains("increase") || q.contains("compared")) -> {
                if (summary.previous30DaysPaise == 0L) "There is not enough spending in the previous 30-day period to compare categories."
                else summary.categoryChanges.filter { it.currentPaise > it.previousPaise }
                    .maxByOrNull { it.currentPaise - it.previousPaise }
                    ?.let { "${it.category.replace("_", " ")} increased by ${formatRupees(it.currentPaise - it.previousPaise)}: ${formatRupees(it.previousPaise)} in the previous 30 days and ${formatRupees(it.currentPaise)} in the current 30 days." }
                    ?: "No category increased compared with the previous 30-day period."
            }
            q.contains("day") || q.contains("weekday") -> {
                val peak = summary.dailyBars.filter { it.totalPaise > 0L }.maxByOrNull { it.totalPaise }
                peak?.let { "Your highest-spending day in the last 7 days was ${it.dayLabel}: ${formatRupees(it.totalPaise)} in eligible debit transactions." }
                    ?: "There is no eligible spending in the last 7 days to compare."
            }
            q.contains("time") || q.contains("night") || q.contains("evening") -> {
                val peak = summary.peakSpendingBucket
                if (peak == null) {
                    "There is no eligible spending in the last 30 days to compare by time of day."
                } else {
                    "Most spending was recorded in ${peak.displayLabel} (${peak.timeRange}): ${formatRupees(peak.totalPaise)} across ${peak.count} transactions. This is a time pattern, not an explanation of why you spent."
                }
            }
            q.contains("where") && (q.contains("most") || q.contains("spending")) -> {
                val top = summary.topCategories.firstOrNull()
                top?.let { "${it.category.replace("_", " ")} is highest at ${formatRupees(it.totalPaise)} of ${formatRupees(summary.total30DaysPaise)} in the last 30 days (${it.totalPaise * 100L / summary.total30DaysPaise}%); based on ${summary.dailyBars.sumOf { bar -> if (bar.totalPaise > 0L) 1 else 0 }} days with recent data and eligible debits." }
                    ?: "There is not enough eligible spending in the last 30 days to identify a top category."
            }
            q.contains("reduce") || q.contains("cut down") -> {
                if (summary.total30DaysPaise == 0L) "There is no eligible spending in the last 30 days to base a reduction suggestion on."
                else summary.recommendation
            }
            q.contains("habit") || q.contains("repeat") || q.contains("often") -> {
                val topHabit = summary.habits.firstOrNull()
                if (topHabit == null) {
                    "No recurring 14-day habit detected yet (needs ≥3 distinct days at a similar merchant/category)."
                } else {
                    val monthlyProj = ((topHabit.avgAmountPaise * topHabit.frequencyPerWeek * 4f) / 100f).toLong()
                    "Your strongest recurring pattern is ${topHabit.label} (${topHabit.timeBucket}): average ${formatRupees(topHabit.avgAmountPaise)} per visit, ${topHabit.distinctDaysCount} distinct days in 14 days. The approximate monthly projection is ${formatRupees(monthlyProj * 100L)}."
                }
            }
            q.contains("budget") || q.contains("track") || q.contains("balance") || q.contains("limit") -> {
                val monthlyLimit = prefs.monthlyLimitPaise.coerceAtLeast(1L)
                val pct = ((summary.total30DaysPaise * 100L) / monthlyLimit).toInt()
                val balNote = prefs.approxBalancePaise?.let { " Approx. balance is ~₹${it / 100L} (est.)." } ?: ""
                "You've spent ${formatRupees(summary.total30DaysPaise)} out of your ${formatRupees(monthlyLimit)} monthly budget ($pct%).$balNote"
            }
            else -> {
                "I don't understand that question yet. Ask about top spending, reducing a category, highest-spending day or time, category changes, habits, or budget."
            }
        }
    }
}

@Composable
fun InsightsScreen(recentTransactions: List<TransactionEntity>, prefs: UserPrefs, transactionDao: TransactionDao) {
    var section by remember { mutableStateOf("Daily") }
    Column(Modifier.fillMaxSize()) {
        Text("Spending", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Daily", "Timing", "Where Can I Save?").forEach { option ->
                FilterChip(selected = section == option, onClick = { section = option }, label = { Text(option, style = MaterialTheme.typography.labelMedium) })
            }
        }
        when (section) {
            "Daily" -> DailySpendingPage(transactionDao)
            "Timing" -> SpendingTimingsPage(transactionDao)
            else -> WhereCanISavePage(recentTransactions)
        }
    }
}

@Composable
fun AskPaisaPulseScreen(recentTransactions: List<TransactionEntity>, prefs: UserPrefs) {
    val summary = remember(recentTransactions, prefs.dailyLimitPaise) { InsightsCalculator.compute(recentTransactions, prefs.dailyLimitPaise) }
    AskInsightsPage(summary, prefs)
}

private data class ChartPoint(val label: String, val totalPaise: Long, val selected: Boolean = false, val onClick: () -> Unit)

@Composable
private fun AnalyticsBarChart(points: List<ChartPoint>, dense: Boolean = false) {
    val max = points.maxOfOrNull { it.totalPaise }?.coerceAtLeast(1L) ?: 1L
    if (dense) {
        Row(Modifier.horizontalScroll(rememberScrollState()).width(40.dp * points.size), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            points.forEach { ChartBar(it, max, Modifier.width(40.dp)) }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            points.forEach { ChartBar(it, max, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ChartBar(point: ChartPoint, max: Long, modifier: Modifier = Modifier) {
    val fill = if (point.selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
    Column(modifier.clickable(onClick = point.onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (point.selected && point.totalPaise > 0L) "₹${point.totalPaise / 100}" else " ", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().height(112.dp), contentAlignment = Alignment.BottomCenter) {
            if (point.totalPaise > 0L) Box(Modifier.width(20.dp).height((point.totalPaise.toFloat() / max.toFloat() * 104f).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(fill))
        }
        Text(point.label, style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, maxLines = 1, color = if (point.selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val chartColors = listOf(
    android.graphics.Color.rgb(82, 112, 232), android.graphics.Color.rgb(25, 158, 132), android.graphics.Color.rgb(240, 157, 67),
    android.graphics.Color.rgb(186, 91, 194), android.graphics.Color.rgb(226, 91, 103), android.graphics.Color.rgb(46, 154, 196),
    android.graphics.Color.rgb(130, 143, 159), android.graphics.Color.rgb(127, 173, 76)
)

@Composable
private fun SpendingDonut(categories: List<CategorySpend>, total: Long, modifier: Modifier = Modifier) {
    val segments = categories.filter { it.totalPaise > 0L }
    if (total <= 0L || segments.isEmpty()) { Box(modifier, contentAlignment = Alignment.Center) { Text("No category data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; return }
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            var start = -90f
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = size.minDimension * 0.2f)
            segments.forEachIndexed { index, segment ->
                val sweep = segment.totalPaise.toFloat() / total.toFloat() * 360f
                drawArc(androidx.compose.ui.graphics.Color(chartColors[index % chartColors.size]), start, sweep, false, style = stroke)
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(formatRupees(total), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun CategoryBreakdown(categories: List<CategorySpend>, total: Long) {
    val max = categories.maxOfOrNull { it.totalPaise }?.coerceAtLeast(1L) ?: 1L
    categories.forEachIndexed { index, category ->
        val pct = if (total > 0L) category.totalPaise * 100L / total else 0L
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("${categoryEmoji(category.category)} ${category.category.replace("_", " ")}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text("${formatRupees(category.totalPaise)} · $pct%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)) { Box(Modifier.fillMaxWidth((category.totalPaise.toFloat() / max.toFloat()).coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.Color(chartColors[index % chartColors.size]))) }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun SectionCard(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold); if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); content() }
    }
}
@Composable
private fun DailySpendingPage(transactionDao: TransactionDao) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val context = LocalContext.current
    var period by remember { mutableStateOf("7 days") }
    var anchor by remember { mutableStateOf(today) }
    var selectedDate by remember { mutableStateOf(today) }
    var transactions by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var showDetails by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    var calendarMonth by remember { mutableStateOf(today.withDayOfMonth(1)) }
    var calendarRows by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    val days = when (period) { "30 days" -> 30L; "Custom" -> 1L; else -> 7L }
    val start = if (period == "Custom") anchor else anchor.minusDays(days - 1)
    val end = anchor
    LaunchedEffect(start, end, transactionDao) { transactions = transactionDao.getDebitTransactionsBetween(start.atStartOfDay(zone).toInstant().toEpochMilli(), end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
    LaunchedEffect(calendarMonth, transactionDao) { calendarRows = transactionDao.getDebitTransactionsBetween(calendarMonth.atStartOfDay(zone).toInstant().toEpochMilli(), calendarMonth.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
    val valid = transactions.filter { !it.deleted && it.transactionStatus == "NORMAL" && it.transactionType == "DEBIT" && it.amountPaise > 0L }
    val byDate = valid.groupBy { Instant.ofEpochMilli(it.spentAtMs).atZone(zone).toLocalDate() }
    val total = valid.sumOf { it.amountPaise }
    val selectedRows = byDate[selectedDate].orEmpty().sortedByDescending { it.spentAtMs }
    val chartPoints = (0 until days.toInt()).map { offset ->
        val date = start.plusDays(offset.toLong())
        val label = if (period == "30 days") "${date.dayOfMonth}/${date.monthValue}" else date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(2)
        ChartPoint(label, byDate[date].orEmpty().sumOf { it.amountPaise }, date == selectedDate) { selectedDate = date; showDetails = true }
    }
    val categories = valid.groupBy { it.category }.map { (category, rows) -> CategorySpend(category, rows.sumOf { it.amountPaise }) }.sortedByDescending { it.totalPaise }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Daily Spending", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("7 days", "30 days", "Custom").forEach { option -> FilterChip(selected = period == option, onClick = {
                if (option == "Custom") android.app.DatePickerDialog(context, { _, y, m, d -> val chosen = LocalDate.of(y, m + 1, d).coerceAtMost(today); period = "Custom"; anchor = chosen; selectedDate = chosen; showDetails = false }, anchor.year, anchor.monthValue - 1, anchor.dayOfMonth).show()
                else { period = option; anchor = today; selectedDate = today; showDetails = false }
            }, label = { Text(if (option == "Custom" && period == "Custom") anchor.toString() else option) }) }
        } }
        item {
            SectionCard("Period summary", "$start – $end") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("Total spending", formatRupees(total), period, Modifier.weight(1f)); MetricCard("Daily average", formatRupees(if (days > 0) total / days else 0L), "per day", Modifier.weight(1f)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { anchor = anchor.minusDays(days); selectedDate = anchor; showDetails = false }) { Text("‹ Previous") }
                    TextButton(onClick = { if (anchor.isBefore(today)) { anchor = minOf(today, anchor.plusDays(days)); selectedDate = anchor; showDetails = false } }, enabled = anchor.isBefore(today)) { Text("Next ›") }
                }
            }
        }
        item { SectionCard("Daily spending", if (period == "30 days") "Swipe horizontally to view every day" else "Tap a bar to see that day’s transactions") {
            if (valid.isEmpty()) Text("No eligible debit spending in this period.", color = MaterialTheme.colorScheme.onSurfaceVariant) else AnalyticsBarChart(chartPoints, dense = days > 7)
        } }
        item { SectionCard("Where it went", "${categories.size} categories · ${formatRupees(total)} total") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpendingDonut(categories, total, Modifier.width(132.dp).height(132.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) { categories.take(4).forEachIndexed { index, item -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.width(9.dp).height(9.dp).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.Color(chartColors[index % chartColors.size]))); Text(item.category.replace("_", " "), style = MaterialTheme.typography.labelSmall, maxLines = 1) } } }
            }
            if (categories.isEmpty()) Text("Category details appear when eligible spending is recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant) else CategoryBreakdown(categories, total)
        } }
        item { SectionCard("Selected day", "${selectedDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}, $selectedDate") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(formatRupees(selectedRows.sumOf { it.amountPaise }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text("${selectedRows.size} transactions", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Button(onClick = { showDetails = !showDetails }, modifier = Modifier.fillMaxWidth()) { Text(if (showDetails) "Hide transactions" else "View transactions") }
            if (showDetails) { if (selectedRows.isEmpty()) Text("No eligible debit transactions on this day.", color = MaterialTheme.colorScheme.onSurfaceVariant); selectedRows.forEach { tx -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(tx.label.ifBlank { tx.merchantRaw.ifBlank { tx.category.replace("_", " ") } }, Modifier.weight(1f), maxLines = 1); Text(formatRupees(tx.amountPaise), fontWeight = FontWeight.SemiBold) } } }
        } }
        item { SectionCard("Calendar", "Optional historical date navigation") {
            TextButton(onClick = { showCalendar = !showCalendar }) { Text(if (showCalendar) "Hide calendar" else "Open calendar") }
            if (showCalendar) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = { calendarMonth = calendarMonth.minusMonths(1) }) { Text("‹") }; Text("${calendarMonth.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${calendarMonth.year}", fontWeight = FontWeight.Bold); TextButton(onClick = { if (calendarMonth.isBefore(today.withDayOfMonth(1))) calendarMonth = calendarMonth.plusMonths(1) }) { Text("›") } }
                Row(Modifier.fillMaxWidth()) { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall) } }
                val first = calendarMonth.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                (0..5).forEach { week -> Row(Modifier.fillMaxWidth()) { (0..6).forEach { dow ->
                    val date = first.plusDays((week * 7 + dow).toLong()); val inMonth = date.month == calendarMonth.month
                    val hasRows = calendarRows.any { Instant.ofEpochMilli(it.spentAtMs).atZone(zone).toLocalDate() == date }
                    Box(Modifier.weight(1f).padding(2.dp).clip(RoundedCornerShape(8.dp)).background(if (selectedDate == date) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface).clickable(enabled = inMonth && !date.isAfter(today)) { period = "Custom"; anchor = date; selectedDate = date; showDetails = false }.padding(vertical = 7.dp), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(if (inMonth) date.dayOfMonth.toString() else "", style = MaterialTheme.typography.bodySmall); if (hasRows) Text("•", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall) } }
                } } }
            }
        } }
        item { Spacer(Modifier.height(14.dp)) }
    }
}
@Composable
private fun SpendingTimingsPage(transactionDao: TransactionDao) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val context = LocalContext.current
    var mode by remember { mutableStateOf("Day") }
    var date by remember { mutableStateOf(today) }
    var transactions by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    var selectedCell by remember { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    val start = if (mode == "Week") date.minusDays(6) else date
    LaunchedEffect(mode, date, transactionDao) { transactions = transactionDao.getDebitTransactionsBetween(start.atStartOfDay(zone).toInstant().toEpochMilli(), date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
    val eligible = transactions.filter { !it.deleted && it.transactionStatus == "NORMAL" && it.transactionType == "DEBIT" && it.amountPaise > 0L }
    fun hourOf(tx: TransactionEntity) = Instant.ofEpochMilli(tx.spentAtMs).atZone(zone).hour
    fun bucketOf(hour: Int) = when (hour) { in 5..11 -> "MORNING"; in 12..16 -> "AFTERNOON"; in 17..21 -> "EVENING"; else -> "LATE_NIGHT" }
    val totalByHour = (0..23).associateWith { hour -> eligible.filter { hourOf(it) == hour }.sumOf { it.amountPaise } }
    val peakHour = totalByHour.filterValues { it > 0L }.maxByOrNull { it.value }?.key
    val bucketSpecs = listOf(Triple("MORNING", "Morning", "05–11"), Triple("AFTERNOON", "Afternoon", "12–16"), Triple("EVENING", "Evening", "17–21"), Triple("LATE_NIGHT", "Night", "22–04"))
    val bucketTotals = bucketSpecs.map { (key, label, range) -> label to (range to eligible.filter { bucketOf(hourOf(it)) == key }) }
    val peakBucket = bucketTotals.filter { it.second.second.isNotEmpty() }.maxByOrNull { it.second.second.sumOf { tx -> tx.amountPaise } }?.first
    val weekDates = (0..6).map { start.plusDays(it.toLong()) }
    val cellTotals = weekDates.flatMap { d -> (0..23).map { h -> (d to h) to eligible.filter { Instant.ofEpochMilli(it.spentAtMs).atZone(zone).toLocalDate() == d && hourOf(it) == h }.sumOf { it.amountPaise } } }.toMap()
    val maxCell = cellTotals.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val selectedRows = if (mode == "Day" && selectedHour != null) eligible.filter { hourOf(it) == selectedHour }
        else selectedCell?.let { (day, hour) -> eligible.filter { Instant.ofEpochMilli(it.spentAtMs).atZone(zone).toLocalDate() == day && hourOf(it) == hour } }.orEmpty()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Spending Timings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { date = date.minusDays(if (mode == "Week") 7 else 1); selectedHour = null; selectedCell = null }) { Text("‹ Prev") }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = { android.app.DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d).coerceAtMost(today); selectedHour = null; selectedCell = null }, date.year, date.monthValue - 1, date.dayOfMonth).show() }) { Text(if (mode == "Day") date.toString() else "$start – $date") }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("Day", "Week").forEach { opt -> FilterChip(selected = mode == opt, onClick = { mode = opt; selectedHour = null; selectedCell = null }, label = { Text(opt) }) } }
                }
                TextButton(onClick = { if (date.isBefore(today)) { date = minOf(today, date.plusDays(if (mode == "Week") 7 else 1)); selectedHour = null; selectedCell = null } }, enabled = date.isBefore(today)) { Text("Next ›") }
            }
        }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("Total", formatRupees(eligible.sumOf { it.amountPaise }), if (mode == "Day") "selected day" else "seven days", Modifier.weight(1f)); MetricCard("Transactions", eligible.size.toString(), "eligible debits", Modifier.weight(1f)) } }
        item {
            SectionCard(if (mode == "Day") "Spending by hour" else "Weekly hourly pattern", if (mode == "Day") "00–23 · tap a bar for details" else "Rows are days · columns are hours · tap a cell") {
                if (eligible.isEmpty()) Text("No eligible debit spending in this period.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (mode == "Day") {
                    AnalyticsBarChart((0..23).map { hour -> ChartPoint("%02d".format(hour), totalByHour[hour] ?: 0L, selectedHour == hour) { selectedHour = hour; selectedCell = null } }, dense = true)
                    peakHour?.let { Text("Highest hour: %02d:00 · %s".format(it, formatRupees(totalByHour[it] ?: 0L)), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Column(Modifier.width(38.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text("Day", style = MaterialTheme.typography.labelSmall); weekDates.forEach { d -> Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), Modifier.height(24.dp), style = MaterialTheme.typography.labelSmall) } }
                        (0..23).forEach { hour -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("%02d".format(hour), style = MaterialTheme.typography.labelSmall)
                            weekDates.forEach { d ->
                                val amount = cellTotals[d to hour] ?: 0L
                                val selected = selectedCell == (d to hour)
                                val color = if (amount == 0L) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary.copy(alpha = 0.2f + 0.8f * amount.toFloat() / maxCell.toFloat())
                                Box(Modifier.width(23.dp).height(24.dp).clip(RoundedCornerShape(5.dp)).background(color)
                                    .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(5.dp)) else Modifier)
                                    .clickable { selectedCell = d to hour; selectedHour = null })
                            }
                        } }
                    }
                    Text("Swipe sideways to compare each hour across the week.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    peakHour?.let { Text("Highest hour across this week: %02d:00 · %s".format(it, formatRupees(totalByHour[it] ?: 0L)), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        item { SectionCard("Time of day", if (peakBucket != null) "$peakBucket has the highest total" else "No timing data for this period") {
            bucketTotals.forEach { (label, info) -> val rows = info.second
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("$label (${info.first})${if (label == peakBucket) " · Highest" else ""}", style = MaterialTheme.typography.bodySmall, fontWeight = if (label == peakBucket) FontWeight.Bold else FontWeight.Normal); Text("${formatRupees(rows.sumOf { it.amountPaise })} · ${rows.size}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
            }
        } }
        if ((mode == "Day" && selectedHour != null) || (mode == "Week" && selectedCell != null)) item {
            val hour = selectedCell?.second ?: selectedHour ?: 0
            val chosenDate = selectedCell?.first ?: date
            SectionCard("%02d:00–%02d:00 · %s".format(hour, (hour + 1) % 24, chosenDate), "${formatRupees(selectedRows.sumOf { it.amountPaise })} · ${selectedRows.size} transaction(s)") {
                if (selectedRows.isEmpty()) Text("No eligible debits recorded in this hour.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                selectedRows.sortedByDescending { it.spentAtMs }.forEach { tx -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(tx.label.ifBlank { tx.merchantRaw.ifBlank { tx.category.replace("_", " ") } }, Modifier.weight(1f), maxLines = 1); Text(formatRupees(tx.amountPaise), fontWeight = FontWeight.SemiBold) } }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
@Composable
private fun WhereCanISavePage(transactions: List<TransactionEntity>) {
    val eligible = insightWindowTransactions(transactions)
    val categories = eligible.groupBy { it.category }.map { (key, rows) -> CategorySpend(key, rows.sumOf { it.amountPaise }) }.sortedByDescending { it.totalPaise }
    val total = categories.sumOf { it.totalPaise }
    val merchants = eligible.mapNotNull { tx -> tx.merchantRaw.ifBlank { tx.label }.trim().takeIf { it.isNotBlank() }?.let { it to tx.amountPaise } }
        .groupBy({ it.first }, { it.second }).map { (name, amounts) -> name to amounts.sum() }.sortedByDescending { it.second }.take(5)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Where Can I Save?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
        item { Text("Adjust a what-if target to estimate possible savings. Nothing is changed automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("Actual spending", formatRupees(total), "last 30 days", Modifier.weight(1f)); MetricCard("Transactions", eligible.size.toString(), "eligible debits", Modifier.weight(1f)) } }
        item { SectionCard("Category spending", "Actual recorded spending · last 30 days") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpendingDonut(categories, total, Modifier.width(132.dp).height(132.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { categories.take(4).forEachIndexed { i, cat -> Text("${categoryEmoji(cat.category)} ${cat.category.replace("_", " ")} · ${formatRupees(cat.totalPaise)}", style = MaterialTheme.typography.labelSmall, maxLines = 1, color = androidx.compose.ui.graphics.Color(chartColors[i % chartColors.size])) } }
            }
            if (categories.isEmpty()) Text("No eligible debit spending to summarize.", color = MaterialTheme.colorScheme.onSurfaceVariant) else CategoryBreakdown(categories, total)
        } }
        item { SectionCard("Top spending", "Based on recorded transactions") {
            val topCategory = categories.firstOrNull(); val topMerchant = merchants.firstOrNull()
            Text("Category · ${topCategory?.category?.replace("_", " ") ?: "No category data"} · ${formatRupees(topCategory?.totalPaise ?: 0L)}", fontWeight = FontWeight.SemiBold)
            Text("Merchant · ${topMerchant?.first ?: "No merchant data"} · ${formatRupees(topMerchant?.second ?: 0L)}", fontWeight = FontWeight.SemiBold)
        } }
        item { SectionCard("Merchant ranking", "Actual recorded spending") {
            if (merchants.isEmpty()) Text("Merchant details are not available in eligible transactions.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            merchants.forEachIndexed { index, (name, amount) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("${index + 1}.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold); Text(name, Modifier.weight(1f), maxLines = 1); Text(formatRupees(amount), fontWeight = FontWeight.SemiBold) } }
        } }
        item { Text("Adjust a category target", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (categories.isEmpty()) item { Text("Savings estimates appear after eligible debit spending is recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(categories.take(5)) { category -> SavingsTargetCard(category.category.replace("_", " "), category.totalPaise, "Category · last 30 days") }
        item { Text("Adjust a merchant target", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (merchants.isEmpty()) item { Text("Merchant details are not available in eligible transactions.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(merchants) { (name, amount) -> SavingsTargetCard(name, amount, "Merchant · last 30 days") }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SavingsTargetCard(name: String, actualPaise: Long, subtitle: String) {
    var targetPercent by remember(name, actualPaise) { mutableStateOf(10f) }
    val estimatePaise = estimateSavingsPaise(actualPaise, targetPercent.toInt())
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1); Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text("${targetPercent.toInt()}% target", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Actual: ${formatRupees(actualPaise)}", style = MaterialTheme.typography.bodySmall)
                Text("Estimated: ${formatRupees(estimatePaise)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            }
            androidx.compose.material3.Slider(value = targetPercent, onValueChange = { targetPercent = it }, valueRange = 0f..50f, steps = 9)
            Text("Possible reduction estimate only. No budget or transaction is changed.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun estimateSavingsPaise(actualPaise: Long, targetPercent: Int): Long =
    (actualPaise.coerceAtLeast(0L).toDouble() * targetPercent.coerceIn(0, 100) / 100.0).toLong()

@Composable
private fun AskInsightsPage(summary: InsightsSummary, prefs: UserPrefs) {
    var question by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf<String?>(null) }
    var manualAnswer by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val topCategory = summary.topCategories.firstOrNull()
    val peakDay = summary.dailyBars.maxByOrNull { it.totalPaise }
    val suggestedAnswer = remember(asked, summary, prefs) { asked?.let { InsightsAssistant.answer(it, summary, prefs) } }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Ask PaisaPulse", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("Last 30 days", formatRupees(summary.total30DaysPaise), "eligible debit spending", Modifier.weight(1f)); MetricCard("Top category", topCategory?.category?.replace("_", " ") ?: "—", topCategory?.let { formatRupees(it.totalPaise) } ?: "No data", Modifier.weight(1f)) } }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("Highest day", peakDay?.dayLabel ?: "—", peakDay?.let { formatRupees(it.totalPaise) } ?: "No data", Modifier.weight(1f)); MetricCard("Peak time", summary.peakSpendingBucket?.displayLabel ?: "—", summary.peakSpendingBucket?.let { formatRupees(it.totalPaise) } ?: "No data", Modifier.weight(1f)) } }
        item { Text("Suggested questions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(InsightsAssistant.QUICK_QUESTIONS) { suggested ->
            val selected = asked == suggested
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().clickable {
                    asked = if (selected) null else suggested
                    manualAnswer = null
                }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(suggested, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    AnimatedVisibility(visible = selected, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Text(suggestedAnswer.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        item {
            SectionCard("Ask your own question", "Answers are calculated on this device") {
                OutlinedTextField(question, { question = it }, Modifier.fillMaxWidth(), label = { Text("Your question") }, singleLine = false, maxLines = 3)
                Button(onClick = {
                    if (question.isNotBlank()) {
                        asked = null
                        manualAnswer = InsightsAssistant.answer(question.trim(), summary, prefs)
                        question = ""
                        scope.launch { listState.animateScrollToItem(InsightsAssistant.QUICK_QUESTIONS.size + 4) }
                    }
                }, enabled = question.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Ask") }
                AnimatedVisibility(visible = manualAnswer != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    manualAnswer?.let { Text(it, Modifier.fillMaxWidth().padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
