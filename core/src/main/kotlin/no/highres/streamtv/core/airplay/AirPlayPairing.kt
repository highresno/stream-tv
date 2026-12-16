package no.highres.streamtv.core.airplay

import java.util.UUID

class AirPlayException(val reason: Reason, message: String) : Exception(message) {
    /** ACCESS_DENIED: the TV refused us (Allow Access setting). UNREACHABLE: no TCP connection. */
    enum class Reason { WRONG_PIN, BUSY, AUTH_FAILED, ACCESS_DENIED, UNREACHABLE, PROTOCOL, PLAYBACK }
}

/** Shared-secret source after pair-verify: control and event channel keys are derived from it. */
class VerifiedSession(private val sharedSecret: ByteArray) {
    fun keys(salt: String, outputInfo: String, inputInfo: String): Pair<ByteArray, ByteArray> =
        HapCrypto.hkdfSha512(sharedSecret, salt, outputInfo) to HapCrypto.hkdfSha512(sharedSecret, salt, inputInfo)
}

/**
 * HomeKit-style pairing with an Apple TV over AirPlay (port 7000), ported from pyatv.
 * Pair-setup shows a 4-digit PIN on the TV once; pair-verify runs on every connection.
 */
object AirPlayPairing {
    /** 401/403, and RTSP-style 470 "Connection Authorization Required". */
    private val ACCESS_DENIED_CODES = setOf(401, 403, 470)

    private fun bodyPreview(body: ByteArray): String {
        if (body.isEmpty()) return ""
        val text = String(body.copyOf(minOf(body.size, 120)), Charsets.ISO_8859_1)
        return if (text.all { it == '\n' || it == '\r' || it.code in 32..126 }) " ($text)" else " (${body.size} bytes)"
    }

    private fun headers(hkp: Int) = linkedMapOf(
        "User-Agent" to "AirPlay/320.20",
        "Connection" to "keep-alive",
        "X-Apple-HKP" to hkp.toString(),
        "Content-Type" to "application/octet-stream",
    )

    private fun post(conn: AirPlayConnection, path: String, body: ByteArray, hkp: Int): Map<Int, ByteArray> {
        val resp = conn.exchange(HttpMessage.request("POST", path, "HTTP/1.1", headers(hkp), body))
        if (resp.statusCode !in 200..299) {
            val reason = if (resp.statusCode in ACCESS_DENIED_CODES) AirPlayException.Reason.ACCESS_DENIED else AirPlayException.Reason.PROTOCOL
            throw AirPlayException(reason, "$path failed: ${resp.firstLine}${bodyPreview(resp.body)}")
        }
        val tlv = if (resp.body.isEmpty()) emptyMap() else Tlv8.decode(resp.body)
        tlv[Tlv8.ERROR]?.let { err ->
            val code = err.firstOrNull()?.toInt() ?: 1
            throw when (code) {
                2 -> AirPlayException(AirPlayException.Reason.WRONG_PIN, "wrong PIN")
                3, 5, 7 -> AirPlayException(AirPlayException.Reason.BUSY, "receiver busy or too many attempts ($code)")
                else -> AirPlayException(AirPlayException.Reason.AUTH_FAILED, "pairing error $code")
            }
        }
        return tlv
    }

