package no.highres.streamtv.core.airplay

import java.math.BigInteger
import java.security.MessageDigest

/**
 * SRP-6a client as used by HomeKit/AirPlay pair-setup (RFC 5054 style, SHA-512, 3072-bit group).
 * k = H(N | PAD(g)), u = H(PAD(A) | PAD(B)), x = H(s | H(I ":" P)), K = H(S),
 * M1 = H(H(N) xor H(g) | H(I) | s | A | B | K), M2 = H(A | M1 | K).
 */
class SrpClient(
    private val username: String,
    private val password: String,
    private val group: Group = Group.RFC5054_3072,
    private val hashAlg: String = "SHA-512",
    privateKey: ByteArray = HapCrypto.randomBytes(32),
) {
    class Group(val n: BigInteger, val g: BigInteger) {
        companion object {
            val RFC5054_3072 = Group(
                BigInteger(
                    "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
                        "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
                        "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
                        "83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
                        "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA0510" +
                        "15728E5A8AAAC42DAD33170D04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7" +
                        "ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200C" +
                        "BBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF",
                    16,
                ),
                BigInteger.valueOf(5),
            )
        }
    }

    private val a = BigInteger(1, privateKey)
    private val padLen = (group.n.bitLength() + 7) / 8
    val publicA: BigInteger = group.g.modPow(a, group.n)

    lateinit var sessionKey: ByteArray
        private set
    lateinit var proofM1: ByteArray
        private set
    private lateinit var expectedM2: ByteArray

    private fun h(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance(hashAlg)
        parts.forEach { md.update(it) }
        return md.digest()
    }

    private fun pad(v: BigInteger): ByteArray {
        val b = unsigned(v)
        return if (b.size >= padLen) b else ByteArray(padLen - b.size) + b
    }

    /** Computes the session key and the client proof M1 from the server's salt and public key B. */
    fun process(salt: ByteArray, serverPublic: ByteArray) {
        val b = BigInteger(1, serverPublic)
        require(b.mod(group.n) != BigInteger.ZERO) { "invalid server public key" }
        val k = BigInteger(1, h(unsigned(group.n), pad(group.g)))
        val u = BigInteger(1, h(pad(publicA), pad(b)))
        require(u != BigInteger.ZERO) { "invalid u" }
        val x = BigInteger(1, h(salt, h("$username:$password".toByteArray())))
        val v = group.g.modPow(x, group.n)
        val base = b.subtract(k.multiply(v)).mod(group.n)
        val s = base.modPow(a.add(u.multiply(x)), group.n)
        premasterSecret = s
        sessionKey = h(unsigned(s))
        val hn = h(unsigned(group.n))
        val hg = h(unsigned(group.g))
        val xor = ByteArray(hn.size) { (hn[it].toInt() xor hg[it].toInt()).toByte() }
        proofM1 = h(xor, h(username.toByteArray()), salt, unsigned(publicA), unsigned(b), sessionKey)
        expectedM2 = h(unsigned(publicA), proofM1, sessionKey)
    }

    /** Exposed for tests against RFC 5054 vectors. */
    var premasterSecret: BigInteger = BigInteger.ZERO
        private set

    fun verifyServerProof(m2: ByteArray): Boolean = MessageDigest.isEqual(m2, expectedM2)

    fun publicKeyBytes(): ByteArray = unsigned(publicA)

    companion object {
        fun unsigned(v: BigInteger): ByteArray {
            val b = v.toByteArray()
            return if (b.size > 1 && b[0] == 0.toByte()) b.copyOfRange(1, b.size) else b
        }
    }
}
