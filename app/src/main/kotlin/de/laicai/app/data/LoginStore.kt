package de.laicai.app.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyProperties
import de.laicai.app.bank.BankLogin
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Keeps the bank login encrypted with a key that the phone only releases within
 * [UNLOCK_SECONDS] seconds after a fingerprint, face or PIN check.
 */
class LoginStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "dkb-login.bin")

    val exists get() = file.exists()

    fun save(login: BankLogin) {
        delete()
        val plain = Json.encodeToString(BankLogin.serializer(), login).toByteArray()
        file.writeBytes(
            KeystoreCrypto.encrypt(ALIAS, plain) {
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

    fun load(): BankLogin = Json.decodeFromString(BankLogin.serializer(), String(KeystoreCrypto.decrypt(ALIAS, file.readBytes())))

    fun delete() {
        file.delete()
        KeystoreCrypto.delete(ALIAS)
    }

    private companion object {
        const val ALIAS = "laicai-dkb-login"
        const val UNLOCK_SECONDS = 30
    }
}