    /** Step 1: asks the TV to show a PIN. Returns state needed to finish. */
    class PairSetup internal constructor(
        private val conn: AirPlayConnection,
        private val salt: ByteArray,
        private val serverPublic: ByteArray,
    ) {
        fun finish(pin: String): AirPlayCredentials {
            val signingSecret = HapCrypto.randomBytes(32)
            val signingPublic = HapCrypto.ed25519Public(signingSecret)
            val pairingId = UUID.randomUUID().toString().toByteArray()

            val srp = SrpClient("Pair-Setup", pin)
            srp.process(salt, serverPublic)
            val m4 = post(conn, "/pair-setup", Tlv8.encode(
                Tlv8.SEQ_NO to byteArrayOf(3),
                Tlv8.PUBLIC_KEY to srp.publicKeyBytes(),
                Tlv8.PROOF to srp.proofM1,
            ), 3)
            m4[Tlv8.PROOF]?.let { if (!srp.verifyServerProof(it)) throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "server proof mismatch") }

            val deviceX = HapCrypto.hkdfSha512(srp.sessionKey, "Pair-Setup-Controller-Sign-Salt", "Pair-Setup-Controller-Sign-Info")
            val sessionKey = HapCrypto.hkdfSha512(srp.sessionKey, "Pair-Setup-Encrypt-Salt", "Pair-Setup-Encrypt-Info")
            val signature = HapCrypto.ed25519Sign(signingSecret, deviceX + pairingId + signingPublic)
            val inner = Tlv8.encode(
                Tlv8.IDENTIFIER to pairingId,
                Tlv8.PUBLIC_KEY to signingPublic,
                Tlv8.SIGNATURE to signature,
            )
            val m6 = post(conn, "/pair-setup", Tlv8.encode(
                Tlv8.SEQ_NO to byteArrayOf(5),
                Tlv8.ENCRYPTED_DATA to HapCrypto.seal(sessionKey, HapCrypto.labelNonce("PS-Msg05"), inner),
            ), 3)
            val encrypted = m6[Tlv8.ENCRYPTED_DATA] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no M6 data")
            val decrypted = Tlv8.decode(HapCrypto.open(sessionKey, HapCrypto.labelNonce("PS-Msg06"), encrypted))
            val receiverId = decrypted[Tlv8.IDENTIFIER] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no receiver id")
            val receiverPublic = decrypted[Tlv8.PUBLIC_KEY] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no receiver key")
            return AirPlayCredentials(receiverPublic, signingSecret, receiverId, pairingId)
        }
    }

    fun startPairSetup(conn: AirPlayConnection): PairSetup {
        post(conn, "/pair-pin-start", ByteArray(0), 3)
        val m2 = post(conn, "/pair-setup", Tlv8.encode(Tlv8.METHOD to byteArrayOf(0), Tlv8.SEQ_NO to byteArrayOf(1)), 3)
        val salt = m2[Tlv8.SALT] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no salt")
        val pk = m2[Tlv8.PUBLIC_KEY] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no public key")
        return PairSetup(conn, salt, pk)
    }

    /** Pair-verify with stored credentials. */
    fun verify(conn: AirPlayConnection, creds: AirPlayCredentials): VerifiedSession {
        val eph = HapCrypto.newX25519()
        val m2 = post(conn, "/pair-verify", Tlv8.encode(Tlv8.SEQ_NO to byteArrayOf(1), Tlv8.PUBLIC_KEY to eph.public), 3)
        val serverEph = m2[Tlv8.PUBLIC_KEY] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no verify key")
        val encrypted = m2[Tlv8.ENCRYPTED_DATA] ?: throw AirPlayException(AirPlayException.Reason.PROTOCOL, "no verify data")
        val shared = eph.agree(serverEph)
        val key = HapCrypto.hkdfSha512(shared, "Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info")
        val inner = Tlv8.decode(
            runCatching { HapCrypto.open(key, HapCrypto.labelNonce("PV-Msg02"), encrypted) }
                .getOrElse { throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "verify decrypt failed") },
        )
        val id = inner[Tlv8.IDENTIFIER] ?: ByteArray(0)
        val sig = inner[Tlv8.SIGNATURE] ?: ByteArray(0)
        if (!id.contentEquals(creds.receiverId) || !HapCrypto.ed25519Verify(creds.receiverPublicKey, serverEph + id + eph.public, sig)) {
            throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "receiver identity mismatch")
        }
        val mySig = HapCrypto.ed25519Sign(creds.clientSecretKey, eph.public + creds.clientId + serverEph)
        val m3 = Tlv8.encode(Tlv8.IDENTIFIER to creds.clientId, Tlv8.SIGNATURE to mySig)
        post(conn, "/pair-verify", Tlv8.encode(
            Tlv8.SEQ_NO to byteArrayOf(3),
            Tlv8.ENCRYPTED_DATA to HapCrypto.seal(key, HapCrypto.labelNonce("PV-Msg03"), m3),
        ), 3)
        return VerifiedSession(shared)
    }
}
