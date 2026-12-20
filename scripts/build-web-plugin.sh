#!/bin/bash
# Builds the Hai Media Jellyfin plugin (web-plugin/) into a versioned zip and updates the plugin repository
# manifest that Jellyfin reads (Dashboard → Plugins → Repositories → https://haimedia.nl/jellyfin/plugin/manifest.json).
#
#   scripts/build-web-plugin.sh [version]                 # default: <Version> from the csproj, e.g. 0.1.0.0
#   REPO_DIR=… BASE_URL=… scripts/build-web-plugin.sh     # other output (the local test repository uses this)
#   Needs web-plugin/changelog/<version>.md (or CHANGELOG=… in the environment).
#
# Output: web-plugin/dist/haimedia_<version>.zip and $REPO_DIR/{haimedia_<version>.zip,manifest.json}
# (default REPO_DIR=docs/site/jellyfin/plugin, BASE_URL=https://haimedia.nl/jellyfin/plugin).
# Does NOT deploy: scripts/deploy-site.sh publishes docs/site.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJ="$ROOT/web-plugin/server/Jellyfin.Plugin.HaiMedia/Jellyfin.Plugin.HaiMedia.csproj"
DOTNET="${DOTNET:-$HOME/.dotnet/dotnet}"
TARGET_ABI="${TARGET_ABI:-12.4.0.0}"
GUID="cc8db610-3d4b-4d6b-9eec-bf08346d05b5"
VERSION="${1:-$(sed -n 's|.*<Version>\(.*\)</Version>.*|\1|p' "$PROJ" | head -1)}"
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "version must look like 0.1.0.0 (got '$VERSION')"; exit 2; }
REPO_DIR="${REPO_DIR:-$ROOT/docs/site/jellyfin/plugin}"
BASE_URL="${BASE_URL:-https://haimedia.nl/jellyfin/plugin}"
# Changelog shown in Jellyfin (Plugins → Hai Media → Revision History): web-plugin/changelog/<version>.md (required)
NOTES="$ROOT/web-plugin/changelog/$VERSION.md"
if [[ -z "${CHANGELOG:-}" ]]; then
  [[ -s "$NOTES" ]] || { echo "write $NOTES first (one '- ' line per change; shown in Jellyfin)"; exit 2; }
  CHANGELOG="$(cat "$NOTES")"
fi
DIST="$ROOT/web-plugin/dist"
OUT="$DIST/build-$VERSION"

export DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1
rm -rf "$OUT"; mkdir -p "$OUT" "$REPO_DIR"
"$DOTNET" test "$ROOT/web-plugin/server/Jellyfin.Plugin.HaiMedia.Tests" -v q --nologo | tail -2
"$DOTNET" publish "$PROJ" -c Release -o "$OUT" -p:Version="$VERSION" --nologo -v q
TS="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
python3 - "$OUT/meta.json" "$VERSION" "$TARGET_ABI" "$TS" "$CHANGELOG" "$GUID" <<'EOF'
import json, sys
path, ver, abi, ts, changelog, guid = sys.argv[1:]
json.dump({
  "category": "General", "changelog": changelog,
  "description": "Makes the Jellyfin web page feel like the Hai Media app.",
  "guid": guid, "name": "Hai Media",
  "overview": "Requests (Jellyseerr/Overseerr), home rows, logbook and per-series audio/subtitle language in the web page. Needs the File Transformation plugin.",
  "owner": "Hai Media", "targetAbi": abi, "timestamp": ts, "version": ver,
  "status": "Active", "autoUpdate": True, "imagePath": "", "assemblies": ["Jellyfin.Plugin.HaiMedia.dll"],
}, open(path, "w"), indent=2)
EOF
ZIP="$DIST/haimedia_$VERSION.zip"
rm -f "$ZIP"
(cd "$OUT" && zip -qX "$ZIP" Jellyfin.Plugin.HaiMedia.dll meta.json)
cp "$ZIP" "$REPO_DIR/"
MD5="$(md5sum "$ZIP" | cut -d' ' -f1)"
python3 - "$REPO_DIR/manifest.json" "$VERSION" "$TARGET_ABI" "$TS" "$CHANGELOG" "$GUID" "$BASE_URL/haimedia_$VERSION.zip" "$MD5" <<'EOF'
import json, os, sys
path, ver, abi, ts, changelog, guid, url, md5 = sys.argv[1:]
data = json.load(open(path)) if os.path.exists(path) else []
plugin = next((p for p in data if p.get("guid") == guid), None)
if plugin is None:
    plugin = {"guid": guid, "versions": []}
    data.append(plugin)
plugin.update({
    "name": "Hai Media",
    "description": "Makes the Jellyfin web page feel like the Hai Media app.",
    "overview": "Requests (Jellyseerr/Overseerr), home rows, logbook and per-series audio/subtitle language in the web page. Needs the File Transformation plugin (https://www.iamparadox.dev/jellyfin/plugins/manifest.json).",
    "owner": "Hai Media", "category": "General",
    "imageUrl": "https://haimedia.nl/jellyfin/plugin/hai-media.png",
})
versions = [v for v in plugin.get("versions", []) if v.get("version") != ver]
versions.insert(0, {"version": ver, "changelog": changelog, "targetAbi": abi, "sourceUrl": url, "checksum": md5, "timestamp": ts})
versions.sort(key=lambda v: [int(x) for x in v["version"].split(".")], reverse=True)
plugin["versions"] = versions
json.dump(data, open(path, "w"), indent=2)
open(path, "a").write("\n")
EOF
rm -rf "$OUT"
echo "built $ZIP (md5 $MD5) → $REPO_DIR/manifest.json"
