package com.roastspend.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.roastspend.app.data.local.entity.MerchantMappingEntity
import com.roastspend.app.data.local.entity.RoastLogEntity
import com.roastspend.app.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query(
        """
        SELECT * FROM transactions
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND spentAtMs >= :startOfDayMs
        ORDER BY spentAtMs DESC
        """
    )
    fun observeTodayTransactions(startOfDayMs: Long): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT COALESCE(SUM(amountPaise), 0) FROM transactions
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND spentAtMs >= :startOfDayMs
        """
    )
    fun observeTodaySpentPaise(startOfDayMs: Long): Flow<Long>

    @Query("SELECT * FROM transactions WHERE utr = :utr AND deleted = 0 LIMIT 1")
    suspend fun findByUtr(utr: String): TransactionEntity?

    @Query(
        """
        SELECT * FROM transactions
        WHERE amountPaise = :amountPaise
          AND spentAtMs BETWEEN :windowStartMs AND :windowEndMs
          AND deleted = 0
        """
    )
    suspend fun findInWindow(
        amountPaise: Long,
        windowStartMs: Long,
        windowEndMs: Long
    ): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE syncedAtMs IS NULL OR updatedAtMs > syncedAtMs
        ORDER BY updatedAtMs ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingSyncBatch(limit: Int = 50): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tx: TransactionEntity)

    @Query("UPDATE transactions SET syncedAtMs = :syncedAtMs WHERE clientTxId IN (:ids)")
    suspend fun markSynced(ids: List<String>, syncedAtMs: Long)

    @Query("UPDATE transactions SET userId = :newUserId WHERE userId = :oldUserId")
    suspend fun reassignUserId(oldUserId: String, newUserId: String)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface MerchantMappingDao {
    @Query("SELECT * FROM merchant_mappings WHERE merchantRaw = :merchantRaw LIMIT 1")
    suspend fun findByMerchant(merchantRaw: String): MerchantMappingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mapping: MerchantMappingEntity)
}

@Dao
interface RoastLogDao {
    @Query("SELECT * FROM roast_logs ORDER BY createdAtMs DESC LIMIT 1")
    fun observeLatest(): Flow<RoastLogEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: RoastLogEntity)
}
