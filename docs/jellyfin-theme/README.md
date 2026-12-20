# Hai Media "Diepte" theme for the Jellyfin web page

- The theme itself: `docs/site/jellyfin/diepte.css`, published at **https://haimedia.nl/jellyfin/diepte.css** (via `scripts/deploy-site.sh`).
- Install (once, as Jellyfin admin): Dashboard → General → Custom CSS code → replace the contents with
  `@import url("https://haimedia.nl/jellyfin/diepte.css");` → Save. Survives container updates (stored in Jellyfin's config).
  Every later change to the theme is just a deploy of the site.
- Fonts come from `https://haimedia.nl/fonts/` (CORS allowed via `docs/site/fonts/.htaccess`).
- **Since 2026-11-25: a layer on top of ElegantFin** (Hai's choice). `diepte.css` itself imports ElegantFin + the media-bar add-on + the jf12 companion, then overrides ElegantFin's colour variables (`--accentColor`, `--darkerGradientPoint`, …) with the Hai Media palette, plus fonts, the fin logo, `.detailRibbon` (ElegantFin hard-codes grey there), green play pill and the wave under detail headings. The older standalone version (on the default theme) is `diepte-standalone.css`.
- Preview: `NODE_PATH=/usr/local/lib/node_modules node docs/jellyfin-theme/preview.js <outdir> <css-file> [--player]`
  with env `HM_SERVER/HM_USER/HM_PASS` (the public demo server, `demo` / empty password, runs the same 12.4.0). It logs
  in via the API, swaps the server's own branding CSS for the given file and screenshots login, home, detail, library
  and (with `--player`) the player.
