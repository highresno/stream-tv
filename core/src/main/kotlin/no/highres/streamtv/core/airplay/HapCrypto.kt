package no.highres.streamtv.core.airplay

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.SecureRandom

/** Crypto primitives for HAP pairing and session encryption (lightweight BouncyCastle API only). */
object HapCrypto {
    val random = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    fun hkdfSha512(secret: ByteArray, salt: String, info: String, length: Int = 32): ByteArray {
        val gen = HKDFBytesGenerator(SHA512Digest())
        gen.init(HKDFParameters(secret, salt.toByteArray(), info.toByteArray()))
        return ByteArray(length).also { gen.generateBytes(it, 0, length) }
    }

    /** 12-byte nonce: 4 zero bytes then the label/counter, as HAP does for "PS-Msg05" etc. */
    fun labelNonce(label: String): ByteArray {
        val l = label.toByteArray()
        return ByteArray(12 - l.size) + l
    }

    /** 12-byte nonce: 4 zero bytes then a little-endian 64-bit counter. */
    fun counterNonce(counter: Long): ByteArray {
        val n = ByteArray(12)
        for (i in 0 until 8) n[4 + i] = (counter ushr (8 * i)).toByte()
        return n
    }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray? = null): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(true, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(plain.size))
        val n = c.processBytes(plain, 0, plain.size, out, 0)
        c.doFinal(out, n)
        return out
    }

    /** Throws if the tag does not verify. */
    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray? = null): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(false, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(sealed.size))
        val n = c.processBytes(sealed, 0, sealed.size, out, 0)
        c.doFinal(out, n)
        return out
    }

    fun ed25519Public(secret: ByteArray): ByteArray = Ed25519PrivateKeyParameters(secret, 0).generatePublicKey().encoded

    fun ed25519Sign(secret: ByteArray, message: ByteArray): ByteArray {
        val s = Ed25519Signer()
        s.init(true, Ed25519PrivateKeyParameters(secret, 0))
        s.update(message, 0, message.size)
        return s.generateSignature()
    }

    fun ed25519Verify(public: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        val s = Ed25519Signer()
        s.init(false, Ed25519PublicKeyParameters(public, 0))
        s.update(message, 0, message.size)
        return s.verifySignature(signature)
    }

    class X25519KeyPair(val secret: ByteArray) {
        private val priv = X25519PrivateKeyParameters(secret, 0)
        val public: ByteArray = priv.generatePublicKey().encoded
        fun agree(otherPublic: ByteArray): ByteArray {
            val a = X25519Agreement()
            a.init(priv)
            return ByteArray(a.agreementSize).also { a.calculateAgreement(X25519PublicKeyParameters(otherPublic, 0), it, 0) }
        }
    }

    fun newX25519() = X25519KeyPair(randomBytes(32))
}
