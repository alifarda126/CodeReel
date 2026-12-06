package com.codereel.app.platform

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import uniffi.codereel_ffi.NativeSecretStore

/**
 * Hardware-backed Android Keystore implementation of Rust's `NativeSecretStore`.
 * Encrypts both keys (AES256-SIV) and values (AES256-GCM). Never logs secret values.
 */
class AndroidKeystoreSecretStore(context: Context) : NativeSecretStore {
    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private fun createEncryptedPrefs(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Reset corrupted keystore file on backup-restore mismatch and recreate cleanly
            appContext.deleteSharedPreferences(PREFS_NAME)
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    override fun getSecret(key: String): String? = prefs.getString(key, null)

    override fun setSecret(key: String, value: String): Boolean {
        return prefs.edit().putString(key, value).commit()
    }

    override fun deleteSecret(key: String): Boolean {
        return prefs.edit().remove(key).commit()
    }

    companion object {
        private const val PREFS_NAME = "codereel_keystore_secrets"
    }
}
