package com.roastspend.app.data.repository

import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.domain.dedup.DedupResult
import com.roastspend.app.domain.dedup.DeduplicationEngine
import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.parser.ParsedTransaction
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus

class SpendRepository(
    private val db: AppDatabase,
    private val prefs: UserPreferencesDataStore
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
        return dedupEngine.ingest(record)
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
        return dedupEngine.ingest(record)
    }
}
