package com.roastspend.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionTypeMigrationTest {

    @Test
    fun `v1 transaction rows survive and default to debit`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "migration_${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """CREATE TABLE transactions (
                                clientTxId TEXT NOT NULL PRIMARY KEY,
                                userId TEXT NOT NULL,
                                amountPaise INTEGER NOT NULL,
                                merchantRaw TEXT NOT NULL,
                                label TEXT NOT NULL,
                                category TEXT NOT NULL,
                                source TEXT NOT NULL,
                                transactionStatus TEXT NOT NULL,
                                timeBucket TEXT NOT NULL,
                                utr TEXT,
                                spentAtMs INTEGER NOT NULL,
                                updatedAtMs INTEGER NOT NULL,
                                syncedAtMs INTEGER,
                                deleted INTEGER NOT NULL
                            )""".trimIndent()
                        )
                        db.execSQL(
                            """INSERT INTO transactions
                                (clientTxId, userId, amountPaise, merchantRaw, label, category, source,
                                 transactionStatus, timeBucket, utr, spentAtMs, updatedAtMs, syncedAtMs, deleted)
                                VALUES ('existing', 'user-1', 2500, 'Tea Point', 'Tea', 'TEA_SNACKS',
                                        'NOTIFICATION', 'NORMAL', 'EVENING', '123456789012', 1000, 1000, NULL, 0)""".trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        try {
            val db = helper.writableDatabase
            AppDatabase.MIGRATION_1_2.migrate(db)

            db.query("SELECT clientTxId, userId, amountPaise, utr, transactionType FROM transactions").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("existing", cursor.getString(0))
                assertEquals("user-1", cursor.getString(1))
                assertEquals(2500L, cursor.getLong(2))
                assertEquals("123456789012", cursor.getString(3))
                assertEquals("DEBIT", cursor.getString(4))
                assertTrue(!cursor.moveToNext())
            }
        } finally {
            helper.close()
            context.deleteDatabase(databaseName)
        }
    }
}
