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
| Subtitles | SubtitleTrack | app/.../playback/SubtitleTrack.kt | External .srt, embedded text stream, or picked file |
| (none) | StreamSession | app/.../playback/StreamSession.kt | Serves one video: DIRECT file or HLS remux |
| (none) | StreamPlan / DeliveryMode | core/.../stream/StreamPlan.kt | DIRECT, REMUX, REMUX_AUDIO, UNSUPPORTED |
| Now playing | NowPlaying | app/.../playback/PlaybackController.kt | What is on the TV right now |
| Updates (round button) | Updater / UpdateUi | app/.../update/Updater.kt | Stable and Experimental channels, build.json feed, install |
| Stable / Experimental | Channel | core/.../update/UpdatePlan.kt | Follows `main` / `experimental` |
