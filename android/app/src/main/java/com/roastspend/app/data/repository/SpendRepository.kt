package com.roastspend.app.data.repository

import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.entity.RoastLogEntity
import com.roastspend.app.domain.dedup.DedupResult
import com.roastspend.app.domain.dedup.DeduplicationEngine
import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.habit.HabitDetector
import com.roastspend.app.domain.parser.ParsedTransaction
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus
import com.roastspend.app.domain.parser.TransactionType
import com.roastspend.app.domain.roast.RoastBannerNotifier
import com.roastspend.app.domain.roast.RoastEngine
import com.roastspend.app.domain.roast.RoastVoiceProvider
import com.roastspend.app.domain.roast.VoicePlaybackOutcome
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class SpendRepository(
    private val db: AppDatabase,
    private val prefs: UserPreferencesDataStore,
    private val voiceProvider: RoastVoiceProvider? = null,
    private val bannerNotifier: RoastBannerNotifier? = null,
    private val onDataChanged: (suspend () -> Unit)? = null,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val dedupEngine = DeduplicationEngine(RoomTransactionStore(db))
    @Volatile
    private var lastAutoBannerAtMs: Long? = null

    suspend fun ingestNotification(parsed: ParsedTransaction): DedupResult {
        val userId = prefs.getOrCreateInstallationUuid()
        val normalizedMerchant = parsed.merchantRaw.trim().lowercase()
        val mapping = db.merchantMappingDao().findByMerchant(normalizedMerchant)

        val record = TransactionRecord(
            userId = userId,
            amountPaise = parsed.amountPaise,
            merchantRaw = parsed.merchantRaw,
            label = mapping?.customLabel ?: parsed.merchantRaw,
            category = mapping?.category ?: "OTHER",
            source = parsed.source,
            transactionStatus = parsed.transactionStatus,
            transactionType = parsed.transactionType,
            utr = parsed.utr,
            spentAtMs = parsed.spentAtMs
        )
        val result = dedupEngine.ingest(record)
        if (result is DedupResult.Inserted) {
            if (record.transactionStatus == TransactionStatus.NORMAL) {
                val balanceDelta = if (record.transactionType == TransactionType.CREDIT) {
                    record.amountPaise
                } else {
                    -record.amountPaise
                }
                prefs.adjustApproxBalance(balanceDelta)
            }
            onDataChanged?.invoke()
            if (record.transactionType == TransactionType.DEBIT) {
                evaluateAndDeliverRoast(result.record)
            }
        }
        return result
    }

    suspend fun recordManualSpend(
        amountPaise: Long,
        label: String,
        category: String = "OTHER",
        source: TransactionSource = TransactionSource.QUICK_ADD,
        spentAtMs: Long = System.currentTimeMillis()
    ): DedupResult {
        require(source == TransactionSource.WIDGET_PRESET || source == TransactionSource.QUICK_ADD) {
            "Manual spend source must be WIDGET_PRESET or QUICK_ADD"
        }
        val userId = prefs.getOrCreateInstallationUuid()
        val record = TransactionRecord(
            userId = userId,
            amountPaise = amountPaise,
            merchantRaw = label.trim(),
            label = label.trim(),
            category = category,
            source = source,
            transactionStatus = TransactionStatus.NORMAL,
            transactionType = TransactionType.DEBIT,
            utr = null,
            spentAtMs = spentAtMs
        )
        val result = dedupEngine.ingest(record)
        if (result is DedupResult.Inserted) {
            prefs.adjustApproxBalance(-record.amountPaise)
            onDataChanged?.invoke()
            evaluateAndDeliverRoast(result.record)
        }
        return result
    }

    suspend fun onMoneyCredited(parsed: ParsedTransaction): DedupResult {
        require(parsed.transactionType == TransactionType.CREDIT) { "Credit handler requires a CREDIT transaction" }
        val result = ingestNotification(parsed)
        if (result !is DedupResult.Inserted) return result

        val userPrefs = prefs.prefsFlow.first()
        val rupees = parsed.amountPaise / 100L
        val variant = if ((System.currentTimeMillis() / 1000L) % 2L == 0L) "02" else "01"
        val creditRoast = RoastEngine.evaluate(
            todaySpentPaise = 0L,
            dailyLimitPaise = userPrefs.dailyLimitPaise,
            detectedHabit = null,
            variantIndex = if (variant == "02") 2 else 1,
            voiceMode = com.roastspend.app.domain.roast.VoiceMode.NORMAL,
            personality = userPrefs.roastPersonality
        ).copy(
            message = "+₹$rupees credited to your account! Keep your daily budget on track.",
            audioClipName = "roast_te_normal_chill_save_$variant"
        )

        val outcome = voiceProvider?.playRoast(creditRoast, userPrefs, bypassCooldown = false)
        val voicePlayed = outcome is VoicePlaybackOutcome.Played
        if (userPrefs.roastNotificationsEnabled) {
            bannerNotifier?.showFallbackBanner(creditRoast, silent = voicePlayed)
        }
        return result
    }

    suspend fun updateTransactionMapping(
        clientTxId: String,
        merchantRaw: String,
        newLabel: String,
        newCategory: String
    ) {
        val cleanLabel = newLabel.trim().ifEmpty { merchantRaw }
        db.transactionDao().updateLabelAndCategory(
            clientTxId = clientTxId,
            label = cleanLabel,
            category = newCategory
        )
        db.merchantMappingDao().upsert(
            com.roastspend.app.data.local.entity.MerchantMappingEntity(
                merchantRaw = merchantRaw.trim().lowercase(),
                customLabel = cleanLabel,
                category = newCategory
            )
        )
        onDataChanged?.invoke()
    }

    private suspend fun evaluateAndDeliverRoast(inserted: TransactionRecord) {
        if (inserted.deleted || inserted.transactionStatus != TransactionStatus.NORMAL) return

        val windowStartMs = inserted.spentAtMs - FOURTEEN_DAYS_MS
        val history = db.transactionDao()
            .getNormalTransactionsBetween(windowStartMs, inserted.spentAtMs)
            .map { entity ->
                TransactionRecord(
                    clientTxId = entity.clientTxId,
                    userId = entity.userId,
                    amountPaise = entity.amountPaise,
                    merchantRaw = entity.merchantRaw,
                    label = entity.label,
                    category = entity.category,
                    source = TransactionSource.valueOf(entity.source),
                    transactionStatus = TransactionStatus.valueOf(entity.transactionStatus),
                    transactionType = TransactionType.valueOf(entity.transactionType),
                    utr = entity.utr,
                    spentAtMs = entity.spentAtMs,
                    updatedAtMs = entity.updatedAtMs,
                    syncedAtMs = entity.syncedAtMs,
                    deleted = entity.deleted
                )
            }

        val detectedHabit = HabitDetector.detectForTransaction(
            latest = inserted,
            history = history,
            timeBucketOf = RoomTransactionStore::classifyTimeBucket
        )

        val startOfDayMs = Instant.ofEpochMilli(inserted.spentAtMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        val todaySpentPaise = db.transactionDao().getTodaySpentPaiseOnce(startOfDayMs)
        val todayTxs = history.filter { it.spentAtMs >= startOfDayMs }
        val normalizedLabel = HabitDetector.normalizeLabel(inserted.label)
        val sameDaySameLabelCount = todayTxs.count {
            HabitDetector.normalizeLabel(it.label) == normalizedLabel
        }.coerceAtLeast(1)
        val todayTxCount = todayTxs.size.coerceAtLeast(1)

        val userPrefs = prefs.prefsFlow.first()
        val todayLogs = db.roastLogDao().getTodayLogsDesc(startOfDayMs)
        val priorConsecutiveWarnings = todayLogs
            .takeWhile { it.triggerType != "CHILL_SAVE" }
            .size
        val lastFrustratedClipName = todayLogs
            .firstOrNull { it.audioClipName?.startsWith("roast_te_frustrated_") == true }
            ?.audioClipName
        val lastMessage = todayLogs.firstOrNull()?.message
        val variantIndex = todayLogs.size + 1

        val rawRoast = RoastEngine.evaluate(
            todaySpentPaise = todaySpentPaise,
            dailyLimitPaise = userPrefs.dailyLimitPaise,
            detectedHabit = detectedHabit,
            variantIndex = variantIndex,
            voiceMode = userPrefs.voiceMode,
            personality = userPrefs.roastPersonality,
            priorConsecutiveWarnings = priorConsecutiveWarnings,
            lastFrustratedClipName = lastFrustratedClipName,
            lastMessage = lastMessage,
            latestTxAmountPaise = inserted.amountPaise,
            latestTxLabel = inserted.label,
            sameDaySameLabelCount = sameDaySameLabelCount,
            todayTxCount = todayTxCount
        )
        val balPaise = userPrefs.approxBalancePaise
        val roast = if (balPaise != null && balPaise <= userPrefs.dailyLimitPaise) {
            rawRoast.copy(message = "${rawRoast.message} (Est. balance ~₹${balPaise / 100L})")
        } else {
            rawRoast
        }

        db.roastLogDao().insert(
            RoastLogEntity(
                id = UUID.randomUUID().toString(),
                txId = inserted.clientTxId,
                triggerType = roast.trigger.name,
                roastLevel = "${userPrefs.voiceMode.name}_${roast.intensity.name}",
                message = roast.message,
                audioClipName = roast.audioClipName,
                createdAtMs = inserted.spentAtMs
            )
        )
        onDataChanged?.invoke()

        val isUserInitiated = inserted.source == TransactionSource.QUICK_ADD ||
            inserted.source == TransactionSource.WIDGET_PRESET
        val outcome = voiceProvider?.playRoast(roast, userPrefs, bypassCooldown = isUserInitiated)
        val voicePlayed = outcome is VoicePlaybackOutcome.Played

        if (userPrefs.roastNotificationsEnabled) {
            val nowMs = nowMsProvider()
            val prevBanner = lastAutoBannerAtMs
            val allowBanner = isUserInitiated ||
                prevBanner == null ||
                (nowMs - prevBanner) >= AUTO_BANNER_COOLDOWN_MS
            if (allowBanner) {
                bannerNotifier?.showFallbackBanner(roast, silent = voicePlayed)
                if (!isUserInitiated) {
                    lastAutoBannerAtMs = nowMs
                }
            }
        }
    }

    companion object {
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
        private const val AUTO_BANNER_COOLDOWN_MS = 15_000L
    }
}
