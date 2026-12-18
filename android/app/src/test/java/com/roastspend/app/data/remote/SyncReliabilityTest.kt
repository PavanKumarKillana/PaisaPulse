package com.roastspend.app.data.remote

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.repository.SpendRepository
import com.roastspend.app.domain.parser.NotificationParser
import com.roastspend.app.domain.parser.TransactionSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeCloudSyncGateway : CloudSyncGateway {
    override var isConfigured: Boolean = true
    var failNextSync: Boolean = false
    var conflictOnLink: Boolean = false
    var deleteShouldSucceed: Boolean = true

    var currentUid: String? = null
    val anonUid = "anon-uid-123"
    val existingGoogleUid = "google-uid-999"

    // Simulated Postgres table keyed by (userId, clientTxId)
    val cloudRows = linkedMapOf<Pair<String, String>, CloudTransactionDto>()
    val consentLogs = mutableListOf<Triple<String, Boolean, String>>()

    override suspend fun currentUserId(): String? = currentUid

    override suspend fun ensureAnonymousSession(): String {
        if (failNextSync) error("Network unreachable / Supabase paused")
        if (currentUid == null) currentUid = anonUid
        return currentUid!!
    }

    override suspend fun linkGoogleIdToken(idToken: String): GoogleLinkResult {
        val uid = currentUid ?: anonUid
        return if (conflictOnLink) {
            GoogleLinkResult.ConflictRequiresMerge("Already linked")
        } else {
            GoogleLinkResult.LinkedPreservingId(uid)
        }
    }

    override suspend fun signInWithGoogleIdToken(idToken: String): String {
        currentUid = existingGoogleUid
        return existingGoogleUid
    }

    override suspend fun upsertTransactions(rows: List<CloudTransactionDto>): List<String> {
        if (failNextSync) error("Network unreachable / Supabase paused")
        val uid = requireNotNull(currentUid)
        val acked = mutableListOf<String>()
        for (row in rows) {
            val key = uid to row.clientTxId
            val existing = cloudRows[key]
            // Simulate timestamp-guarded RPC: only update if newer
            if (existing == null || row.clientUpdatedAtMs > existing.clientUpdatedAtMs) {
                cloudRows[key] = row
            }
            acked.add(row.clientTxId)
        }
        return acked
    }

    override suspend fun pullAllTransactions(): List<CloudTransactionDto> {
        val uid = requireNotNull(currentUid)
        return cloudRows.filterKeys { it.first == uid }.values.toList()
    }

    override suspend fun recordConsentAudit(userId: String, granted: Boolean, policyVersion: String) {
        consentLogs.add(Triple(userId, granted, policyVersion))
    }

    override suspend fun deleteAccount(): Boolean {
        if (!deleteShouldSucceed) return false
        val uid = currentUid ?: return true
        cloudRows.keys.removeAll { it.first == uid }
        consentLogs.removeAll { it.first == uid }
        currentUid = null
        return true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncReliabilityTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: UserPreferencesDataStore
    private lateinit var repo: SpendRepository
    private lateinit var gateway: FakeCloudSyncGateway
    private lateinit var orchestrator: SyncOrchestrator

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesDataStore(context)
        repo = SpendRepository(db, prefs)
        gateway = FakeCloudSyncGateway()
        orchestrator = SyncOrchestrator(db, prefs, gateway)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `offline records backfill to anonymous auth uid and preserve local data`() = runBlocking {
        val parsed = NotificationParser.parse(
            "com.phonepe.app",
            null,
            "Paid ₹120.00 to Sri Sai Bakery via PhonePe. UPI Ref: 435218904512",
            null,
            1_734_528_000_000L
        )!!
        repo.ingestNotification(parsed)

        // Simulate offline failure first
        gateway.failNextSync = true
        val failed = orchestrator.syncPending()
        assertTrue(failed is SyncOutcome.RetryableError)
        assertEquals(1, db.transactionDao().getPendingSyncBatch().size)

        // Reconnect and sync
        gateway.failNextSync = false
        val ok = orchestrator.syncPending()
        assertTrue(ok is SyncOutcome.Success)
        assertEquals(1, (ok as SyncOutcome.Success).uploadedCount)
        assertEquals(0, db.transactionDao().getPendingSyncBatch().size)

        val stored = db.transactionDao().observeTodayTransactions(1_734_527_000_000L).first().first()
        assertEquals(gateway.anonUid, stored.userId)
        assertEquals("435218904512", stored.utr) // UTR stays strictly local
        assertEquals(1, gateway.cloudRows.size)
    }

    @Test
    fun `offline edits and deletion tombstones sync without stale overwrite`() = runBlocking {
        val t0 = System.currentTimeMillis() - 500_000L
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.QUICK_ADD, t0)
        assertTrue(orchestrator.syncPending() is SyncOutcome.Success)

        val tx = db.transactionDao().observeTodayTransactions(t0 - 10_000L).first().first()

        // Newer cloud edit already exists
        gateway.cloudRows[gateway.anonUid to tx.clientTxId] = CloudTransactionDto(
            clientTxId = tx.clientTxId,
            amountPaise = 2000L,
            category = "FOOD",
            label = "Newer Cloud Label",
            timeBucket = "EVENING",
            source = "QUICK_ADD",
            transactionStatus = "NORMAL",
            spentAtMs = t0,
            clientUpdatedAtMs = System.currentTimeMillis() + 5_000L,
            deleted = false
        )

        // Local stale edit should NOT overwrite newer cloud edit
        db.transactionDao().updateLabelAndCategory(
            tx.clientTxId,
            "Stale Local",
            "OTHER",
            updatedAtMs = System.currentTimeMillis() + 1_000L
        )
        orchestrator.syncPending()
        assertEquals("Newer Cloud Label", gateway.cloudRows[gateway.anonUid to tx.clientTxId]?.label)

        // Newer local deletion tombstone MUST sync
        db.transactionDao().markDeleted(tx.clientTxId, updatedAtMs = System.currentTimeMillis() + 10_000L)
        orchestrator.syncPending()
        assertTrue(gateway.cloudRows[gateway.anonUid to tx.clientTxId]!!.deleted)
    }

    @Test
    fun `google conflict merge preserves both local and existing cloud transactions`() = runBlocking {
        val t0 = 1_734_528_000_000L
        // Pre-existing cloud transaction on the Google account
        gateway.cloudRows[gateway.existingGoogleUid to "cloud-tx-1"] = CloudTransactionDto(
            clientTxId = "cloud-tx-1",
            amountPaise = 5000L,
            category = "TRANSPORT",
            label = "Auto",
            timeBucket = "MORNING",
            source = "QUICK_ADD",
            transactionStatus = "NORMAL",
            spentAtMs = t0,
            clientUpdatedAtMs = t0,
            deleted = false
        )

        // Local anonymous transaction on this phone
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.WIDGET_PRESET, t0 + 1000L)
        orchestrator.syncPending()

        gateway.conflictOnLink = true
        val linkOutcome = orchestrator.linkGoogleAccount("fake-google-id-token")
        assertTrue(linkOutcome is LinkAccountOutcome.ConflictNeedsUserMerge)

        val mergeOutcome = orchestrator.signInAndMergeExistingGoogleAccount("fake-google-id-token")
        assertTrue(mergeOutcome is LinkAccountOutcome.MergedExistingAccount)

        val mergedRows = db.transactionDao().observeTodayTransactions(t0 - 10_000L).first()
        assertEquals(2, mergedRows.size)
        assertTrue(mergedRows.any { it.clientTxId == "cloud-tx-1" })
        assertTrue(mergedRows.any { it.label == "Tea" })
    }

    @Test
    fun `verified account deletion clears local data only when server confirms`() = runBlocking {
        val t0 = 1_734_528_000_000L
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.QUICK_ADD, t0)
        prefs.updateInsightsConsent(granted = true, timestampMs = t0)
        orchestrator.syncPending()
        assertEquals(1, gateway.consentLogs.size)

        gateway.deleteShouldSucceed = false
        val failed = orchestrator.deleteAccountAndLocalData()
        assertTrue(failed is DeleteAccountOutcome.Failed)
        assertEquals(1, db.transactionDao().observeTodayTransactions(t0 - 10_000L).first().size)

        gateway.deleteShouldSucceed = true
        val ok = orchestrator.deleteAccountAndLocalData()
        assertTrue(ok is DeleteAccountOutcome.Deleted)
        assertEquals(0, db.transactionDao().observeTodayTransactions(t0 - 10_000L).first().size)
        assertNull(db.roastLogDao().observeLatest().first())
        assertNull(gateway.currentUid)
        assertFalse(prefs.prefsFlow.first().insightsConsent)
    }
}
