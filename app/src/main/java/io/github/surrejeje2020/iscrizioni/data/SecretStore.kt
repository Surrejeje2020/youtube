package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Le chiavi API che l'utente inserisce nelle Impostazioni. */
enum class ApiKey(val prefName: String) {
    YouTube("youtube_api_key"),
    Anthropic("anthropic_api_key"),
}

private val Context.secretsStore: DataStore<Preferences> by preferencesDataStore(name = "secrets")

/**
 * Salva le chiavi API cifrate con AES-GCM. La chiave di cifratura vive nell'Android Keystore
 * del telefono e non si può estrarre: nel file su disco c'è solo il testo cifrato.
 */
class SecretStore(context: Context) {
    private val store = context.applicationContext.secretsStore

    fun flow(key: ApiKey): Flow<String?> = flow(key.prefName)

    /** Salva il valore; una stringa vuota cancella la chiave. */
    suspend fun save(key: ApiKey, value: String) = save(key.prefName, value)

    /** Altri segreti senza un campo nelle Impostazioni (per esempio il token dell'accesso Google). */
    fun flow(name: String): Flow<String?> = store.data.map { prefs ->
        prefs[stringPreferencesKey(name)]?.let(::decrypt)
    }

    suspend fun save(name: String, value: String) {
        val clean = value.trim()
        store.edit { prefs ->
            val pref = stringPreferencesKey(name)
            if (clean.isEmpty()) prefs.remove(pref) else prefs[pref] = encrypt(clean)
        }
    }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    /** Restituisce null se il dato non si può decifrare (per esempio dopo un ripristino su un altro telefono). */
    private fun decrypt(stored: String): String? = try {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "iscrizioni-secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
