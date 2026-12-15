package no.highres.streamtv.core.airplay

/** Long-term pairing keys for one Apple TV. Stored as a single hex string. */
data class AirPlayCredentials(
    val receiverPublicKey: ByteArray,
    val clientSecretKey: ByteArray,
    val receiverId: ByteArray,
    val clientId: ByteArray,
) {
    fun serialize(): String = listOf(receiverPublicKey, clientSecretKey, receiverId, clientId).joinToString(":") { it.toHex() }

    companion object {
        fun parse(s: String): AirPlayCredentials? {
            val p = s.split(':')
            if (p.size != 4) return null
            return runCatching { AirPlayCredentials(p[0].fromHex(), p[1].fromHex(), p[2].fromHex(), p[3].fromHex()) }.getOrNull()
        }
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
fun String.fromHex(): ByteArray = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
