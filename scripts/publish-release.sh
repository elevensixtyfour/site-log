#!/bin/zsh
# Publishes releases/SiteLog-v<version>.apk as a GitHub release (tag v<version>), with the user guide
# attached as PDF and Word. The in-app updater reads GitHub's latest release. Needs the gh CLI, signed in.
# Push the release commit first. Usage: scripts/publish-release.sh "What's new in this version"
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
APK="releases/SiteLog-v$VER.apk"
[[ -f "$APK" ]] || { echo "Missing $APK - run ./gradlew exportApk first"; exit 1; }
NOTES="${1:-Site Log $VER}"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
cp "docs/Site Log User Guide.pdf" "$TMP/Site-Log-User-Guide.pdf"
cp "docs/Site Log User Guide.docx" "$TMP/Site-Log-User-Guide.docx"
gh release create "v$VER" "$APK" "$TMP/Site-Log-User-Guide.pdf" "$TMP/Site-Log-User-Guide.docx" \
  --repo elevensixtyfour/site-log --target main --title "Site Log $VER" --notes "$NOTES"
