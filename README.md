# Hai Media

A Jellyfin player for Android phones, tablets and Android TV, built with Kotlin, Jetpack Compose and Media3.

The player comes first: Hai Media plays as many files as possible directly from your Jellyfin server, so the server
doesn't have to convert them.

[Get it on Google Play](https://play.google.com/store/apps/details?id=nl.haidonovan.haimedia) ·
[Website](https://haimedia.nl) · [Report a problem or idea](../../issues)

## What it does

- **Two playback engines.** Media3 (hardware decoding, HDR10/HLG/Dolby Vision, audio passthrough) and libmpv for the
  long tail. If one can't play a file, the other takes over before the server has to transcode.
- **Dolby Vision profile 7 to 8.1** conversion in the app, so UHD Blu-ray rips play directly on devices with a
  profile 8 decoder.
- **Subtitles** with full ASS/SSA styling (libass), sync per show, and your own size and colours.
- **Languages per series**, remembered on the server, so every next episode follows.
- **Android TV** with D-pad navigation everywhere, frame-rate matching and custom home rows.
- **Chromecast**: 4K, HEVC and HDR to devices that can play them, with an automatic fallback.
- **Downloads** for offline viewing (original or a smaller version).
- **Jellyseerr / Overseerr requests**, with a notification when something you requested is ready.
- **Admin tools** for server owners: now playing with remote control, statistics, users and library clean-up.
- **Hai Media for Web**: an optional Jellyfin server plugin (in `web-plugin/`) that brings the home page, requests
  and logbook to Jellyfin's own web app. Plugin repository: `https://haimedia.nl/jellyfin/plugin/manifest.json`

## Building

You need JDK 21 and the Android SDK with platform 37.

```
./gradlew assemblePlayDebug      # the Google Play variant
./gradlew assembleDirectDebug    # the variant with a built-in updater (off unless haimedia.updateUrl is set)
./gradlew testPlayDebugUnitTest  # unit tests
```

The web plugin builds with the .NET 10 SDK (`web-plugin/server`); its browser modules are plain JavaScript in
`web-plugin/web` and must keep working in Chromium 85 (Samsung TVs).

## Feedback

Bugs and ideas are welcome as [issues](../../issues). In the app you can also use Me → Send feedback, which fills in
the app, device and server versions for you.

## Licence

Hai Media is free software under the [GNU General Public License v3.0](LICENSE). It uses open-source libraries
(Media3, the Jellyfin Kotlin SDK, libmpv, the Jellyfin FFmpeg decoder, libass and others) and a few Google Play
services libraries for Chromecast and ratings; the full list with licences is in the app under
Me → Settings → About → Open-source licences, and in `app/src/main/assets/licenses/`.

"Jellyfin" is a trademark of the Jellyfin project. Hai Media is an independent app and is not affiliated with it.
