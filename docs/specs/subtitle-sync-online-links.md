# Subtitle sync, subtitles from OpenSubtitles, and playing links

## Spec
Prototype: none; decided in the grill-me session in the project thread (16 Dec 2026). Research: "Stream TV: undertekster og URL-avspilling".

Acceptance criteria:
- [x] "Sync subtitles" in the phone player's Subtitles menu (when a subtitle is on) and on the TV remote screen.
- [x] Panel does not pause playback and sits at the top on the phone, away from the subtitles.
- [x] "I just heard this line": pick a line with the arrows, tap when it is spoken; the offset makes that line start now.
- [x] Earlier / Later: 100 ms a tap; held, it repeats and speeds up (250 ms, then 1 s). Plus −1 s / +1 s and Reset.
- [x] Offset shown in words ("0.35 s later"), never just a sign.
- [x] Offset saved per video and subtitle; restored when the video is played again, on phone and TV.
- [x] Phone: offset applied about 0.6 s after the last change (short reload at the same second).
- [x] TV: offset applied by restarting the stream at the same second about 1.5 s after the last change.
- [x] Embedded text subtitles can be synced: copied out to a file the first time.
- [x] "Find subtitles online" in the film sheet, the phone player menu and the TV remote.
- [x] Results: exact file-hash matches first (marked "Made for this file"), then Norwegian, then English, then most downloaded.
- [x] One tap downloads and selects; downloaded subtitles stay with the video for next time.
- [x] Sign-in form appears only when downloading without an account; shows downloads left today after a download.
- [x] æøå: subtitle files are decoded as UTF-8, else Windows-1252 (existing `Subtitles.decode`).
- [x] API key only from the CI secret `OPENSUBTITLES_API_KEY`; nothing secret in the repo.
- [x] Link icon in the library header opens "Play a video link": paste field, Paste button, last 5 links with resume time.
- [x] "Share → Stream TV" from a browser, and opening video links (VIEW http/https) play the link.
- [x] Links play where Play points; on the TV only MP4/M4V/MOV and .m3u8 (Apple TV fetches them itself), else on the phone with a message.
- [x] Link positions are remembered; links stay out of the library and Continue watching.

Out of scope:
- Extracting video from web pages (WebView sniffing, yt-dlp), DRM, Google Cast.
- Two-point drift sync and automatic (audio based) sync.
- Subtitles for links on the TV.

Logic the prototype does not show:
- Media3 1.12's `SubtitleConfiguration.timeOffsetUs` is not used: Jellyfin's FFmpeg decoder exists only up to Media3 1.9 (ADR 0003 keeps them in step). Cues are shifted in our own WebVTT instead.
- The TV reads subtitles only when a stream starts (one VOD WebVTT segment), hence the restart.
- OpenSubtitles wants query parameters lower case and sorted; tokens are renewed after 20 h or on a 401.

## Plan
Files to touch:
- core: `subtitle/SubtitleSync.kt`, `subtitle/OnlineSubtitles.kt` (API parsing, ranking, OSHash), `link/Links.kt`, tests in `SubtitleFeaturesTest`.
- app data: `SubtitleOffsets`, `RecentLinks`, `OpenSubtitles` (client + downloaded files), `Library.kt` (link as Playable).
- app playback: `PhonePlayer` (offset, reload, embedded copy-out, add subtitle, links), `PlaybackController` (offset restart, add subtitle, link to TV), `SubtitleTrack.Downloaded`.
- app ui: `components/SyncPanel`, `screens/OnlineSheets` (find + link sheets), `SubtitleFinder`, wiring in `MainViewModel`, `App`, menus and header.

Reused from the app:
- `Subtitles.decode/parse/toWebVtt`, `SubtitleLoader.extract`, `Sheet`, `OptionRow`, `PrimaryButton`, `SecondaryButton`, `RoundIconButton`, `WatchProgress`, `StreamSession` restart path.

Check per step:
1. `./gradlew -PcoreOnly :core:test`
2. `./gradlew :core:test :app:assembleRelease`

Risks:
- Not tested on a real Apple TV or with a real OpenSubtitles key from this environment.
- Phone reload on offset change shows a brief stall.
