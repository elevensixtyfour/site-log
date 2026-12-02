#!/bin/zsh
# Publishes releases/SiteLog-v<version>.apk to Open Updater (app id "site-log"), where the
# in-app updater looks for it. Needs ~/.config/open-updater/config.json.
# Usage: scripts/publish-release.sh "What's new in this version"
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
APK="releases/SiteLog-v$VER.apk"
[[ -f "$APK" ]] || { echo "Missing $APK - run ./gradlew exportApk first"; exit 1; }
NOTES="${1:-Site Log $VER}"
node ../open-updater/scripts/ou-publish.mjs --app site-log --tag "v$VER" --name "Site Log $VER" --notes "$NOTES" "$APK"
