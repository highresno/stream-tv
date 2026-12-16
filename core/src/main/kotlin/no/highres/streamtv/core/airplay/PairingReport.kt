package no.highres.streamtv.core.airplay

/** Why pairing with a TV failed, in terms the person can act on. */
enum class PairingProblem { ACCESS, PASSWORD, UNREACHABLE, OTHER }

object PairingReport {
    /**
     * Picks what to tell the person. The TV's answer wins; the TXT record only explains
     * a failure, since it may be stale and must not block a retry after a settings change.
     */
    fun problemOf(tv: AirPlayReceiver, error: Throwable): PairingProblem {
        val reason = (error as? AirPlayException)?.reason
        return when {
            reason == AirPlayException.Reason.UNREACHABLE -> PairingProblem.UNREACHABLE
            tv.access == AirPlayReceiver.Access.PASSWORD -> PairingProblem.PASSWORD
            reason == AirPlayException.Reason.ACCESS_DENIED -> PairingProblem.ACCESS
            tv.access != AirPlayReceiver.Access.OPEN -> PairingProblem.ACCESS
            else -> PairingProblem.OTHER
        }
    }

    /** Plain-text details the person can copy and share when pairing fails. */
    fun describe(tv: AirPlayReceiver, error: Throwable, appVersion: String): String = buildString {
        appendLine("Stream TV $appVersion – pairing failed")
        appendLine("TV: ${tv.name} at ${tv.host}:${tv.port}, model ${tv.model.ifEmpty { "?" }}, access ${tv.access}")
        appendLine("Problem: ${problemOf(tv, error)}")
        var e: Throwable? = error
        var depth = 0
        while (e != null && depth < 4) {
            appendLine((if (depth == 0) "Error: " else "Cause: ") + "${e::class.java.simpleName}: ${e.message}")
            e = e.cause?.takeIf { it !== e }
            depth++
        }
        error.stackTrace.firstOrNull { it.className.contains("streamtv") }?.let { appendLine("At: $it") }
        appendLine("TXT:")
        tv.txt.toSortedMap().forEach { (k, v) -> if (k !in PRIVATE_KEYS) appendLine("  $k=$v") }
    }.trimEnd()

    /** Keys that identify the TV or its owner; not needed for debugging pairing. */
    private val PRIVATE_KEYS = setOf("pk", "psi", "pi", "gid", "hgid", "igl", "deviceid", "serialNumber")
}
