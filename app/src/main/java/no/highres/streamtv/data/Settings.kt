package no.highres.streamtv.data

import android.content.Context
import no.highres.streamtv.core.airplay.AirPlayCredentials

/** Small key-value settings: chosen TV and pairing keys per TV. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var selectedTvId: String?
        get() = prefs.getString("selected_tv", null)
        set(v) = prefs.edit().putString("selected_tv", v).apply()

    var selectedTvName: String?
        get() = prefs.getString("selected_tv_name", null)
        set(v) = prefs.edit().putString("selected_tv_name", v).apply()

    fun credentials(tvId: String): AirPlayCredentials? =
        prefs.getString("creds_$tvId", null)?.let { AirPlayCredentials.parse(it) }

    fun saveCredentials(tvId: String, creds: AirPlayCredentials?) {
        prefs.edit().apply { if (creds == null) remove("creds_$tvId") else putString("creds_$tvId", creds.serialize()) }.apply()
    }
}
