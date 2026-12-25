package de.laicai.core

import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object LedgerJson {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(ledger: Ledger): ByteArray = json.encodeToString(Ledger.serializer(), ledger).toByteArray()
    fun decode(bytes: ByteArray): Ledger = json.decodeFromString(Ledger.serializer(), String(bytes))
}

class BackupException(message: String) : Exception(message)

/**
 * One password-protected file holding the whole ledger.
 *
 * Layout: magic "LAICAI1\n", 16-byte salt, 12-byte nonce, then AES-256-GCM over gzipped JSON.
 * The key comes from PBKDF2-HMAC-SHA256, and the header is authenticated too.
 */
object Backup {
    private val magic = "LAICAI1\n".toByteArray()
    private const val SALT = 16
    private const val NONCE = 12
    private const val ITERATIONS = 600_000

    fun write(ledger: Ledger, password: CharArray): ByteArray {
        require(password.isNotEmpty()) { "A backup needs a password" }
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        val header = magic + salt + nonce
        val plain = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(LedgerJson.encode(ledger)) } }.toByteArray()
        return header + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, header).doFinal(plain)
    }

    fun read(file: ByteArray, password: CharArray): Ledger {
        val headerSize = magic.size + SALT + NONCE
        if (file.size <= headerSize || !file.copyOf(magic.size).contentEquals(magic)) {
            throw BackupException("This isn't a Laicai backup file.")
        }
        val header = file.copyOf(headerSize)
        val salt = file.copyOfRange(magic.size, magic.size + SALT)
        val nonce = file.copyOfRange(magic.size + SALT, headerSize)
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, password, salt, nonce, header).doFinal(file, headerSize, file.size - headerSize)
        } catch (_: GeneralSecurityException) {
            throw BackupException("Wrong password, or the file is damaged.")
        }
        return LedgerJson.decode(GZIPInputStream(ByteArrayInputStream(plain)).use { it.readBytes() })
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray, header: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val key = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        spec.clearPassword()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, nonce))
            updateAAD(header)
        }
    }
}
