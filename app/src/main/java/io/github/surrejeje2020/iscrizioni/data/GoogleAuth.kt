package io.github.surrejeje2020.iscrizioni.data

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Autorizzazione Google con l'API di Android (Google Play services): i token li gestisce il sistema.
 * Si chiede solo youtube.readonly.
 */
object GoogleAuth {
    const val YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

    private fun request(account: String? = null) = AuthorizationRequest.Builder()
        .setRequestedScopes(listOf(Scope(YOUTUBE_READONLY)))
        .apply { if (account != null) setAccount(Account(account, "com.google")) }
        .build()

    /**
     * Chiede l'autorizzazione. Se l'utente l'ha già data, il risultato ha subito il token;
     * altrimenti ha una PendingIntent da lanciare (hasResolution) per mostrare la scelta dell'account.
     */
    suspend fun authorize(context: Context, account: String? = null): AuthorizationResult =
        Identity.getAuthorizationClient(context).authorize(request(account)).await()

    /** Legge il risultato dopo che l'utente ha scelto l'account. */
    fun resultFromIntent(context: Context, data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    /** Email dell'account autorizzato, se Google la fornisce. */
    @Suppress("DEPRECATION")
    fun email(result: AuthorizationResult): String? = result.toGoogleSignInAccount()?.email

    /** Revoca l'accesso dell'app all'account. */
    suspend fun revoke(context: Context, account: String) {
        val req = RevokeAccessRequest.builder()
            .setAccount(Account(account, "com.google"))
            .setScopes(listOf(Scope(YOUTUBE_READONLY)))
            .build()
        Identity.getAuthorizationClient(context).revokeAccess(req).await()
    }

    /** Traduce gli errori di Google Play services in messaggi leggibili. */
    fun describe(e: Throwable): String = when ((e as? ApiException)?.statusCode) {
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Client OAuth non trovato: controlla in Google Cloud nome pacchetto e impronta SHA-1 del client Android."
        CommonStatusCodes.CANCELED, 12501 -> "Accesso annullato."
        CommonStatusCodes.NETWORK_ERROR -> "Nessuna connessione: controlla la rete e riprova."
        CommonStatusCodes.SIGN_IN_REQUIRED -> "Serve di nuovo l'accesso a Google."
        null -> e.message ?: e.javaClass.simpleName
        else -> "Errore Google ${(e as ApiException).statusCode}: ${e.message}"
    }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
