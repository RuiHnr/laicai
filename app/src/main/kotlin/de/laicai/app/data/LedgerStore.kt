package de.laicai.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import de.laicai.core.Ledger
import de.laicai.core.LedgerJson
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM with keys that live in the phone's keystore and can't be copied off the phone. */
internal object KeystoreCrypto {
    private const val PROVIDER = "AndroidKeyStore"
    private const val NONCE = 12

    fun encrypt(alias: String, plain: ByteArray, configure: KeyGenParameterSpec.Builder.() -> Unit = {}): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(alias) ?: create(alias, configure))
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(alias: String, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(alias) ?: error("The key is missing"), GCMParameterSpec(128, data, 0, NONCE))
        return cipher.doFinal(data, NONCE, data.size - NONCE)
    }

    fun delete(alias: String) = KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(alias)

    private fun key(alias: String) = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(alias, null) as SecretKey?

    private fun create(alias: String, configure: KeyGenParameterSpec.Builder.() -> Unit): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply(configure)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }
}

/** Keeps the whole ledger in one encrypted file in the app's private storage. */
class LedgerStore(context: Context) {
    private val base = File(context.noBackupFilesDir, "ledger.bin")
    private val file = AtomicFile(base)

    /** Returns null when nothing was saved yet, and throws when a saved ledger can't be read. */
    fun load(): Ledger? = synchronized(LOCK) {
        val bytes = try {
            file.readFully()
        } catch (_: java.io.FileNotFoundException) {
            return@synchronized null
        }
        LedgerJson.decode(KeystoreCrypto.decrypt(ALIAS, bytes))
    }

    fun save(ledger: Ledger) = synchronized(LOCK) {
        val bytes = KeystoreCrypto.encrypt(ALIAS, LedgerJson.encode(ledger))
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Moves a ledger that can't be read out of the way instead of deleting it. */
    fun setAsideUnreadable(): Unit = synchronized(LOCK) {
        if (base.exists()) base.renameTo(File(base.parentFile, "ledger-unreadable-${System.currentTimeMillis()}.bin"))
    }

    private companion object {
        const val ALIAS = "laicai-ledger"

        /** Shared by every store: the app and the widgets each have one, and reading during a save would discard the new file. */
        val LOCK = Any()
    }
}
