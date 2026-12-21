package com.roastspend.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["clientTxId"], unique = true),
        Index(value = ["utr"]),
        Index(value = ["amountPaise", "spentAtMs"]),
        Index(value = ["spentAtMs"]),
        Index(value = ["syncedAtMs"])
    ]
)
data class TransactionEntity(
    @PrimaryKey val clientTxId: String,
    val userId: String,                 // Local installation UUID until linked/signed in
    val amountPaise: Long,
    val merchantRaw: String,            // Sanitized merchant / masked VPA
    val label: String,
    val category: String,               // FOOD | TRANSPORT | TEA_SNACKS | SHOPPING | BILLS | OTHER
    val source: String,                 // NOTIFICATION | WIDGET_PRESET | QUICK_ADD
    val transactionStatus: String = "NORMAL", // NORMAL | REFUND | REVERSED
    val timeBucket: String,             // MORNING | AFTERNOON | EVENING | LATE_NIGHT
    val utr: String? = null,            // Strictly local; never uploaded to Supabase
    val spentAtMs: Long,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val syncedAtMs: Long? = null,
    val deleted: Boolean = false,       // Offline deletion tombstone
    val transactionType: String = "DEBIT" // DEBIT | CREDIT
)

@Entity(tableName = "merchant_mappings")
data class MerchantMappingEntity(
    @PrimaryKey val merchantRaw: String,
    val customLabel: String,
    val category: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "roast_logs",
    indices = [Index(value = ["createdAtMs"])]
)
data class RoastLogEntity(
    @PrimaryKey val id: String,
    val txId: String? = null,
    val triggerType: String,            // CHILL_SAVE | WATCH_OUT | DANGER | OVERSPEND | HABIT_REPEAT
    val roastLevel: String = "NORMAL",
    val message: String,
    val audioClipName: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)
