package com.roastspend.app.data.remote

import com.roastspend.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
data class CloudTransactionDto(
    @SerialName("client_tx_id") val clientTxId: String,
    @SerialName("amount_paise") val amountPaise: Long,
    @SerialName("category") val category: String,
    @SerialName("label") val label: String,
    @SerialName("time_bucket") val timeBucket: String,
    @SerialName("source") val source: String,
    @SerialName("transaction_status") val transactionStatus: String,
    @SerialName("spent_at") val spentAtMs: Long,
    @SerialName("client_updated_at") val clientUpdatedAtMs: Long,
    @SerialName("deleted") val deleted: Boolean
)

sealed interface GoogleLinkResult {
    data class LinkedPreservingId(val userId: String) : GoogleLinkResult
    data class ConflictRequiresMerge(val message: String) : GoogleLinkResult
}

interface CloudSyncGateway {
    val isConfigured: Boolean
    suspend fun currentUserId(): String?
    suspend fun ensureAnonymousSession(): String
    suspend fun linkGoogleIdToken(idToken: String): GoogleLinkResult
    suspend fun signInWithGoogleIdToken(idToken: String): String
    suspend fun upsertTransactions(rows: List<CloudTransactionDto>): List<String>
    suspend fun pullAllTransactions(): List<CloudTransactionDto>
    suspend fun recordConsentAudit(userId: String, granted: Boolean, policyVersion: String)
    suspend fun deleteAccount(): Boolean
}

class SupabaseCloudSyncGateway(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY
) : CloudSyncGateway {

    override val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()

    private val client: SupabaseClient by lazy {
        SupabaseClientProvider.create(supabaseUrl, supabaseAnonKey)
    }

    override suspend fun currentUserId(): String? {
        if (!isConfigured) return null
        return client.auth.currentUserOrNull()?.id
    }

    override suspend fun ensureAnonymousSession(): String {
        check(isConfigured) { "Supabase is not configured" }
        val existing = client.auth.currentUserOrNull()?.id
        if (!existing.isNullOrBlank()) return existing

        client.auth.signInAnonymously()
        return requireNotNull(client.auth.currentUserOrNull()?.id) {
            "Anonymous sign-in did not return a user ID"
        }
    }

    override suspend fun linkGoogleIdToken(idToken: String): GoogleLinkResult {
        check(isConfigured) { "Supabase is not configured" }
        return try {
            client.auth.linkIdentityWithIdToken(
                provider = Google,
                idToken = idToken
            )
            val uid = requireNotNull(client.auth.currentUserOrNull()?.id)
            GoogleLinkResult.LinkedPreservingId(uid)
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("already", ignoreCase = true) || msg.contains("linked", ignoreCase = true)) {
                GoogleLinkResult.ConflictRequiresMerge(
                    "This Google account is already linked to another RoastSpend backup. Sign in to merge your local transactions with your cloud history."
                )
            } else {
                throw e
            }
        }
    }

    override suspend fun signInWithGoogleIdToken(idToken: String): String {
        check(isConfigured) { "Supabase is not configured" }
        client.auth.signInWith(IDToken) {
            provider = Google
            this.idToken = idToken
        }
        return requireNotNull(client.auth.currentUserOrNull()?.id) {
            "Google sign-in did not return a user ID"
        }
    }

    override suspend fun upsertTransactions(rows: List<CloudTransactionDto>): List<String> {
        if (rows.isEmpty()) return emptyList()
        check(isConfigured) { "Supabase is not configured" }

        val jsonRows = JsonArray(
            rows.map { r ->
                buildJsonObject {
                    put("client_tx_id", r.clientTxId)
                    put("amount_paise", r.amountPaise)
                    put("category", r.category)
                    put("label", r.label)
                    put("time_bucket", r.timeBucket)
                    put("source", r.source)
                    put("transaction_status", r.transactionStatus)
                    put("spent_at", r.spentAtMs)
                    put("client_updated_at", r.clientUpdatedAtMs)
                    put("deleted", r.deleted)
                }
            }
        )

        val response = client.postgrest.rpc(
            function = "upsert_transactions",
            parameters = buildJsonObject { put("p_rows", jsonRows) }
        ).decodeAs<JsonObject>()

        return response["acked_ids"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
    }

    override suspend fun pullAllTransactions(): List<CloudTransactionDto> {
        check(isConfigured) { "Supabase is not configured" }
        return client.postgrest["transactions"]
            .select()
            .decodeList<CloudTransactionDto>()
    }

    override suspend fun recordConsentAudit(userId: String, granted: Boolean, policyVersion: String) {
        check(isConfigured) { "Supabase is not configured" }
        client.postgrest["consent_audit_log"].insert(
            buildJsonObject {
                put("user_id", userId)
                put("consent_granted", granted)
                put("policy_version", policyVersion)
            }
        )
    }

    override suspend fun deleteAccount(): Boolean {
        check(isConfigured) { "Supabase is not configured" }
        val accessToken = client.auth.currentAccessTokenOrNull()
            ?: error("No active session token for account deletion")

        val http = HttpClient(Android)
        val response = try {
            http.post("${supabaseUrl.trimEnd('/')}/functions/v1/delete-account") {
                header("Authorization", "Bearer $accessToken")
                header("apikey", supabaseAnonKey)
            }
        } finally {
            http.close()
        }

        if (!response.status.isSuccess()) {
            error("Account deletion failed (HTTP ${response.status.value})")
        }
        runCatching { client.auth.signOut() }
        return true
    }
}
