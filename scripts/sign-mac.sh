#!/bin/bash
# Signs with Developer ID, notarizes and staples the Mac app or its disk image, the way suslik-mac does:
# from the signing keychain on the Mac builder.
#
#   APPLE_TEAM_ID=<team> scripts/sign-mac.sh "path/to/Claude Persist.app" | path/to/Claude-Persist.dmg
#
# ~/.suslik-signing/signing.env (or $SIGNING_ENV) lives on that Mac, never in the repo, and names
# SIGNING_KEYCHAIN, SIGNING_KEYCHAIN_PASSWORD_FILE and NOTARY_PROFILE. The keychain is unlocked and searched only
# while this runs, under the same lock suslik-mac's jobs take. Succeeds only when Gatekeeper answers
# "source=Notarized Developer ID".
set -euo pipefail
set +x

TARGET="${1:?usage: sign-mac.sh path/to/app|dmg}"
: "${APPLE_TEAM_ID:?set APPLE_TEAM_ID}"
[ -e "$TARGET" ] || { echo "sign-mac: no $TARGET" >&2; exit 1; }
HERE="$(cd "$(dirname "$0")" && pwd)"
ENTITLEMENTS="$HERE/../desktop/entitlements.plist"

# A launchd daemon (a CI runner) is outside the login session, where codesign finds no valid identity.
if [ "${SIGN_IN_SESSION:-}" != 1 ] && [ "$(launchctl managername 2>/dev/null)" = System ]; then
  exec sudo -n launchctl asuser "$(id -u)" sudo -n -u "$(id -un)" env SIGN_IN_SESSION=1 HOME="$HOME" PATH="$PATH" \
    APPLE_TEAM_ID="$APPLE_TEAM_ID" ${SIGNING_ENV:+SIGNING_ENV="$SIGNING_ENV"} "$BASH" "$HERE/sign-mac.sh" "$TARGET"
fi

ENV_FILE="${SIGNING_ENV:-$HOME/.suslik-signing/signing.env}"
[ -f "$ENV_FILE" ] || { echo "sign-mac: the signing env file is missing on this Mac" >&2; exit 1; }
. "$ENV_FILE"
: "${SIGNING_KEYCHAIN:?not set in the signing env file}" "${SIGNING_KEYCHAIN_PASSWORD_FILE:?not set in the signing env file}" "${NOTARY_PROFILE:?not set in the signing env file}"
KC="$SIGNING_KEYCHAIN"

# One signer at a time: every job on the Mac shares one keychain search list.
exec 9>"$(dirname "$ENV_FILE")/lock"
python3 -c 'import fcntl; fcntl.flock(9, fcntl.LOCK_EX)'

saved_list=$(security list-keychains -d user | tr -d '" ')
work="$(mktemp -d -t claude-persist-sign)"
restore() {
  # shellcheck disable=SC2086
  if [ -n "$saved_list" ]; then security list-keychains -d user -s $saved_list || true
  else defaults delete com.apple.security DLDBSearchList 2>/dev/null || true; fi
  security lock-keychain "$KC" || true
  rm -rf "$work"
}
trap restore EXIT

security unlock-keychain -p "$(cat "$SIGNING_KEYCHAIN_PASSWORD_FILE")" "$KC"
# shellcheck disable=SC2086
security list-keychains -d user -s "$KC" $saved_list
ID=$(security find-identity -v -p codesigning "$KC" | grep "Developer ID Application" | grep "($APPLE_TEAM_ID)" | head -1 | sed -E 's/.*"(.*)"/\1/' || true)
[ -n "$ID" ] || { echo "sign-mac: no Developer ID Application identity for the team in the signing keychain" >&2; exit 1; }

sign() { codesign --force --timestamp --keychain "$KC" --sign "$ID" "$@"; }
sign_code() { sign --options runtime --entitlements "$ENTITLEMENTS" "$@"; }
is_macho() { file -b "$1" | grep -q Mach-O; }

# The notary also looks inside jars, so a Mac library packed in one is signed there.
sign_jar() {
  local jar="$1" dir="$work/jar" name
  unzip -Z1 "$jar" | grep -E '\.(dylib|jnilib)$' > "$work/names" || return 0
  rm -rf "$dir"; mkdir "$dir"
  while IFS= read -r name; do
    unzip -q -o "$jar" "$name" -d "$dir"
    is_macho "$dir/$name" || continue
    sign --options runtime "$dir/$name"
    (cd "$dir" && zip -q "$jar" "$name")
  done < "$work/names"
}

TARGET="$(cd "$(dirname "$TARGET")" && pwd)/$(basename "$TARGET")"
case "$TARGET" in
  *.dmg)
    sign "$TARGET"
    codesign --verify --strict "$TARGET"
    upload="$TARGET" ;;
  *)
    # Inside out: libraries in jars, every loose library and tool, the Java runtime, then the app.
    while IFS= read -r -d '' f; do sign_jar "$f"; done < <(find "$TARGET/Contents" -type f -name '*.jar' -print0)
    while IFS= read -r -d '' f; do
      if is_macho "$f"; then sign_code "$f"; fi
    done < <(find "$TARGET/Contents" -type f \( -name '*.dylib' -o -name '*.jnilib' -o -perm -100 \) -print0)
    sign_code "$TARGET/Contents/runtime"
    sign_code "$TARGET"
    codesign --verify --deep --strict "$TARGET"
    ditto -c -k --keepParent "$TARGET" "$work/app.zip"
    upload="$work/app.zip" ;;
esac

rc=0
xcrun notarytool submit "$upload" --keychain-profile "$NOTARY_PROFILE" --keychain "$KC" \
  --wait --timeout 30m --output-format json > "$work/result.json" || rc=$?
field() { plutil -extract "$1" raw -o - "$work/result.json" 2>/dev/null || true; }
if [ "$(field status)" != Accepted ]; then
  echo "sign-mac: Apple's notary service answered '$(field status)' (notarytool exit $rc)" >&2
  cat "$work/result.json" >&2
  id=$(field id)
  if [ -n "$id" ]; then xcrun notarytool log "$id" --keychain-profile "$NOTARY_PROFILE" --keychain "$KC" >&2 || true; fi
  exit 1
fi

xcrun stapler staple -q "$TARGET"
xcrun stapler validate -q "$TARGET"
case "$TARGET" in
  *.dmg) verdict=$(spctl -a -t open --context context:primary-signature -vv "$TARGET" 2>&1) || { echo "$verdict" >&2; exit 1; } ;;
  *) verdict=$(spctl -a -t exec -vv "$TARGET" 2>&1) || { echo "$verdict" >&2; exit 1; } ;;
esac
echo "$verdict"
case "$verdict" in *"source=Notarized Developer ID"*) ;; *) echo "sign-mac: Gatekeeper does not call it Notarized Developer ID" >&2; exit 1 ;; esac
