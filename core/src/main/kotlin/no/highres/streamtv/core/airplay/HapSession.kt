package no.highres.streamtv.core.airplay

import java.io.ByteArrayOutputStream

/** HAP transport encryption: 1024-byte frames, 2-byte little-endian length as AAD, counter nonces. */
class HapSession(private val outputKey: ByteArray, private val inputKey: ByteArray) {
    private var outCounter = 0L
    private var inCounter = 0L
    private val pending = ByteArrayOutputStream()

    fun encrypt(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < data.size) {
            val len = minOf(FRAME, data.size - pos)
            val aad = byteArrayOf(len.toByte(), (len shr 8).toByte())
            val sealed = HapCrypto.seal(outputKey, HapCrypto.counterNonce(outCounter++), data.copyOfRange(pos, pos + len), aad)
            out.write(aad)
            out.write(sealed)
            pos += len
        }
        return out.toByteArray()
    }

    /** Feeds received bytes; returns whatever whole frames could be decrypted. */
    fun decrypt(data: ByteArray): ByteArray {
        pending.write(data)
        val buf = pending.toByteArray()
        val out = ByteArrayOutputStream()
        var pos = 0
        while (buf.size - pos >= 2) {
            val len = (buf[pos].toInt() and 0xff) or ((buf[pos + 1].toInt() and 0xff) shl 8)
            val total = 2 + len + TAG
            if (buf.size - pos < total) break
            val aad = buf.copyOfRange(pos, pos + 2)
            out.write(HapCrypto.open(inputKey, HapCrypto.counterNonce(inCounter++), buf.copyOfRange(pos + 2, pos + total), aad))
            pos += total
        }
        pending.reset()
        pending.write(buf, pos, buf.size - pos)
        return out.toByteArray()
    }

    companion object {
        const val FRAME = 1024
        const val TAG = 16
    }
}
