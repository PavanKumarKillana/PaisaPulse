package com.roastspend.app.domain.dedup

import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionStatus
import com.roastspend.app.domain.parser.TransactionType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class TransactionRecord(
    val clientTxId: String = UUID.randomUUID().toString(),
    val userId: String,
    val amountPaise: Long,
    val merchantRaw: String,
    val label: String,
    val category: String,
    val source: TransactionSource,
    val transactionStatus: TransactionStatus = TransactionStatus.NORMAL,
    val transactionType: TransactionType = TransactionType.UNKNOWN,
    val utr: String? = null,
    val spentAtMs: Long,
    val updatedAtMs: Long = spentAtMs,
    val syncedAtMs: Long? = null,
    val deleted: Boolean = false
)

interface TransactionStore {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun findByUtr(utr: String): TransactionRecord?
    suspend fun findInWindow(amountPaise: Long, windowStartMs: Long, windowEndMs: Long): List<TransactionRecord>
    suspend fun insert(record: TransactionRecord)
}

sealed interface DedupResult {
    data class Inserted(val record: TransactionRecord) : DedupResult
    data class Merged(val existingClientTxId: String, val reason: String) : DedupResult
}

/**
 * Serializes transaction ingestion with a Mutex + store transaction to prevent
 * millisecond-level races between UPI app notifications and bank SMS alerts.
 */
class DeduplicationEngine(
    private val store: TransactionStore,
    private val windowMs: Long = 120_000L
) {
    private val mutex = Mutex()

    suspend fun ingest(incoming: TransactionRecord): DedupResult = mutex.withLock {
        require(incoming.transactionType != TransactionType.UNKNOWN) { "Cannot persist a transaction with unknown direction" }
        store.runInTransaction {
            // 1. Exact UTR match always merges (unless deleted, which store filters out)
            val incomingUtr = incoming.utr?.takeIf { it.isNotBlank() }
            if (incomingUtr != null) {
                val utrMatch = store.findByUtr(incomingUtr)
                if (utrMatch != null && utrMatch.transactionType == incoming.transactionType) {
                    return@runInTransaction DedupResult.Merged(
                        existingClientTxId = utrMatch.clientTxId,
                        reason = "UTR_MATCH"
                    )
                }
            }

            // 2. Manual vs Manual never merges
            val isIncomingManual = incoming.source.isManual()
            val candidates = store.findInWindow(
                amountPaise = incoming.amountPaise,
                windowStartMs = incoming.spentAtMs - windowMs,
                windowEndMs = incoming.spentAtMs + windowMs
            )

            for (existing in candidates) {
                // A credit and debit can share the same amount and arrive close together.
                if (incoming.transactionType != existing.transactionType) continue

                // Rule: Different non-null UTRs never merge
                val existingUtr = existing.utr?.takeIf { it.isNotBlank() }
                if (incomingUtr != null && existingUtr != null && incomingUtr != existingUtr) {
                    continue
                }

                // Rule: Manual vs Manual never merges
                if (isIncomingManual && existing.source.isManual()) {
                    continue
                }

                // Notification vs Notification OR Notification vs Manual within ±2 min
                return@runInTransaction DedupResult.Merged(
                    existingClientTxId = existing.clientTxId,
                    reason = "WINDOW_MATCH"
                )
            }

            store.insert(incoming)
            DedupResult.Inserted(incoming)
        }
    }

    private fun TransactionSource.isManual(): Boolean {
        return this == TransactionSource.WIDGET_PRESET || this == TransactionSource.QUICK_ADD
    }
}
