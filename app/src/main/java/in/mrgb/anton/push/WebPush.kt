package `in`.mrgb.anton.push

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The receiving half of Web Push (RFC 8291 over RFC 8188's `aes128gcm`), with the platform's own crypto: the server
 * seals each notice for these keys, so the push service and the distributor app only ever carry ciphertext.
 */
class WebPushKeys(private val privateKey: ByteArray, private val publicKey: ByteArray, private val auth: ByteArray) {
    val p256dh: String get() = b64(publicKey)
    val authSecret: String get() = b64(auth)

    fun save(): String = listOf(privateKey, publicKey, auth).joinToString(".") { b64(it) }

    /** Null when the message was not sealed for these keys. */
    fun open(message: ByteArray): ByteArray? = runCatching {
        val salt = message.copyOfRange(0, 16)
        val idLength = message[20].toInt() and 0xFF
        val sender = message.copyOfRange(21, 21 + idLength)
        val sealed = message.copyOfRange(21 + idLength, message.size)
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, privateKey), curve)))
            doPhase(KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(pointOf(sender), curve)), true)
            generateSecret()
        }
        val ikm = hkdf(auth, shared, "WebPush: info\u0000".toByteArray() + publicKey + sender, 32)
        val key = hkdf(salt, ikm, "Content-Encoding: aes128gcm\u0000".toByteArray(), 16)
        val nonce = hkdf(salt, ikm, "Content-Encoding: nonce\u0000".toByteArray(), 12)
        val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(sealed)
        }
        // One record: the text, the last-record mark 2, then any zero padding.
        val end = plain.indexOfLast { it != 0.toByte() }
        require(end >= 0 && plain[end] == 2.toByte())
        plain.copyOf(end)
    }.getOrNull()

    companion object {
        private val curve: ECParameterSpec by lazy {
            AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
        }

        fun generate(): WebPushKeys {
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            val w = (pair.public as ECPublicKey).w
            return WebPushKeys(
                fixed((pair.private as ECPrivateKey).s), byteArrayOf(4) + fixed(w.affineX) + fixed(w.affineY),
                ByteArray(16).also { SecureRandom().nextBytes(it) },
            )
        }

        fun load(saved: String): WebPushKeys? = runCatching {
            val (private, public, auth) = saved.split('.').map { Base64.getUrlDecoder().decode(it) }
            WebPushKeys(private, public, auth)
        }.getOrNull()

        private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        /** 32 bytes whatever the number's size, without BigInteger's sign byte. */
        private fun fixed(n: BigInteger): ByteArray = n.toByteArray().let { raw ->
            ByteArray(32).also { out -> val size = minOf(32, raw.size); raw.copyInto(out, 32 - size, raw.size - size) }
        }

        /** The sender's point, refused unless it is on the curve. */
        private fun pointOf(raw: ByteArray): ECPoint {
            require(raw.size == 65 && raw[0] == 4.toByte())
            val x = BigInteger(1, raw.copyOfRange(1, 33))
            val y = BigInteger(1, raw.copyOfRange(33, 65))
            val p = (curve.curve.field as java.security.spec.ECFieldFp).p
            require(x < p && y < p && y.pow(2).mod(p) == (x.pow(3) + curve.curve.a * x + curve.curve.b).mod(p))
            return ECPoint(x, y)
        }

        private fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

        /** One block of HKDF-SHA256, enough for every key here (32 bytes at most). */
        private fun hkdf(salt: ByteArray, ikm: ByteArray, info: ByteArray, size: Int) = hmac(hmac(salt, ikm), info + 1).copyOf(size)
    }
}
