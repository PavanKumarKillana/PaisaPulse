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
    @Query("SELECT * FROM transactions WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND transactionType = 'DEBIT' AND spentAtMs >= :startMs AND spentAtMs < :endMs ORDER BY spentAtMs DESC")
    suspend fun getDebitTransactionsBetween(startMs: Long, endMs: Long): List<TransactionEntity>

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
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND transactionType = 'DEBIT' AND spentAtMs >= :startOfDayMs
        """
    )
    fun observeTodaySpentPaise(startOfDayMs: Long): Flow<Long>

    @Query(
        """
        SELECT COALESCE(SUM(amountPaise), 0) FROM transactions
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND transactionType = 'DEBIT' AND spentAtMs >= :startOfDayMs
        """
    )
    suspend fun getTodaySpentPaiseOnce(startOfDayMs: Long): Long

    @Query(
        """
        SELECT * FROM transactions
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND transactionType = 'DEBIT'
          AND spentAtMs BETWEEN :sinceMs AND :untilMs
        ORDER BY spentAtMs ASC
        """
    )
    suspend fun getNormalTransactionsBetween(sinceMs: Long, untilMs: Long): List<TransactionEntity>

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
        WHERE transactionType = 'DEBIT' AND (syncedAtMs IS NULL OR updatedAtMs > syncedAtMs)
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

    @Query("UPDATE transactions SET userId = :newUserId")
    suspend fun reassignAllToUserId(newUserId: String)

    @Query("UPDATE transactions SET deleted = 1, updatedAtMs = :updatedAtMs WHERE clientTxId = :clientTxId")
    suspend fun markDeleted(clientTxId: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("SELECT * FROM transactions WHERE clientTxId = :clientTxId LIMIT 1")
    suspend fun findByClientTxId(clientTxId: String): TransactionEntity?

    @Query(
        """
        SELECT * FROM transactions
        WHERE deleted = 0 AND transactionStatus = 'NORMAL' AND transactionType = 'DEBIT'
          AND spentAtMs >= :sinceMs
        ORDER BY spentAtMs DESC
        """
    )
    fun observeNormalTransactionsSince(sinceMs: Long): Flow<List<TransactionEntity>>

    @Query(
        """
        UPDATE transactions
        SET label = :label, category = :category, updatedAtMs = :updatedAtMs
        WHERE clientTxId = :clientTxId
        """
    )
    suspend fun updateLabelAndCategory(
        clientTxId: String,
        label: String,
        category: String,
        updatedAtMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface MerchantMappingDao {
    @Query("SELECT * FROM merchant_mappings WHERE merchantRaw = :merchantRaw LIMIT 1")
    suspend fun findByMerchant(merchantRaw: String): MerchantMappingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mapping: MerchantMappingEntity)

    @Query("DELETE FROM merchant_mappings")
    suspend fun deleteAll()
}

@Dao
interface RoastLogDao {
    @Query("SELECT * FROM roast_logs ORDER BY createdAtMs DESC LIMIT 1")
    fun observeLatest(): Flow<RoastLogEntity?>

    @Query("SELECT * FROM roast_logs WHERE createdAtMs >= :startOfDayMs ORDER BY createdAtMs DESC")
    suspend fun getTodayLogsDesc(startOfDayMs: Long): List<RoastLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: RoastLogEntity)

    @Query("DELETE FROM roast_logs")
    suspend fun deleteAll()
}
