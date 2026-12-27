package de.laicai.app.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyProperties
import de.laicai.app.bank.BankLogin
import java.io.File
import kotlinx.serialization.json.Json

/** Logins by bank code. */
interface LoginStorage {
    fun save(code: String, login: BankLogin)
    fun load(code: String): BankLogin
    fun delete(code: String)
}

/**
 * Keeps each bank login encrypted with a key of its own that the phone only releases within
 * [UNLOCK_SECONDS] seconds after a fingerprint, face or PIN check.
 */
class LoginStore(context: Context) : LoginStorage {
    private val folder = context.noBackupFilesDir
    private fun file(code: String) = File(folder, "login-$code.bin")
    private fun alias(code: String) = "laicai-login-$code"

    override fun save(code: String, login: BankLogin) {
        delete(code)
        val plain = Json.encodeToString(BankLogin.serializer(), login).toByteArray()
        file(code).writeBytes(
            KeystoreCrypto.encrypt(alias(code), plain) {
                setUserAuthenticationRequired(true)
                if (Build.VERSION.SDK_INT >= 30) {
                    setUserAuthenticationParameters(UNLOCK_SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(UNLOCK_SECONDS)
                }
            },
        )
    }

    override fun load(code: String): BankLogin =
        Json.decodeFromString(BankLogin.serializer(), String(KeystoreCrypto.decrypt(alias(code), file(code).readBytes())))

    override fun delete(code: String) {
        file(code).delete()
        KeystoreCrypto.delete(alias(code))
    }

    private companion object {
        const val UNLOCK_SECONDS = 30
    }
}
