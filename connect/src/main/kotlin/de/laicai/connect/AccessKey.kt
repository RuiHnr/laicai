package de.laicai.connect

import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64

/** Your own application at Enable Banking: its id and the private key that proves a request is yours. */
class AccessKey(val appId: String, pem: String) {
    private val key: PrivateKey = parse(pem)

    /** A short-lived pass for one request, signed on this device. The key itself is never sent. */
    fun token(now: Instant = Instant.now()): String {
        val head = """{"typ":"JWT","alg":"RS256","kid":"$appId"}"""
        val body = """{"iss":"enablebanking.com","aud":"api.enablebanking.com","iat":${now.epochSecond - 30},"exp":${now.epochSecond + 600}}"""
        val text = encode(head.toByteArray()) + "." + encode(body.toByteArray())
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key)
            update(text.toByteArray())
            sign()
        }
        return "$text.${encode(signature)}"
    }

    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        private val idShape = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

        /** Finds an application id in a text, such as the name of the key file. */
        fun findId(text: String): String? = idShape.find(text)?.value?.lowercase()

        private fun parse(pem: String): PrivateKey {
            val block = Regex("-----BEGIN (RSA )?PRIVATE KEY-----(.*?)-----END (?:RSA )?PRIVATE KEY-----", RegexOption.DOT_MATCHES_ALL).find(pem)
                ?: throw ConnectException("This file isn't the key from Enable Banking. It ends in .pem.")
            return try {
                val bytes = Base64.getMimeDecoder().decode(block.groupValues[2])
                KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(if (block.groupValues[1].isEmpty()) bytes else wrap(bytes)))
            } catch (e: Exception) {
                throw ConnectException("The key file is damaged.", cause = e)
            }
        }

        /** Puts the older "RSA PRIVATE KEY" form into the envelope Java expects. */
        private fun wrap(rsa: ByteArray): ByteArray {
            val version = byteArrayOf(2, 1, 0)
            val algorithm = byteArrayOf(0x30, 13, 6, 9, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 13, 1, 1, 1, 5, 0)
            return der(0x30, version + algorithm + der(4, rsa))
        }

        private fun der(tag: Int, content: ByteArray): ByteArray {
            val n = content.size
            val length = when {
                n < 0x80 -> byteArrayOf(n.toByte())
                n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
                else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
            }
            return byteArrayOf(tag.toByte()) + length + content
        }
    }
}

class ConnectException(message: String, val reason: Reason = Reason.OTHER, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { OTHER, OFFLINE, KEY_REJECTED, APPROVAL_ENDED, TOO_OFTEN }
}
