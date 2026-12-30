package meulab.cinelume.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class Session(
    /** Base URL without a trailing slash; may contain a path such as https://host/jellyfin. */
    val server: String,
    val serverName: String,
    val userId: String,
    val userName: String,
    val token: String,
) {
    override fun toString() = "Session(redacted)"
}

private val Context.sessionData: DataStore<Preferences> by preferencesDataStore("session")

/** Keeps the signed-in session on disk, encrypted with a key that never leaves the Android Keystore. */
class SessionStore(private val context: Context) {
    private val blob = stringPreferencesKey("session")
    private val device = stringPreferencesKey("device_id")

    suspend fun load(): Session? {
        val stored = context.sessionData.data.first()[blob] ?: return null
        // A restored backup or a wiped keystore leaves an unreadable blob: ask for sign-in again.
        return runCatching { Json.decodeFromString<Session>(decrypt(stored)) }.getOrNull()
    }

    suspend fun save(session: Session) {
        val value = encrypt(Json.encodeToString(Session.serializer(), session))
        context.sessionData.edit { it[blob] = value }
    }

    suspend fun clear() { context.sessionData.edit { it.remove(blob) } }

    suspend fun deviceId(): String {
        context.sessionData.data.first()[device]?.let { return it }
        val fresh = UUID.randomUUID().toString()
        context.sessionData.edit { it[device] = fresh }
        return fresh
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        val raw = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, IV))
        return String(cipher.doFinal(raw, IV, raw.size - IV))
    }

    private companion object {
        const val ALIAS = "cinelume.session"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
