#!/bin/bash
# Build Claude Persist for macOS: desktop/build/compose/binaries/main/app/Claude Persist.app
# and a .dmg beside it in dist/. Run on a Mac (hq-mac), never on a GitHub-hosted runner.
#
#   JAVA_HOME=<JDK 17+ with jpackage> ANDROID_HOME=<sdk with platforms/android-35> scripts/build-mac.sh
#
# Signing, when the Mac has what it needs (otherwise the app is ad-hoc signed:
# it runs on the Mac that built it, and elsewhere after right-click > Open):
#   MAC_SIGN_IDENTITY  "Developer ID Application: Name (TEAMID)" in the login keychain
#   MAC_NOTARY_PROFILE a notarytool keychain profile (xcrun notarytool store-credentials)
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

if [ -n "${MAC_SIGN_IDENTITY:-}" ]; then
  echo "signing with $MAC_SIGN_IDENTITY"
  # Inside out: every native library and the runtime, then the bundle, under the hardened runtime.
  find "$APP/Contents" -type f \( -name '*.dylib' -o -name '*.jnilib' -o -perm -111 \) -print0 |
    xargs -0 codesign --force --timestamp --options runtime --entitlements desktop/entitlements.plist -s "$MAC_SIGN_IDENTITY"
  codesign --force --timestamp --options runtime --entitlements desktop/entitlements.plist -s "$MAC_SIGN_IDENTITY" "$APP"
else
  echo "no MAC_SIGN_IDENTITY: ad-hoc signing (runs here; elsewhere right-click > Open, or remove the quarantine)"
  codesign --force --deep -s - "$APP"
fi
codesign --verify --deep --strict "$APP"

VERSION=${MAC_VERSION:-1.0.0}
mkdir -p dist
DMG="dist/Claude-Persist-$VERSION.dmg"
rm -f "$DMG"
STAGE=$(mktemp -d)
cp -R "$APP" "$STAGE/"
ln -s /Applications "$STAGE/Applications"
hdiutil create -quiet -volname "Claude Persist" -srcfolder "$STAGE" -ov -format UDZO "$DMG"
rm -rf "$STAGE"

if [ -n "${MAC_SIGN_IDENTITY:-}" ]; then
  codesign --force --timestamp -s "$MAC_SIGN_IDENTITY" "$DMG"
  if [ -n "${MAC_NOTARY_PROFILE:-}" ]; then
    xcrun notarytool submit "$DMG" --keychain-profile "$MAC_NOTARY_PROFILE" --wait
    xcrun stapler staple "$DMG"
  else
    echo "no MAC_NOTARY_PROFILE: signed but not notarized; Gatekeeper will still warn on other Macs"
  fi
fi
echo "built $DMG"
