package com.roastspend.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalPersistenceTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `room database initializes and stores transactions`() = runBlocking {
        val dao = db.transactionDao()
        val now = 1_734_528_000_000L

        dao.upsert(
            TransactionEntity(
                clientTxId = "tx-1",
                userId = "install-1",
                amountPaise = 2000L,
                merchantRaw = "Tea Point",
                label = "Tea",
                category = "TEA_SNACKS",
                source = "NOTIFICATION",
                transactionStatus = "NORMAL",
                timeBucket = "EVENING",
                utr = "435218901122",
                spentAtMs = now,
                updatedAtMs = now
            )
        )

        val spent = dao.observeTodaySpentPaise(now - 60_000L).first()
        val byUtr = dao.findByUtr("435218901122")
        val pending = dao.getPendingSyncBatch()

        assertEquals(2000L, spent)
        assertNotNull(byUtr)
        assertEquals(1, pending.size)
    }

    @Test
    fun `datastore initializes installation uuid and consent defaults`() = runBlocking {
        val prefsStore = UserPreferencesDataStore(context)

        val uuid1 = prefsStore.getOrCreateInstallationUuid()
        val uuid2 = prefsStore.getOrCreateInstallationUuid()
        assertTrue(uuid1.isNotBlank())
        assertEquals(uuid1, uuid2)

        val initial = prefsStore.prefsFlow.first()
        assertFalse(initial.insightsConsent)
        assertEquals(50_000L, initial.dailyLimitPaise)

        prefsStore.updateInsightsConsent(granted = true, timestampMs = 1_734_528_999_000L)
        val updated = prefsStore.prefsFlow.first()
        assertTrue(updated.insightsConsent)
        assertEquals(1_734_528_999_000L, updated.insightsConsentAtMs)
    }
}
