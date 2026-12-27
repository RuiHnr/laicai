package de.laicai.app.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** One value in an encrypted file that stays out of Android's backups. The key never leaves the phone. */
open class SecretFile<T>(context: Context, name: String, private val alias: String, private val serializer: KSerializer<T>) {
    private val file = AtomicFile(File(context.noBackupFilesDir, name))

    /** Null when nothing is saved, or when the phone lost the key and it has to be set up again. */
    @Synchronized
    open fun load(): T? = try {
        json.decodeFromString(serializer, KeystoreCrypto.decrypt(alias, file.readFully()).decodeToString())
    } catch (_: Exception) {
        null
    }

    @Synchronized
    open fun save(data: T) {
        val bytes = KeystoreCrypto.encrypt(alias, json.encodeToString(serializer, data).toByteArray())
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    @Synchronized
    open fun delete() {
        file.delete()
        KeystoreCrypto.delete(alias)
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
