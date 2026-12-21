package com.roastspend.app.service

import android.app.Notification
import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.entity.MerchantMappingEntity
import com.roastspend.app.data.repository.SpendRepository
import com.roastspend.app.domain.dedup.DedupResult
import com.roastspend.app.domain.parser.NotificationParser
import com.roastspend.app.domain.parser.TransactionSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationIngestionTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: UserPreferencesDataStore
    private lateinit var repo: SpendRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesDataStore(context)
        repo = SpendRepository(db, prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `end-to-end notification ingestion persists to Room and applies merchant mapping`() = runBlocking {
        db.merchantMappingDao().upsert(
            MerchantMappingEntity(
                merchantRaw = "sri sai bakery",
                customLabel = "Evening Snacks",
                category = "TEA_SNACKS"
            )
        )

        val postTime = 1_734_528_000_000L
        val parsed = NotificationParser.parse(
            packageName = "com.phonepe.app",
            title = "Paid ₹120.00 to Sri Sai Bakery",
            text = "Paid ₹120.00 to Sri Sai Bakery via PhonePe. UPI Ref: 435218904512",
            bigText = null,
            postTimeMs = postTime
        )
        assertNotNull(parsed)

        val result = repo.ingestNotification(parsed!!)
        assertTrue(result is DedupResult.Inserted)

        val today = db.transactionDao().observeTodayTransactions(postTime - 60_000L).first()
        assertEquals(1, today.size)
        assertEquals(12000L, today[0].amountPaise)
        assertEquals("Evening Snacks", today[0].label)
        assertEquals("TEA_SNACKS", today[0].category)
        assertEquals(postTime, today[0].spentAtMs)
        assertEquals("435218904512", today[0].utr)
    }

    @Test
    fun `duplicate UPI and bank SMS notifications merge in Room`() = runBlocking {
        val t1 = 1_734_528_000_000L
        val upiAlert = NotificationParser.parse(
            packageName = "com.phonepe.app",
            title = null,
            text = "Paid ₹120.00 to Sri Sai Bakery via PhonePe. UPI Ref: 435218904512",
            bigText = null,
            postTimeMs = t1
        )!!
        val bankSms = NotificationParser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "VK-HDFCBK",
            text = "Amt Sent Rs.120.00 From HDFC Bank A/C *1234 To Sri Sai Bakery On 18-12-26 Ref 435218904512",
            bigText = null,
            postTimeMs = t1 + 15_000L
        )!!

        val results = listOf(
            async { repo.ingestNotification(upiAlert) },
            async { repo.ingestNotification(bankSms) }
        ).awaitAll()

        assertEquals(1, results.count { it is DedupResult.Inserted })
        assertEquals(1, results.count { it is DedupResult.Merged })
        assertEquals(12000L, db.transactionDao().observeTodaySpentPaise(t1 - 60_000L).first())
    }

    @Test
    fun `conflicting UTRs and manual-vs-manual never merge in Room`() = runBlocking {
        val t1 = 1_734_528_000_000L

        val notif1 = NotificationParser.parse(
            "com.phonepe.app", null, "Paid ₹20 to Tea Point. UPI Ref: 435218900001", null, t1
        )!!
        val notif2 = NotificationParser.parse(
            "com.phonepe.app", null, "Paid ₹20 to Tea Point. UPI Ref: 435218900002", null, t1 + 5_000L
        )!!
        repo.ingestNotification(notif1)
        repo.ingestNotification(notif2)

        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.WIDGET_PRESET, t1 + 10_000L)
        repo.recordManualSpend(2000L, "Tea", "TEA_SNACKS", TransactionSource.QUICK_ADD, t1 + 12_000L)

        // 2 notifications (different UTRs) + 2 manual entries (manual vs manual never merges) = 4
        // Note: first manual merged with notif1? No: notif1 was +0s, manual1 was +10s (both 2000L, manual has utr=null,
        // notif1 has utr="...0001" -> notification vs manual merges! Wait: notif1 came first, then manual1 came within 2 min!)
        // Wait: manual1 is WIDGET_PRESET (manual) vs notif1 (NOTIFICATION) -> merges!
        // Let's test manual-vs-manual cleanly with a distinct amount (5000L) to isolate the rule.
        repo.recordManualSpend(5000L, "Auto", "TRANSPORT", TransactionSource.WIDGET_PRESET, t1)
        repo.recordManualSpend(5000L, "Auto", "TRANSPORT", TransactionSource.QUICK_ADD, t1 + 3_000L)

        val all = db.transactionDao().observeTodayTransactions(t1 - 60_000L).first()
        assertEquals(2, all.count { it.amountPaise == 5000L })
        assertEquals(2, all.count { it.amountPaise == 2000L })
    }

    @Test
    fun `accepts evidenced unknown payment notification and rejects non-payment notification`() {
        assertTrue(UpiNotificationListenerService.shouldIgnoreFlags(Notification.FLAG_ONGOING_EVENT))
        assertTrue(UpiNotificationListenerService.shouldIgnoreFlags(Notification.FLAG_GROUP_SUMMARY))
        assertFalse(UpiNotificationListenerService.shouldIgnoreFlags(0))

        assertNotNull(NotificationParser.parse("com.example.payment", "Payment sent", "Paid ₹100 to Tea", null, 1L))
        assertNull(NotificationParser.parse("com.example.app", "Special offer", "₹100 cashback", null, 1L))
        assertNull(NotificationParser.parse("com.phonepe.app", null, "", "   ", 1L))
        assertNull(NotificationParser.parse("com.phonepe.app", "Payment", "Paid ₹0 to Nobody", null, 1L))
    }

    @Test
    fun `listener health check detects disabled and enabled states`() {
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", null)
        assertFalse(NotificationListenerHealth.isEnabled(context))

        val component = "${context.packageName}/${UpiNotificationListenerService::class.java.name}"
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", component)
        assertTrue(NotificationListenerHealth.isEnabled(context))
    }

    @Test
    fun `detects redacted UPI notifications for 1-tap quick log prompt`() {
        assertTrue(
            UpiNotificationListenerService.isRedactedUpiNotification(
                "com.phonepe.app",
                "PhonePe",
                "Notification from PhonePe",
                null
            )
        )
        assertFalse(
            UpiNotificationListenerService.isRedactedUpiNotification(
                "com.whatsapp",
                "WhatsApp",
                "Notification from WhatsApp",
                null
            )
        )
    }
}
