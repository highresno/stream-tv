# Glossary

One row per concept. Code names are generic and stable. UI names can change.

| UI name | Code name | Where defined | Notes / old names |
| --- | --- | --- | --- |
| Bibliotek | Library | app/.../data/Library.kt | All films and shows found on the phone |
| Film / episode | Playable | app/.../data/Library.kt | Anything that can be played; wraps a VideoFile |
| Serie | Show | app/.../data/Library.kt | Episodes grouped by name, with seasons |
| Fortsett å se | WatchProgress | app/.../data/WatchProgress.kt | Saved position per Playable |
| TV | AirPlayReceiver | core/.../airplay/AirPlayReceiver.kt | An Apple TV found on the network |
| Koble til (PIN) | TvPairing / PairSetup | app/.../tv/TvPairing.kt | One-time pairing; result is AirPlayCredentials |
| Undertekst | SubtitleTrack | app/.../playback/SubtitleTrack.kt | External .srt, embedded text stream, or picked file |
| (none) | StreamSession | app/.../playback/StreamSession.kt | Serves one video: DIRECT file or HLS remux |
| (none) | StreamPlan / DeliveryMode | core/.../stream/StreamPlan.kt | DIRECT, REMUX, REMUX_AUDIO, UNSUPPORTED |
| Spilles nå | NowPlaying | app/.../playback/PlaybackController.kt | What is on the TV right now |
