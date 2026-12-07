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
 * Stores the optional Google sign-in session (and an optional saved account for 1-tap
 * re-login without revisiting Google's login page) encrypted at rest using Android Keystore
 * AES-256-GCM inside noBackupFilesDir.
 */
class EncryptedSessionStore(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "sadaftube_session_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_SIZE = 12
        private const val FILE_NAME = "session.enc"
        private const val SAVED_FILE_NAME = "saved_session.enc"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val sessionFile: File = File(context.noBackupFilesDir, FILE_NAME)
    private val savedSessionFile: File = File(context.noBackupFilesDir, SAVED_FILE_NAME)

    private val _session = MutableStateFlow<GoogleSession?>(null)
    val session: StateFlow<GoogleSession?> = _session.asStateFlow()

    private val _savedSession = MutableStateFlow<GoogleSession?>(null)
    val savedSession: StateFlow<GoogleSession?> = _savedSession.asStateFlow()

    init {
        _session.value = loadEncryptedFileSync(sessionFile)
        _savedSession.value = loadEncryptedFileSync(savedSessionFile)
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
        writeEncryptedFile(sessionFile, model)
        _session.value = model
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
        writeEncryptedFile(sessionFile, updated)
        _session.value = updated
        if (savedSessionFile.exists()) {
            writeEncryptedFile(savedSessionFile, updated)
            _savedSession.value = updated
        }
    }

    /**
     * Signs out of the active session.
     * - When [keepSavedAccount] is true: keeps an AES-256-GCM encrypted copy of the session
     *   in `saved_session.enc` so the user can sign back in with 1 tap without opening Google,
     *   while clearing the active session and WebView cookies for Guest mode.
     * - When [keepSavedAccount] is false: performs a full cryptographic wipe (`signOutAndWipe`).
     */
    suspend fun signOut(keepSavedAccount: Boolean) = withContext(Dispatchers.IO) {
        if (!keepSavedAccount) {
            signOutAndWipe()
            return@withContext
        }
        val current = _session.value
        if (current != null) {
            writeEncryptedFile(savedSessionFile, current)
            _savedSession.value = current
        }
        _session.value = null
        runCatching { if (sessionFile.exists()) sessionFile.delete() }
        clearWebViewCookiesAndStorage()
    }

    /**
     * Restores the previously saved encrypted account in one tap without opening Google's login page.
     */
    suspend fun restoreSavedSession(): Boolean = withContext(Dispatchers.IO) {
        val saved = _savedSession.value ?: loadEncryptedFileSync(savedSessionFile) ?: return@withContext false
        writeEncryptedFile(sessionFile, saved)
        _session.value = saved
        _savedSession.value = saved
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                saved.cookieHeader.split(";")
                    .map { it.trim() }
                    .filter { it.contains("=") }
                    .forEach { pair ->
                        cm.setCookie("https://www.youtube.com", "$pair; Domain=.youtube.com; Path=/; Secure")
                        cm.setCookie("https://m.youtube.com", "$pair; Domain=.youtube.com; Path=/; Secure")
                    }
                cm.flush()
            }
        }
        true
    }

    /**
     * Permanently deletes any saved quick-sign-in account.
     */
    suspend fun forgetSavedSession() = withContext(Dispatchers.IO) {
        _savedSession.value = null
        runCatching { if (savedSessionFile.exists()) savedSessionFile.delete() }
        if (_session.value == null) {
            deleteKeystoreKey()
            clearWebViewCookiesAndStorage()
        }
    }

    /**
     * Complete sign-out wipe: deletes both active & saved encrypted session files,
     * deletes the Android Keystore key, and wipes WebView CookieManager & WebStorage.
     */
    suspend fun signOutAndWipe() = withContext(Dispatchers.IO) {
        _session.value = null
        _savedSession.value = null
        runCatching { if (sessionFile.exists()) sessionFile.delete() }
        runCatching { if (savedSessionFile.exists()) savedSessionFile.delete() }
        deleteKeystoreKey()
        clearWebViewCookiesAndStorage()
    }

    private fun deleteKeystoreKey() {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private suspend fun clearWebViewCookiesAndStorage() {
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

    private fun writeEncryptedFile(targetFile: File, model: GoogleSession) {
        val plaintext = json.encodeToString(model).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)

        val payload = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, payload, 0, iv.size)
        System.arraycopy(ciphertext, 0, payload, iv.size, ciphertext.size)

        targetFile.writeBytes(payload)
    }

    private fun loadEncryptedFileSync(sourceFile: File): GoogleSession? {
        if (!sourceFile.exists()) return null
        return runCatching {
            val payload = sourceFile.readBytes()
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
