package com.roastspend.app.domain.dedup

import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.domain.parser.TransactionType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

private class InMemoryTransactionStore : TransactionStore {
    val rows = mutableListOf<TransactionRecord>()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()

    override suspend fun findByUtr(utr: String): TransactionRecord? {
        return rows.firstOrNull { !it.deleted && it.utr == utr }
    }

    override suspend fun findInWindow(
        amountPaise: Long,
        windowStartMs: Long,
        windowEndMs: Long
    ): List<TransactionRecord> {
        return rows.filter {
            !it.deleted &&
                it.amountPaise == amountPaise &&
                it.spentAtMs in windowStartMs..windowEndMs
        }
    }

    override suspend fun insert(record: TransactionRecord) {
        rows.add(record)
    }
}

class DeduplicationEngineTest {

    @Test
    fun `unknown direction is rejected before store transaction and is not persisted`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)
        val unknown = tx(1000L, TransactionSource.NOTIFICATION, null, 1_734_528_000_000L, TransactionType.UNKNOWN)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { engine.ingest(unknown) } }
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun `merges notification vs notification across 2-minute boundary`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        // 12:01:58 (2s before a 120s boundary) and 12:02:03 (3s after) -> 5s apart
        val t1 = 1_734_528_118_000L
        val t2 = 1_734_528_123_000L

        val r1 = engine.ingest(tx(amount = 12000L, source = TransactionSource.NOTIFICATION, utr = null, spentAtMs = t1))
        val r2 = engine.ingest(tx(amount = 12000L, source = TransactionSource.NOTIFICATION, utr = null, spentAtMs = t2))

        assertTrue(r1 is DedupResult.Inserted)
        assertTrue(r2 is DedupResult.Merged)
        assertEquals(1, store.rows.size)
    }

    @Test
    fun `does not merge notification just outside 2-minute window`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        val t1 = 1_734_528_000_000L
        val t2 = t1 + 120_001L // +2 min 1 ms

        engine.ingest(tx(amount = 12000L, source = TransactionSource.NOTIFICATION, utr = null, spentAtMs = t1))
        val r2 = engine.ingest(tx(amount = 12000L, source = TransactionSource.NOTIFICATION, utr = null, spentAtMs = t2))

        assertTrue(r2 is DedupResult.Inserted)
        assertEquals(2, store.rows.size)
    }

    @Test
    fun `manual vs manual never merges even within 2 minutes`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        val t1 = 1_734_528_000_000L
        val r1 = engine.ingest(tx(amount = 2000L, source = TransactionSource.WIDGET_PRESET, utr = null, spentAtMs = t1))
        val r2 = engine.ingest(tx(amount = 2000L, source = TransactionSource.WIDGET_PRESET, utr = null, spentAtMs = t1 + 5_000L))
        val r3 = engine.ingest(tx(amount = 2000L, source = TransactionSource.QUICK_ADD, utr = null, spentAtMs = t1 + 10_000L))

        assertTrue(r1 is DedupResult.Inserted)
        assertTrue(r2 is DedupResult.Inserted)
        assertTrue(r3 is DedupResult.Inserted)
        assertEquals(3, store.rows.size)
    }

    @Test
    fun `notification vs manual merges within 2 minutes when matching`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        val t1 = 1_734_528_000_000L
        val manual = engine.ingest(tx(amount = 5000L, source = TransactionSource.WIDGET_PRESET, utr = null, spentAtMs = t1))
        val notif = engine.ingest(tx(amount = 5000L, source = TransactionSource.NOTIFICATION, utr = "435218904512", spentAtMs = t1 + 30_000L))

        assertTrue(manual is DedupResult.Inserted)
        assertTrue(notif is DedupResult.Merged)
        assertEquals(1, store.rows.size)
    }

    @Test
    fun `different non-null UTRs never merge`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        val t1 = 1_734_528_000_000L
        val r1 = engine.ingest(tx(amount = 2000L, source = TransactionSource.NOTIFICATION, utr = "435218900001", spentAtMs = t1))
        val r2 = engine.ingest(tx(amount = 2000L, source = TransactionSource.NOTIFICATION, utr = "435218900002", spentAtMs = t1 + 10_000L))

        assertTrue(r1 is DedupResult.Inserted)
        assertTrue(r2 is DedupResult.Inserted)
        assertEquals(2, store.rows.size)
    }

    @Test
    fun `same amount and time but opposite transaction directions never merge`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)
        val time = 1_734_528_000_000L

        val debit = engine.ingest(tx(5000L, TransactionSource.NOTIFICATION, null, time))
        val credit = engine.ingest(tx(5000L, TransactionSource.NOTIFICATION, null, time + 2_000L, TransactionType.CREDIT))

        assertTrue(debit is DedupResult.Inserted)
        assertTrue(credit is DedupResult.Inserted)
        assertEquals(2, store.rows.size)
    }

    @Test
    fun `same credit received through notification and SMS merges by UTR`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)
        val time = 1_734_528_000_000L

        val notification = engine.ingest(
            tx(120_000L, TransactionSource.NOTIFICATION, "123456789012", time, TransactionType.CREDIT)
        )
        val sms = engine.ingest(
            tx(120_000L, TransactionSource.NOTIFICATION, "123456789012", time + 5_000L, TransactionType.CREDIT)
        )

        assertTrue(notification is DedupResult.Inserted)
        assertTrue(sms is DedupResult.Merged)
        assertEquals(1, store.rows.size)
    }

    @Test
    fun `concurrent ingestion serializes cleanly without duplicate inserts`() = runBlocking {
        val store = InMemoryTransactionStore()
        val engine = DeduplicationEngine(store)

        val t1 = 1_734_528_000_000L
        val results = (1..10).map { idx ->
            async {
                engine.ingest(
                    tx(
                        amount = 12000L,
                        source = TransactionSource.NOTIFICATION,
                        utr = if (idx % 2 == 0) "435218904512" else null,
                        spentAtMs = t1 + idx
                    )
                )
            }
        }.awaitAll()

        assertEquals(1, results.count { it is DedupResult.Inserted })
        assertEquals(9, results.count { it is DedupResult.Merged })
        assertEquals(1, store.rows.size)
    }

    private fun tx(
        amount: Long,
        source: TransactionSource,
        utr: String?,
        spentAtMs: Long,
        transactionType: TransactionType = TransactionType.DEBIT
    ) = TransactionRecord(
        userId = "install-uuid-1",
        amountPaise = amount,
        merchantRaw = "Tea Point",
        label = "Tea",
        category = "TEA_SNACKS",
        source = source,
        transactionType = transactionType,
        utr = utr,
        spentAtMs = spentAtMs
    )
}
