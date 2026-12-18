package com.roastspend.app.data.remote

import androidx.room.withTransaction
import com.roastspend.app.data.local.AppDatabase
import com.roastspend.app.data.local.UserPreferencesDataStore
import com.roastspend.app.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.first
import java.util.UUID

sealed interface SyncOutcome {
    data object NotConfigured : SyncOutcome
    data class Success(val uploadedCount: Int, val pulledCount: Int = 0) : SyncOutcome
    data class RetryableError(val message: String) : SyncOutcome
}

sealed interface LinkAccountOutcome {
    data class Linked(val userId: String) : LinkAccountOutcome
    data class ConflictNeedsUserMerge(val message: String) : LinkAccountOutcome
    data class MergedExistingAccount(val userId: String, val uploadedCount: Int, val pulledCount: Int) : LinkAccountOutcome
    data class Failed(val message: String) : LinkAccountOutcome
}

sealed interface DeleteAccountOutcome {
    data object Deleted : DeleteAccountOutcome
    data class Failed(val message: String) : DeleteAccountOutcome
}

class SyncOrchestrator(
    private val db: AppDatabase,
    private val prefs: UserPreferencesDataStore,
    private val gateway: CloudSyncGateway
) {

    suspend fun syncPending(): SyncOutcome {
        if (!gateway.isConfigured) return SyncOutcome.NotConfigured

        return runCatching {
            val installUuid = prefs.getOrCreateInstallationUuid()
            val uid = gateway.ensureAnonymousSession()

            // Associate any pending local records with the Supabase auth.uid() without losing data
            db.withTransaction {
                db.transactionDao().reassignUserId(installUuid, uid)
            }

            val userPrefs = prefs.prefsFlow.first()
            prefs.updateCloudSession(supabaseUserId = uid, isGoogleLinked = userPrefs.isGoogleLinked)

            var uploaded = 0
            while (true) {
                val batch = db.transactionDao().getPendingSyncBatch(limit = 50)
                if (batch.isEmpty()) break

                val dtos = batch.map { it.toCloudDto() }
                val ackedIds = gateway.upsertTransactions(dtos)
                if (ackedIds.isNotEmpty()) {
                    db.transactionDao().markSynced(ackedIds, System.currentTimeMillis())
                    uploaded += ackedIds.size
                } else {
                    break
                }
            }

            // Sync latest research consent state if changed since last consent upload
            val consentAt = userPrefs.insightsConsentAtMs
            if (consentAt != null && (userPrefs.consentSyncedAtMs == null || consentAt > userPrefs.consentSyncedAtMs)) {
                gateway.recordConsentAudit(uid, userPrefs.insightsConsent, POLICY_VERSION)
                prefs.markConsentSynced(consentAt)
            }

            prefs.markLastSynced(System.currentTimeMillis())
            SyncOutcome.Success(uploadedCount = uploaded)
        }.getOrElse { err ->
            SyncOutcome.RetryableError(err.message ?: "Sync failed")
        }
    }

    suspend fun linkGoogleAccount(idToken: String): LinkAccountOutcome {
        if (!gateway.isConfigured) return LinkAccountOutcome.Failed("Cloud sync is not configured yet.")
        return runCatching {
            gateway.ensureAnonymousSession()
            when (val res = gateway.linkGoogleIdToken(idToken)) {
                is GoogleLinkResult.LinkedPreservingId -> {
                    prefs.updateCloudSession(res.userId, isGoogleLinked = true)
                    syncPending()
                    LinkAccountOutcome.Linked(res.userId)
                }
                is GoogleLinkResult.ConflictRequiresMerge -> {
                    LinkAccountOutcome.ConflictNeedsUserMerge(res.message)
                }
            }
        }.getOrElse { err ->
            LinkAccountOutcome.Failed(err.message ?: "Google linking failed")
        }
    }

    /**
     * Explicit Sign-In & Merge flow when the Google account already belongs to another Supabase user:
     * 1. Sign into the existing Google account (server derives auth.uid()).
     * 2. Reassign all local Room rows to the destination auth.uid().
     * 3. Upsert local rows via timestamp-guarded RPC (never overwriting newer cloud edits).
     * 4. Pull cloud transactions and merge into Room (preserving both local and cloud records).
     */
    suspend fun signInAndMergeExistingGoogleAccount(idToken: String): LinkAccountOutcome {
        if (!gateway.isConfigured) return LinkAccountOutcome.Failed("Cloud sync is not configured yet.")
        return runCatching {
            val destUid = gateway.signInWithGoogleIdToken(idToken)
            db.withTransaction {
                db.transactionDao().reassignAllToUserId(destUid)
            }
            prefs.updateCloudSession(destUid, isGoogleLinked = true)

            val pending = db.transactionDao().getPendingSyncBatch(limit = 500)
            var uploaded = 0
            if (pending.isNotEmpty()) {
                val acked = gateway.upsertTransactions(pending.map { it.toCloudDto() })
                if (acked.isNotEmpty()) {
                    db.transactionDao().markSynced(acked, System.currentTimeMillis())
                    uploaded = acked.size
                }
            }

            val cloudRows = gateway.pullAllTransactions()
            var pulled = 0
            db.withTransaction {
                for (remote in cloudRows) {
                    val local = db.transactionDao().findByClientTxId(remote.clientTxId)
                    if (local == null || remote.clientUpdatedAtMs > local.updatedAtMs) {
                        db.transactionDao().upsert(
                            TransactionEntity(
                                clientTxId = remote.clientTxId,
                                userId = destUid,
                                amountPaise = remote.amountPaise,
                                merchantRaw = remote.label,
                                label = remote.label,
                                category = remote.category,
                                source = remote.source,
                                transactionStatus = remote.transactionStatus,
                                timeBucket = remote.timeBucket,
                                utr = local?.utr,
                                spentAtMs = remote.spentAtMs,
                                updatedAtMs = remote.clientUpdatedAtMs,
                                syncedAtMs = System.currentTimeMillis(),
                                deleted = remote.deleted
                            )
                        )
                        pulled++
                    }
                }
            }
            prefs.markLastSynced(System.currentTimeMillis())
            LinkAccountOutcome.MergedExistingAccount(destUid, uploaded, pulled)
        }.getOrElse { err ->
            LinkAccountOutcome.Failed(err.message ?: "Account merge failed")
        }
    }

    suspend fun deleteAccountAndLocalData(): DeleteAccountOutcome {
        return runCatching {
            if (gateway.isConfigured) {
                val uid = gateway.currentUserId()
                if (uid != null) {
                    val verified = gateway.deleteAccount()
                    if (!verified) {
                        return DeleteAccountOutcome.Failed("Server did not confirm account deletion.")
                    }
                }
            }
            db.withTransaction {
                db.transactionDao().deleteAll()
                db.roastLogDao().deleteAll()
                db.merchantMappingDao().deleteAll()
            }
            prefs.clearAllForAccountDeletion()
            DeleteAccountOutcome.Deleted
        }.getOrElse { err ->
            DeleteAccountOutcome.Failed(err.message ?: "Failed to delete account")
        }
    }

    private fun TransactionEntity.toCloudDto(): CloudTransactionDto {
        return CloudTransactionDto(
            clientTxId = clientTxId,
            amountPaise = amountPaise,
            category = category,
            label = label,
            timeBucket = timeBucket,
            source = source,
            transactionStatus = transactionStatus,
            spentAtMs = spentAtMs,
            clientUpdatedAtMs = updatedAtMs,
            deleted = deleted
        )
    }

    companion object {
        const val POLICY_VERSION = "v1.0"
    }
}
