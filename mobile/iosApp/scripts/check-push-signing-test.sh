#!/bin/bash
# check-push-signing.sh against made-up bundles with an ad-hoc signature (#310): a few seconds, no Xcode build, no
# certificate, a made-up team. A Mac only (codesign, PlistBuddy).
#   mobile/iosApp/scripts/check-push-signing-test.sh     exit 0 = every case as expected, 1 = not
set -uo pipefail

CHECK="$(cd "$(dirname "$0")" && pwd)/check-push-signing.sh"
S=$(mktemp -d)
trap 'rm -rf "$S"' EXIT
failed=0
ID=org.example.coach OWN=MADEUP0000.org.example.coach
PUSH=$OWN.push

plist() { # <file> <body>
  printf '<?xml version="1.0" encoding="UTF-8"?>\n<plist version="1.0"><dict>%s</dict></plist>\n' "$2" > "$1"
}
info() { # <bundle folder> <bundle id> <executable> <version>
  cp /usr/bin/true "$1/$3"
  plist "$1/Info.plist" "<key>CFBundleIdentifier</key><string>$2</string><key>CFBundleExecutable</key><string>$3</string>
    <key>CFBundleVersion</key><string>$4</string><key>CFBundleShortVersionString</key><string>1.2.3</string>
    <key>OpenCoachPush</key><string>YES</string><key>OpenCoachPushGroup</key><string>$PUSH</string>"
}
debug_key() { [ -z "$1" ] || echo "<key>get-task-allow</key><$1/>"; } # "", true or false
groups() { local g; for g in "$@"; do echo "<string>$g</string>"; done; }

# A bundle that passes with --distribution; each case changes one thing before the build.
defaults() {
  app_debug=false ext_debug=false aps=production ext_version=7 signed=1
  app_groups=("$OWN" "$PUSH") ext_groups=("$PUSH")
}
build() {
  A="$S/Coach.app"; X="$A/PlugIns/Notifications.appex"
  rm -rf "$A"; mkdir -p "$X"
  info "$A" "$ID" Coach 7
  info "$X" "$ID.notifications" Notifications "$ext_version"
  plist "$S/app.entitlements" "<key>application-identifier</key><string>$OWN</string><key>aps-environment</key><string>$aps</string>
    <key>keychain-access-groups</key><array>$(groups "${app_groups[@]}")</array>$(debug_key "$app_debug")"
  plist "$S/ext.entitlements" "<key>application-identifier</key><string>$OWN.notifications</string>
    <key>keychain-access-groups</key><array>$(groups "${ext_groups[@]}")</array>$(debug_key "$ext_debug")"
  if [ "$signed" = 0 ]; then
    codesign --remove-signature "$A/Coach"; codesign --remove-signature "$X/Notifications"
    return
  fi
  # The extension first: the app's signature seals it.
  codesign -f -s - --entitlements "$S/ext.entitlements" "$X" 2>"$S/sign.log" \
    && codesign -f -s - --entitlements "$S/app.entitlements" "$A" 2>"$S/sign.log" \
    || { echo "WRONG cannot sign the made-up bundle: $(cat "$S/sign.log")"; exit 1; }
}
expect() { # <case> <expected exit> <a line the output has> <args...>
  local name=$1 want=$2 line=$3 out rc; shift 3
  build
  out=$("$CHECK" "$A" "$@" 2>&1); rc=$?
  if [ "$rc" = "$want" ] && grep -qF -- "$line" <<<"$out"; then
    echo "ok    $name"
  else
    echo "WRONG $name: exit $rc, want $want with '$line'"; echo "$out" | sed 's/^/        /'; failed=1
  fi
  defaults
}

defaults
expect "all good, get-task-allow false (Xcode's distribution signature)" 0 "checked: all good" --distribution
app_debug="" ext_debug=""; expect "all good, get-task-allow absent" 0 "checked: all good" --distribution
app_debug=true;            expect "get-task-allow true in the app" 1 "FAIL: the app has get-task-allow" --distribution
ext_debug=true;            expect "get-task-allow true in the extension" 1 "FAIL: the extension has get-task-allow" --distribution
app_debug=true ext_debug=true aps=development
expect "a development build without --distribution" 0 "checked: all good"
aps=development;           expect "aps-environment development with --distribution" 1 "FAIL: aps-environment is 'development'" --distribution
ext_groups=("$PUSH" "$OWN"); expect "a second group in the extension" 1 "FAIL: the extension has 2 keychain access groups" --distribution
ext_groups=("$OWN");       expect "the login token's group in the extension" 1 "FAIL: the extension's group is" --distribution
app_groups=("$PUSH" "$OWN"); expect "the push group first in the app" 1 "FAIL: the app's FIRST group is" --distribution
ext_version=8;             expect "different versions" 1 "FAIL: CFBundleVersion differs" --distribution
signed=0;                  expect "an unsigned bundle" 1 "FAIL: the app's signature does not verify" --distribution

# The team is not in what the script prints, also not when it fails.
app_groups=("$PUSH" "$OWN"); build; defaults
out=$("$CHECK" "$A" --distribution 2>&1)
if ! grep -q "FAIL:" <<<"$out"; then echo "WRONG the check did not run, so its output says nothing about the team"; failed=1
elif grep -q MADEUP0000 <<<"$out"; then echo "WRONG the output shows the team"; failed=1
else echo "ok    the output does not show the team"; fi

[ $failed = 0 ] && echo "check-push-signing-test: every case as expected"
exit $failed
