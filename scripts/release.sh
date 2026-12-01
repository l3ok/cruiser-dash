#!/usr/bin/env bash
# Build, test and publish release vN to GitHub (the in-app updater picks it up).
#   scripts/release.sh 27 "What changed"
# Needs JAVA_HOME and ANDROID_HOME (or local.properties), and `gh auth login`. The APK is signed with ~/.android/debug.keystore:
# always build releases on the machine that holds that key, or Android refuses to update the installed app.
set -euo pipefail
N="${1:?usage: scripts/release.sh <number> [notes]}"
NOTES="${2:-Release $N}"
cd "$(dirname "$0")/.."
git diff --quiet && git diff --cached --quiet || { echo "Commit your changes first."; exit 1; }
./gradlew -q testDebugUnitTest assembleRelease -PappVersion="$N"
APK="cruiser-dash-v$N.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
git tag -f "v$N" && git push -q origin "v$N" --force
gh release create "v$N" "$APK" --title "v$N" --notes "$NOTES

sha256: $SHA"
echo "Published v$N ($APK)"
