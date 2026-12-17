# Glossary

One row per concept. Code names are generic and stable. UI names can change.

| UI name | Code name | Where defined | Notes / old names |
| --- | --- | --- | --- |
| Library | Library | app/.../data/Library.kt | All films and shows found on the phone |
| Movie / episode | Playable | app/.../data/Library.kt | Anything that can be played; wraps a VideoFile |
| TV show | Show | app/.../data/Library.kt | Episodes grouped by name, with seasons |
| Continue watching | WatchProgress | app/.../data/WatchProgress.kt | Saved position per Playable |
| TV | AirPlayReceiver | core/.../airplay/AirPlayReceiver.kt | An Apple TV found on the network |
| Pair (PIN) | TvPairing / PairSetup | app/.../tv/TvPairing.kt | One-time pairing; result is AirPlayCredentials |
| Pairing report | PairingReport / PairingProblem | core/.../airplay/PairingReport.kt | Why pairing failed, and copyable details for the owner to share |
| Playback report | PlaybackReport / PlaybackProblem | core/.../airplay/PlaybackReport.kt | Timeline of one TV playback (stream, TV requests, playback-info), copyable when it fails |
| TV limits | TvCapabilities / TvVideoProblem | core/.../airplay/TvCapabilities.kt | What an Apple TV model can decode (Apple TV HD: no HEVC, max 1080p) |
| Allow Access | AirPlayReceiver.Access | core/.../airplay/AirPlayReceiver.kt | The TV's AirPlay access setting, read from its TXT record |
| Subtitles | SubtitleTrack | app/.../playback/SubtitleTrack.kt | External .srt, embedded text stream, or picked file |
| (none) | StreamSession | app/.../playback/StreamSession.kt | Serves one video: DIRECT file or HLS remux |
| (none) | StreamPlan / DeliveryMode | core/.../stream/StreamPlan.kt | DIRECT, REMUX, REMUX_AUDIO, UNSUPPORTED |
| Now playing | NowPlaying | app/.../playback/PlaybackController.kt | What is on the TV right now |
| Updates (round button) | Updater / UpdateUi | app/.../update/Updater.kt | Stable and Experimental channels, build.json feed, install |
| Stable / Experimental | Channel | core/.../update/UpdatePlan.kt | Follows `main` / `experimental` |
| This phone / built-in player | PhonePlayer / PhoneState | app/.../playback/PhonePlayer.kt | Plays video on the phone with Media3 ExoPlayer |
| (none) | PhoneVideo | app/.../playback/PhonePlayer.kt | Library item or a file from "Open with" (`item` null) |
| Where to play | selectedTvId (null = this phone) | app/.../data/Settings.kt | The header button and the picker sheet; Play follows it |
| Subtitles and audio | TrackChoice | app/.../playback/PhonePlayer.kt | One subtitle or audio track in the phone player menu |
| Text size | SubtitleSize | app/.../data/Settings.kt | Small, Medium, Large for phone subtitles |
| Continue on TV | continueOnTv / handoff | app/.../ui/MainViewModel.kt | Phone player hands over to the TV at the same second |
| Next episode | UpNext / episodeAfter | app/.../ui/MainViewModel.kt | 10 s countdown after an episode ends, phone or TV |
| Picture-in-picture | inPip | app/.../MainActivity.kt | Phone video shrinks to a window when leaving the app |
