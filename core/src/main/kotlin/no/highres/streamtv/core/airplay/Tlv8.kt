package no.highres.streamtv.core.airplay

import java.io.ByteArrayOutputStream

/** TLV8 encoding used by HomeKit-style pairing. Values over 255 bytes are split into fragments. */
object Tlv8 {
    const val METHOD = 0x00
    const val IDENTIFIER = 0x01
    const val SALT = 0x02
    const val PUBLIC_KEY = 0x03
    const val PROOF = 0x04
    const val ENCRYPTED_DATA = 0x05
    const val SEQ_NO = 0x06
    const val ERROR = 0x07
    const val BACK_OFF = 0x08
    const val SIGNATURE = 0x0A

    fun encode(vararg items: Pair<Int, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((tag, value) in items) {
            if (value.isEmpty()) {
                out.write(tag); out.write(0); continue
            }
            var pos = 0
            while (pos < value.size) {
                val len = minOf(255, value.size - pos)
                out.write(tag)
                out.write(len)
                out.write(value, pos, len)
                pos += len
            }
        }
        return out.toByteArray()
    }

    /** Decodes into tag -> value, joining fragments of the same tag that follow each other. */
    fun decode(data: ByteArray): Map<Int, ByteArray> {
        val result = LinkedHashMap<Int, ByteArray>()
        var pos = 0
        var lastTag = -1
        while (pos + 2 <= data.size) {
            val tag = data[pos].toInt() and 0xff
            val len = data[pos + 1].toInt() and 0xff
            require(pos + 2 + len <= data.size) { "TLV8 truncated" }
            val value = data.copyOfRange(pos + 2, pos + 2 + len)
            result[tag] = if (tag == lastTag && result.containsKey(tag)) result.getValue(tag) + value else value
            lastTag = tag
            pos += 2 + len
        }
        return result
    }
}
