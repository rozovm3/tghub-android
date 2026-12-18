# TGHub for Android

Unofficial Telegram client for Android, based on the official [Telegram for Android](https://github.com/DrKLO/Telegram) source, version 13.4.6.

TGHub is not affiliated with Telegram. It talks only to Telegram's servers, and to Google's push service when a build is set up
with its own Firebase project: no telemetry, crash reports or remote configuration.

## Source and licence

This repository is the source of every TGHub Android build, as the licence of the official source (GPL v2) requires.
The branch `tghub` is the official commit `4a0740dc` with TGHub's own commits on top,
one per change, each titled `TGHub: …`. Everything TGHub changes: [`4a0740dc...tghub`](https://github.com/rozovm3/tghub-android/compare/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7...tghub).

TGHub adds no `api_id`, `api_hash`, signing keys or other secrets to the repository. A build needs your own `api_id` and
`api_hash` from [my.telegram.org](https://my.telegram.org).

## Building

Android Studio or Gradle with the NDK. Copy `tghub.local.properties.example` to `tghub.local.properties`
(git-ignored), fill it in, then run `gradlew :TMessagesProj_App:assembleAfatDebug`. The APK lands in `out/`.
Build settings: [`tghub.gradle`](../tghub.gradle).

The official project's own README is [`README.md`](../README.md) in the repository root.
