package no.highres.streamtv.core.airplay

/** An AirPlay receiver found with mDNS (_airplay._tcp), described by its TXT record. */
data class AirPlayReceiver(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val model: String,
    val features: Long,
    /** The whole mDNS TXT record, kept for [access] and for pairing reports. */
    val txt: Map<String, String> = emptyMap(),
) {
    val isAppleTv: Boolean get() = model.startsWith("AppleTV")
    val supportsVideo: Boolean get() = features and 1L != 0L || features and (1L shl 49) != 0L

    /** Who the TV lets use AirPlay (Settings › AirPlay and HomeKit › Allow Access), read as pyatv does. */
    enum class Access { OPEN, HOME_ONLY, CURRENT_USER, PASSWORD }

    val access: Access
        get() = when {
            txt["acl"] == "1" -> Access.HOME_ONLY
            txt["act"] == "2" -> Access.CURRENT_USER
            txt["pw"].equals("true", ignoreCase = true) || flags and PASSWORD_BIT != 0L -> Access.PASSWORD
            else -> Access.OPEN
        }

    private val flags: Long
        get() = (txt["sf"] ?: txt["flags"])?.trim()?.removePrefix("0x")?.removePrefix("0X")?.toLongOrNull(16) ?: 0

    companion object {
        private const val PASSWORD_BIT = 0x80L

        /** Features are "0x1234" or "0xLOW,0xHIGH". */
        fun parseFeatures(s: String?): Long {
            if (s.isNullOrBlank()) return 0
            val parts = s.split(',').map { it.trim().removePrefix("0x").removePrefix("0X") }
            val low = parts[0].toLongOrNull(16) ?: 0
            val high = parts.getOrNull(1)?.toLongOrNull(16) ?: 0
            return (high shl 32) or low
        }

        fun fromTxt(name: String, host: String, port: Int, txt: Map<String, String>): AirPlayReceiver =
            AirPlayReceiver(
                id = txt["deviceid"] ?: txt["pi"] ?: "$host:$port",
                name = name,
                host = host,
                port = port,
                model = txt["model"] ?: "",
                features = parseFeatures(txt["features"] ?: txt["ft"]),
                txt = txt,
            )
    }
}
