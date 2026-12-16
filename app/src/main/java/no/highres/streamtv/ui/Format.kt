package no.highres.streamtv.ui

import android.content.Context
import no.highres.streamtv.R
import kotlin.math.roundToInt

/** "1 h 52 min" or "48 min". */
fun Context.hoursMinutes(sec: Double): String {
    val total = (sec / 60).roundToInt().coerceAtLeast(0)
    val h = total / 60
    val m = total % 60
    return if (h > 0) getString(R.string.dur_hm, h, m) else getString(R.string.dur_m, m)
}

/** "1:02:03" or "4:05". */
fun clock(sec: Double): String {
    val s = sec.roundToInt().coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val x = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x)
}
