package no.highres.streamtv.data

import android.content.Context
import no.highres.streamtv.core.airplay.AirPlayCredentials

/** Subtitle text size in the phone player; [scale] multiplies the default size. */
enum class SubtitleSize(val scale: Float) { SMALL(0.8f), MEDIUM(1f), LARGE(1.3f) }

/** Small key-value settings: chosen TV (null = this phone), pairing keys per TV, player options. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var selectedTvId: String?
        get() = prefs.getString("selected_tv", null)
        set(v) = prefs.edit().putString("selected_tv", v).apply()

    var selectedTvName: String?
        get() = prefs.getString("selected_tv_name", null)
        set(v) = prefs.edit().putString("selected_tv_name", v).apply()

    var subtitleSize: SubtitleSize
        get() = runCatching { SubtitleSize.valueOf(prefs.getString("subtitle_size", null)!!) }.getOrDefault(SubtitleSize.MEDIUM)
        set(v) = prefs.edit().putString("subtitle_size", v.name).apply()

    fun credentials(tvId: String): AirPlayCredentials? =
        prefs.getString("creds_$tvId", null)?.let { AirPlayCredentials.parse(it) }

    fun saveCredentials(tvId: String, creds: AirPlayCredentials?) {
        prefs.edit().apply { if (creds == null) remove("creds_$tvId") else putString("creds_$tvId", creds.serialize()) }.apply()
    }
}
