package com.roastspend.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.roastspend.app.data.local.dao.MerchantMappingDao
import com.roastspend.app.data.local.dao.RoastLogDao
import com.roastspend.app.data.local.dao.TransactionDao
import com.roastspend.app.data.local.entity.MerchantMappingEntity
import com.roastspend.app.data.local.entity.RoastLogEntity
import com.roastspend.app.data.local.entity.TransactionEntity

@Database(
    entities = [
        TransactionEntity::class,
        MerchantMappingEntity::class,
        RoastLogEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun merchantMappingDao(): MerchantMappingDao
    abstract fun roastLogDao(): RoastLogDao

    companion object {
        const val DB_NAME = "roast_spend.db"

        /**
         * Explicit migration registry. Never use fallbackToDestructiveMigration().
         * Add MIGRATION_1_2, MIGRATION_2_3, etc. here whenever schema version increments.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN transactionType TEXT NOT NULL DEFAULT 'DEBIT'")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DB_NAME
            )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        }
    }
}
