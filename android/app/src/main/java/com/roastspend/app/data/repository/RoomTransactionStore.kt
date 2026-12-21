package com.roastspend.app.data.repository

import androidx.room.withTransaction
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.domain.dedup.TransactionRecord
import com.roastspend.app.domain.dedup.TransactionStore
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus
import com.roastspend.app.domain.parser.TransactionType
import java.time.Instant
import java.time.ZoneId

class RoomTransactionStore(
    private val db: AppDatabase
) : TransactionStore {

    private val dao = db.transactionDao()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        return db.withTransaction { block() }
    }

    override suspend fun findByUtr(utr: String): TransactionRecord? {
        return dao.findByUtr(utr)?.toRecord()
    }

    override suspend fun findInWindow(
        amountPaise: Long,
        windowStartMs: Long,
        windowEndMs: Long
    ): List<TransactionRecord> {
        return dao.findInWindow(amountPaise, windowStartMs, windowEndMs).map { it.toRecord() }
    }

    override suspend fun insert(record: TransactionRecord) {
        dao.upsert(record.toEntity())
    }

    private fun TransactionEntity.toRecord(): TransactionRecord {
        return TransactionRecord(
            clientTxId = clientTxId,
            userId = userId,
            amountPaise = amountPaise,
            merchantRaw = merchantRaw,
            label = label,
            category = category,
            source = TransactionSource.valueOf(source),
            transactionStatus = TransactionStatus.valueOf(transactionStatus),
            transactionType = TransactionType.valueOf(transactionType),
            utr = utr,
            spentAtMs = spentAtMs,
            updatedAtMs = updatedAtMs,
            syncedAtMs = syncedAtMs,
            deleted = deleted
        )
    }

    private fun TransactionRecord.toEntity(): TransactionEntity {
        return TransactionEntity(
            clientTxId = clientTxId,
            userId = userId,
            amountPaise = amountPaise,
            merchantRaw = merchantRaw,
            label = label,
            category = category,
            source = source.name,
            transactionStatus = transactionStatus.name,
            transactionType = transactionType.name,
            timeBucket = classifyTimeBucket(spentAtMs),
            utr = utr,
            spentAtMs = spentAtMs,
            updatedAtMs = updatedAtMs,
            syncedAtMs = syncedAtMs,
            deleted = deleted
        )
    }

    companion object {
        fun classifyTimeBucket(epochMs: Long): String {
            val hour = Instant.ofEpochMilli(epochMs)
                .atZone(ZoneId.systemDefault())
                .hour
            return when (hour) {
                in 5..11 -> "MORNING"
                in 12..16 -> "AFTERNOON"
                in 17..21 -> "EVENING"
                else -> "LATE_NIGHT"
            }
        }
    }
}
