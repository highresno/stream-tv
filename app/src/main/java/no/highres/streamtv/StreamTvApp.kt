package no.highres.streamtv

import android.app.Application
import no.highres.streamtv.data.LibraryRepository
import no.highres.streamtv.data.Settings
import no.highres.streamtv.data.Tmdb
import no.highres.streamtv.data.WatchProgress
import no.highres.streamtv.playback.PlaybackController
import no.highres.streamtv.tv.TvDiscovery

/** Holds the app's single instances (no DI framework). */
class StreamTvApp : Application() {
    lateinit var settings: Settings private set
    lateinit var progress: WatchProgress private set
    lateinit var tmdb: Tmdb private set
    lateinit var library: LibraryRepository private set
    lateinit var discovery: TvDiscovery private set
    lateinit var playback: PlaybackController private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = Settings(this)
        progress = WatchProgress(this)
        tmdb = Tmdb(this, BuildConfig.TMDB_TOKEN)
        library = LibraryRepository(this, tmdb, progress)
        discovery = TvDiscovery(this)
        playback = PlaybackController(this, settings, progress)
    }

    companion object {
        lateinit var instance: StreamTvApp private set
    }
}
