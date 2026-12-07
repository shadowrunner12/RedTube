package io.sadaftube.app.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import android.webkit.WebStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class GoogleSession(
    val cookieHeader: String,
    val sapisid: String,
    val accountName: String? = null,
    val accountHandle: String? = null,
    val accountAvatarUrl: String? = null,
    val signedInAtMs: Long = System.currentTimeMillis()
)

/**
 * Stores the optional Google sign-in session encrypted at rest using Android Keystore
 * AES-256-GCM inside noBackupFilesDir. Provides full sign-out wipe across encrypted
 * storage, CookieManager, and WebStorage.
 */
class EncryptedSessionStore(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "sadaftube_session_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_SIZE = 12
        private const val FILE_NAME = "session.enc"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val sessionFile: File = File(context.noBackupFilesDir, FILE_NAME)

    private val _session = MutableStateFlow<GoogleSession?>(null)
    val session: StateFlow<GoogleSession?> = _session.asStateFlow()

    init {
        _session.value = loadSessionSync()
    }

    suspend fun saveSession(
        cookieHeader: String,
        sapisid: String,
        accountName: String? = null,
        accountHandle: String? = null,
        accountAvatarUrl: String? = null
    ) = withContext(Dispatchers.IO) {
        val model = GoogleSession(
            cookieHeader = cookieHeader,
            sapisid = sapisid,
            accountName = accountName,
            accountHandle = accountHandle,
            accountAvatarUrl = accountAvatarUrl
        )
        writeModel(model)
    }

    suspend fun updateAccountProfile(
        accountName: String?,
        accountHandle: String?,
        accountAvatarUrl: String?
    ) = withContext(Dispatchers.IO) {
        val current = _session.value ?: return@withContext
        val updated = current.copy(
            accountName = accountName ?: current.accountName,
            accountHandle = accountHandle ?: current.accountHandle,
            accountAvatarUrl = accountAvatarUrl ?: current.accountAvatarUrl
        )
        writeModel(updated)
    }

    private fun writeModel(model: GoogleSession) {
        val plaintext = json.encodeToString(model).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)

        val payload = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, payload, 0, iv.size)
        System.arraycopy(ciphertext, 0, payload, iv.size, ciphertext.size)

        sessionFile.writeBytes(payload)
        _session.value = model
    }

    /**
     * Complete sign-out wipe: deletes encrypted session file, clears in-memory state,
     * wipes WebView CookieManager & WebStorage, and removes WebView cache directories.
     */
    suspend fun signOutAndWipe() = withContext(Dispatchers.IO) {
        _session.value = null
        runCatching { if (sessionFile.exists()) sessionFile.delete() }
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.removeSessionCookies(null)
                cm.flush()
            }
            runCatching {
                WebStorage.getInstance().deleteAllData()
            }
        }
        runCatching {
            File(context.cacheDir, "WebView").deleteRecursively()
        }
    }

    private fun loadSessionSync(): GoogleSession? {
        if (!sessionFile.exists()) return null
        return runCatching {
            val payload = sessionFile.readBytes()
            if (payload.size <= IV_SIZE) return null
            val iv = payload.copyOfRange(0, IV_SIZE)
            val ciphertext = payload.copyOfRange(IV_SIZE, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString<GoogleSession>(plaintext)
        }.getOrNull()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
