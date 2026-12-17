#!/bin/bash
# Build Claude Persist for macOS: desktop/build/compose/binaries/main/app/Claude Persist.app
# and a .dmg beside it in dist/. Run on a Mac (hq-mac), never on a GitHub-hosted runner.
#
#   JAVA_HOME=<JDK 17+ with jpackage> ANDROID_HOME=<sdk with platforms/android-35> scripts/build-mac.sh
#
# APPLE_TEAM_ID=<team> signs it with Developer ID and notarizes it (scripts/sign-mac.sh), so it opens on any Mac.
# Without it the app is ad-hoc signed: it runs here, and elsewhere only after "Open Anyway".
# MAC_VERSION sets the version (default 1.0.0; macOS wants 1 or more as its first number).
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17 or newer (it needs jpackage)}"
: "${ANDROID_HOME:?set ANDROID_HOME: Gradle configures the Android modules too}"
GRADLE=${GRADLE:-gradle}
export PATH="$JAVA_HOME/bin:$PATH"

"$GRADLE" --no-daemon -q :desktop:createDistributable
APP="desktop/build/compose/binaries/main/app/Claude Persist.app"
[ -d "$APP" ] || { echo "no app at $APP" >&2; exit 1; }

# The app is notarized before it goes into the image, so it opens offline too.
if [ -n "${APPLE_TEAM_ID:-}" ]; then
  scripts/sign-mac.sh "$APP"
else
  echo "no APPLE_TEAM_ID: ad-hoc signing"
  codesign --force --deep -s - "$APP"
  codesign --verify --deep --strict "$APP"
fi

VERSION=${MAC_VERSION:-1.0.0}
mkdir -p dist
DMG="dist/Claude-Persist-$VERSION.dmg"
rm -f "$DMG"
STAGE=$(mktemp -d)
ditto "$APP" "$STAGE/$(basename "$APP")"
ln -s /Applications "$STAGE/Applications"
hdiutil create -quiet -volname "Claude Persist" -srcfolder "$STAGE" -ov -format UDZO "$DMG"
rm -rf "$STAGE"

if [ -n "${APPLE_TEAM_ID:-}" ]; then scripts/sign-mac.sh "$DMG"; fi
echo "built $DMG"
