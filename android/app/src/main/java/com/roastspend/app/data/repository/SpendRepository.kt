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
    private val onDataChanged: (suspend () -> Unit)? = null
) {
    private val dedupEngine = DeduplicationEngine(RoomTransactionStore(db))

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
            utr = parsed.utr,
            spentAtMs = parsed.spentAtMs
        )
        val result = dedupEngine.ingest(record)
        if (result is DedupResult.Inserted) {
            onDataChanged?.invoke()
            evaluateAndDeliverRoast(result.record)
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
            utr = null,
            spentAtMs = spentAtMs
        )
        val result = dedupEngine.ingest(record)
        if (result is DedupResult.Inserted) {
            onDataChanged?.invoke()
            evaluateAndDeliverRoast(result.record)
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
        val userPrefs = prefs.prefsFlow.first()
        val variantIndex = ((inserted.spentAtMs / 1000L) % 2L).toInt() + 1

        val roast = RoastEngine.evaluate(
            todaySpentPaise = todaySpentPaise,
            dailyLimitPaise = userPrefs.dailyLimitPaise,
            detectedHabit = detectedHabit,
            variantIndex = variantIndex
        )

        db.roastLogDao().insert(
            RoastLogEntity(
                id = UUID.randomUUID().toString(),
                txId = inserted.clientTxId,
                triggerType = roast.trigger.name,
                roastLevel = "NORMAL",
                message = roast.message,
                audioClipName = roast.audioClipName
            )
        )
        onDataChanged?.invoke()

        val outcome = voiceProvider?.playRoast(roast, userPrefs)
        if (outcome == null || outcome is VoicePlaybackOutcome.FallbackRequired) {
            bannerNotifier?.showFallbackBanner(roast)
        }
    }

    companion object {
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
    }
}
