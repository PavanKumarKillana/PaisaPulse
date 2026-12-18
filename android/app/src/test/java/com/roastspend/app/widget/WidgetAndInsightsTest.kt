package com.roastspend.app.widget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.data.repository.SpendRepository
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.ui.insights.InsightsCalculator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetAndInsightsTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: UserPreferencesDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = UserPreferencesDataStore(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `widget state mood boundaries match 50 51 80 100 percent rules`() {
        val presets = UserPreferencesDataStore.DEFAULT_PRESETS
        val limit = 50_000L // ₹500

        val chill = WidgetStateCalculator.compute(25_000L, limit, null, presets)
        assertEquals(WidgetMood.CHILL, chill.mood)
        assertEquals("₹250 LEFT", chill.remainingText)

        val watchOut = WidgetStateCalculator.compute(25_500L, limit, null, presets)
        assertEquals(WidgetMood.WATCH_OUT, watchOut.mood)

        val danger = WidgetStateCalculator.compute(40_000L, limit, null, presets)
        assertEquals(WidgetMood.DANGER, danger.mood)
        assertEquals("₹100 LEFT", danger.remainingText)

        val busted = WidgetStateCalculator.compute(60_000L, limit, "Custom roast", presets)
        assertEquals(WidgetMood.BUSTED, busted.mood)
        assertEquals("₹100 OVER", busted.remainingText)
        assertEquals("Custom roast", busted.roastLine)
    }

    @Test
    fun `insights calculator ranks top 3 categories and detects habits`() {
        val zone = ZoneId.systemDefault()
        fun ms(day: Int) = LocalDateTime.of(2026, 12, day, 18, 0).atZone(zone).toInstant().toEpochMilli()

        val txs = listOf(
            TransactionEntity("1", "u", 2000L, "tea", "Tea", "TEA_SNACKS", "NOTIFICATION", "NORMAL", "EVENING", null, ms(10)),
            TransactionEntity("2", "u", 2000L, "tea", "Tea", "TEA_SNACKS", "NOTIFICATION", "NORMAL", "EVENING", null, ms(12)),
            TransactionEntity("3", "u", 2000L, "tea", "Tea", "TEA_SNACKS", "NOTIFICATION", "NORMAL", "EVENING", null, ms(15)),
            TransactionEntity("4", "u", 30000L, "swiggy", "Swiggy", "FOOD", "NOTIFICATION", "NORMAL", "EVENING", null, ms(15)),
            TransactionEntity("5", "u", 15000L, "uber", "Uber", "TRANSPORT", "NOTIFICATION", "NORMAL", "MORNING", null, ms(15)),
            TransactionEntity("6", "u", 5000L, "bill", "Bill", "BILLS", "NOTIFICATION", "NORMAL", "AFTERNOON", null, ms(15))
        )

        val summary = InsightsCalculator.compute(txs)
        assertEquals(3, summary.topCategories.size)
        assertEquals("FOOD", summary.topCategories[0].category)
        assertEquals("TRANSPORT", summary.topCategories[1].category)
        assertEquals("TEA_SNACKS", summary.topCategories[2].category)
        assertEquals(1, summary.habits.size)
        assertEquals("Tea", summary.habits[0].label)
        assertTrue(summary.recommendation.contains("Tea"))
    }

    @Test
    fun `updating transaction mapping persists merchant mapping and triggers widget refresh`() = runBlocking {
        var refreshCount = 0
        val repo = SpendRepository(
            db = db,
            prefs = prefs,
            onDataChanged = { refreshCount++ }
        )

        val now = 1_734_528_000_000L
        repo.recordManualSpend(2000L, "ramesh@ybl", "OTHER", TransactionSource.QUICK_ADD, now)
        val inserted = db.transactionDao().observeTodayTransactions(now - 10_000L).first().first()

        repo.updateTransactionMapping(inserted.clientTxId, "ramesh@ybl", "Evening Tea", "TEA_SNACKS")

        val updated = db.transactionDao().observeTodayTransactions(now - 10_000L).first().first()
        val mapping = db.merchantMappingDao().findByMerchant("ramesh@ybl")

        assertEquals("Evening Tea", updated.label)
        assertEquals("TEA_SNACKS", updated.category)
        assertNotNull(mapping)
        assertEquals("Evening Tea", mapping!!.customLabel)
        assertTrue(refreshCount >= 2)
    }
}
