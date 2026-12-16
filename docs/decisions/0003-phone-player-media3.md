# 0003 Phone player on Media3 ExoPlayer with FFmpeg audio

Status: Accepted (16 Dec 2026)

Context: The owner wants to watch videos on the phone too, as a minimal player that can grow. Candidates were Media3 ExoPlayer, libVLC and mpv-android.
Decision: The phone player uses Media3 ExoPlayer (Apache 2.0) with Jellyfin's prebuilt FFmpeg audio decoder (`org.jellyfin.media3:media3-ffmpeg-decoder`, used only when the phone has no decoder for DTS, AC-3, TrueHD and similar). Video stays on the phone's hardware decoders. External and picked .srt files are added as WebVTT made by `core` (same charset handling as the TV path); embedded subtitles are read by ExoPlayer itself.
Why: Media3 was already in the app, fits Compose, plays MKV and text subtitles natively, and adds ~1.5 MB per ABI. libVLC adds 30-60 MB and its own UI; mpv has no maintained library package.
Consequences: Keep `ffmpegDecoder` in step with `media3` in `gradle/libs.versions.toml` (Jellyfin's version = the Media3 version it was built for). Video codecs the phone can't decode (rare: e.g. old MPEG-4 ASP on some phones) won't play on the phone.
