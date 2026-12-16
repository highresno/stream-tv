# Stream TV

Android app for personal use: plays video files from the phone on an Apple TV over AirPlay 2.
UI text in English (app/src/main/res/values/strings.xml). Talk to the owner in Norwegian.

## Commands
- Check (must pass before you finish): `./gradlew :core:test :app:assembleRelease`
- Fast loop without the Android SDK: `./gradlew -PcoreOnly :core:test`
- Run one test: `./gradlew -PcoreOnly :core:test --tests '*StreamTest*'`
- The Android SDK must be at `ANDROID_HOME` (or `local.properties`). CI builds the APK on every push.

## Workflow
- Use the `app-workflow` skill. Light lane for small changes, full lane for new features.
- Read `GLOSSARY.md` before naming anything. One concept has one name.
- Protocol, remux and subtitle logic goes in `core/` (pure JVM, unit tested). `app/` is Android and UI.
- Design tokens live in `app/.../ui/theme/Theme.kt`. Never hard-code colors or sizes in screens.

## Branches and updates
- Two channels, each its own app on the phone: `main` = Stable (`no.highres.streamtv`, "Stream TV"), `experimental` = Experimental (`no.highres.streamtv.experimental`, "Stream TV Exp"). Separate apps because Android can't install an older build over a newer one, and it keeps each channel's data apart.
- AI work goes to `experimental`. Never push to `main` unless Magnus asks.
- The first line of every commit is one plain English sentence about what Magnus will notice in the app. Commits are the release notes in the update popover.
- Rebase, never merge, so no merge commits appear.
- CI builds every push and publishes the APK plus `build.json` to the release `stable` (main) or `experimental`. The round update button reads `build.json` from there (`app/.../update/`).
- Merging to `main` only when Magnus says so: tag the old `main` as `stable-YYYYMMDD-HHMM`, merge, confirm CI builds, tell him the tag.

## Gotchas
- The repo is public. TMDB token and signing key come only from CI secrets (`TMDB_TOKEN`, `SIGNING_KEYSTORE`, `SIGNING_PASSWORD`). Never commit them.
- AirPlay code is a port of pyatv (`pyatv/protocols/airplay`). When something fails against the TV, compare with pyatv before guessing.
- HLS time 0 is film time `StreamSession.offsetSec`, a keyframe. Subtitles are shifted by it. ffmpeg seeks ~0.13 s early with B-frames, hence `-ss keyframe+0.2`.
- AirPlay calls block and cannot be cancelled. They run on the single `airplay` dispatcher in `PlaybackController`; ownership is handed over through `Attempt`, never by cancelling a job.

## Decisions
- See `docs/decisions/`. Accepted decisions are binding. If a task conflicts with one, stop and say so.
