# Hai Media for Web (Jellyfin plugin)

Makes the Jellyfin web page feel like the Hai Media app. Server plugin `Jellyfin.Plugin.HaiMedia` (Jellyfin 12.4,
net10.0, GPL-3.0) + browser modules. Contract: `docs/briefs/2026-11-25-web-plugin-contract.md`.

## Install (server owner)
1. **Dependency:** Dashboard → Plugins → Repositories → add `https://www.iamparadox.dev/jellyfin/plugins/manifest.json`,
   install **File Transformation** (it injects our scripts into jellyfin-web's `index.html` without touching files).
2. Add the repository `https://haimedia.nl/jellyfin/plugin/manifest.json`, install **Hai Media**, restart the server.
3. Dashboard → Plugins → Hai Media: Jellyseerr/Overseerr URL + API key ("Test connection"), feature toggles.
   The status box says whether File Transformation was found. Users reload the web page afterwards.
   Seerr users are matched by Jellyfin user id (Seerr's user list); unmatched users get a clear 403.

## Layout
- `server/Jellyfin.Plugin.HaiMedia/` — plugin: `/HaiMedia/Config`, `/HaiMedia/Seerr/{**path}` (allow-listed proxy,
  API key stays on the server, `X-Api-User` = mapped Seerr user), `/HaiMedia/web/<file>` (embedded files from `web/`),
  `/HaiMedia/Status` + `/HaiMedia/SeerrTest` (admin), settings page, index.html injection (`Injection/`).
- `server/Jellyfin.Plugin.HaiMedia.Tests/` — xunit: path allow-list, user mapping, injection.
- `web/` — `hm-core.js` (window.HaiMedia), `hm.css`, `hm-series-tracks.js`, `hm-demo.js` (only with "Demo page" on);
  every `hm-<id>.js` is a module, loaded by the core when feature `<id>` (kebab → camel: `series-tracks` →
  `seriesTracks`) is on; `hm-<id>.css` is loaded with it.
- `dev/test/` — unit tests for the pure logic in the modules (`node --test web-plugin/dev/test/*.test.js`).

## Build / release
`scripts/build-web-plugin.sh [0.1.1.0]` runs the tests, builds `web-plugin/dist/haimedia_<v>.zip` and updates
`docs/site/jellyfin/plugin/{zip,manifest.json}` (MD5 checksum, targetAbi 12.4.0.0).
Bump the version for every release, otherwise Jellyfin won't offer the update.

## Audio/subtitle language per series
Stored in the user's DisplayPreferences (`haimedia-series-tracks`, client `haimedia`,
`CustomPrefs[<seriesId without dashes>] = "a=<lang>;s=<lang|off>"`), shared with the Android app. jellyfin-web has no
playback hooks, so `hm-series-tracks.js` works on the network layer: episode item responses get their
`Default*StreamIndex` set (the episode page's pickers show the choice), and `PlaybackInfo` calls without explicit
tracks get the indexes in the request and the response (series Play, Next up, autoplay). Changes on the episode page or
in the player (seen in the `/Sessions/Playing` reports) are saved for the series.
