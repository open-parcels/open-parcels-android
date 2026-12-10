package app.openparcels

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The login's tokens, encrypted with an AES key that never leaves the Android Keystore. The pair
 * is one sealed value written with commit(), so a refresh can never leave half a pair behind.
 * The password itself is never stored.
 */
class TokenStore(context: Context) : CredentialStorage {
    private val prefs = context.getSharedPreferences("login", Context.MODE_PRIVATE)

    /** Decrypted once; every request reads the login, the Keystore is not asked each time. */
    @Volatile private var cached: Credentials? = null
    @Volatile private var loaded = false

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    override fun save(credentials: Credentials) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val plain = ApiJson.encodeToString(Credentials.serializer(), credentials).toByteArray()
        val sealed = cipher.iv + cipher.doFinal(plain)
        prefs.edit(commit = true) { putString(KEY, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
        cached = credentials
        loaded = true
    }

    @Synchronized
    override fun load(): Credentials? {
        if (loaded) return cached
        return readStored().also {
            cached = it
            loaded = true
        }
    }

    private fun readStored(): Credentials? {
        val stored = prefs.getString(KEY, null) ?: return null
        return try {
            val sealed = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(GCM_TAG_BITS, sealed.copyOfRange(0, IV_BYTES)))
            val plain = String(cipher.doFinal(sealed.copyOfRange(IV_BYTES, sealed.size)))
            ApiJson.decodeFromString(Credentials.serializer(), plain)
        } catch (e: GeneralSecurityException) {
            clear() // key lost (e.g. restored device): sign in again
            null
        } catch (e: IllegalArgumentException) {
            clear()
            null
        }
    }

    @Synchronized
    override fun clear() {
        prefs.edit(commit = true) { remove(KEY) }
        cached = null
        loaded = true
    }

    private companion object {
        const val KEY_ALIAS = "open-parcels-login"
        const val KEY = "credentials"
        const val GCM_TAG_BITS = 128
        const val IV_BYTES = 12
    }
}
