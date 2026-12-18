package com.roastspend.app.data.remote

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.roastspend.app.BuildConfig

object GoogleAuthHelper {

    suspend fun requestGoogleIdToken(context: Context): String {
        val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        require(webClientId.isNotBlank()) { "GOOGLE_WEB_CLIENT_ID is not configured in local.properties" }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        val credentialManager = CredentialManager.create(context)
        val result = credentialManager.getCredential(context = context, request = request)
        val googleCred = GoogleIdTokenCredential.createFrom(result.credential.data)
        return googleCred.idToken
    }
}
