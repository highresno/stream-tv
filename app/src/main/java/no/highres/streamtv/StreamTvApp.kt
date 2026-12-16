package no.highres.streamtv

import android.app.Application
import no.highres.streamtv.data.LibraryRepository
import no.highres.streamtv.data.OnlineSubtitleFiles
import no.highres.streamtv.data.OpenSubtitlesClient
import no.highres.streamtv.data.RecentLinks
import no.highres.streamtv.data.SubtitleOffsets
import no.highres.streamtv.data.Settings
import no.highres.streamtv.data.Tmdb
import no.highres.streamtv.data.WatchProgress
import no.highres.streamtv.playback.PhonePlayer
import no.highres.streamtv.playback.PlaybackController
import no.highres.streamtv.tv.TvDiscovery
import no.highres.streamtv.update.ChannelDataProvider
import no.highres.streamtv.update.UpdateStore
import no.highres.streamtv.update.Updater

/** Holds the app's single instances (no DI framework). */
class StreamTvApp : Application() {
    lateinit var settings: Settings private set
    lateinit var progress: WatchProgress private set
    lateinit var tmdb: Tmdb private set
    lateinit var library: LibraryRepository private set
    lateinit var discovery: TvDiscovery private set
    lateinit var playback: PlaybackController private set
    lateinit var updater: Updater private set
    lateinit var phone: PhonePlayer private set
    lateinit var openSubtitles: OpenSubtitlesClient private set
    lateinit var onlineFiles: OnlineSubtitleFiles private set
    lateinit var recentLinks: RecentLinks private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        ChannelDataProvider.importStableData(this, UpdateStore(this))
        settings = Settings(this)
        progress = WatchProgress(this)
        tmdb = Tmdb(this, BuildConfig.TMDB_TOKEN)
        library = LibraryRepository(this, tmdb, progress)
        discovery = TvDiscovery(this)
        val offsets = SubtitleOffsets(this)
        onlineFiles = OnlineSubtitleFiles(this)
        openSubtitles = OpenSubtitlesClient(this, BuildConfig.OPENSUBTITLES_API_KEY)
        recentLinks = RecentLinks(this)
        playback = PlaybackController(this, settings, progress, offsets, onlineFiles)
        phone = PhonePlayer(this, progress, offsets)
        updater = Updater(
            this,
            isPlaying = { playback.state.value != null || phone.state.value != null },
            stopPlayback = { playback.stop(); phone.close() },
        )
        updater.onAppStart()
    }

    companion object {
        lateinit var instance: StreamTvApp private set
    }
}
