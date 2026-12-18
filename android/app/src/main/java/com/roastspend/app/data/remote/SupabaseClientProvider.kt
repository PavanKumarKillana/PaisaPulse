package com.roastspend.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest

/**
 * Verifies supabase-kt 3.9.0 API compatibility at compile time.
 * Actual auth/sync calls are deferred to Milestone 5.
 */
object SupabaseClientProvider {

    fun create(supabaseUrl: String, supabaseAnonKey: String): SupabaseClient {
        return createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabaseAnonKey
        ) {
            install(Auth)
            install(Postgrest)
        }
    }
}
