#!/bin/bash
# ADR 0050 A3: checks a SIGNED OpenCoach build and fails when:
#   - the signature of the app or of the extension does not verify (`codesign --verify --strict`: the build is unsigned, or was changed after signing);
#   - the app's Info.plist has no flag `OpenCoachPush`, or it is not YES (a build without the push right; pass --allow-no-push to accept that one);
#   - the app has not exactly two keychain access groups, its own FIRST (`<team>.<bundle id>`: it is the default of every keychain call that names no group, so
#     the login token (TokenStore.ios.kt) would move and everyone would be signed out) and the push group (`<team>.<bundle id>.push`) second;
#   - the app has no `aps-environment`;
#   - the extension holds more than one group, or a group that is not the push group: the login token must not be readable there;
#   - the group text in either Info.plist (`OpenCoachPushGroup`, where the code gets the group from) is not that push group;
#   - the app and the extension have a different CFBundleVersion or CFBundleShortVersionString (scripts/build-number.sh sets both);
#   - with --distribution (the build that is uploaded): `aps-environment` is not `production`, or the app or the extension has `get-task-allow` with another value than false.
# The target is the .app, an .ipa, a folder holding one .ipa (an export), or an .xcarchive (with or without a trailing slash). An archive is NOT the uploaded
# build: Xcode signs again on export and turns `aps-environment` to production, so --distribution belongs on the export.
# The team id is never printed: a group is shown as `<team>.<rest>`.
# Usage: check-push-signing.sh <OpenCoach.app | OpenCoach.ipa | export folder | OpenCoach.xcarchive> [--distribution] [--allow-no-push]
set -uo pipefail

target=""
allow_no_push=0
distribution=0
for arg in "$@"; do
  case "$arg" in
    --allow-no-push) allow_no_push=1 ;;
    --distribution) distribution=1 ;;
    *) target="$arg" ;;
  esac
done
if [ -z "$target" ]; then
  echo "usage: $0 <OpenCoach.app | .ipa | export folder | .xcarchive> [--distribution] [--allow-no-push]" >&2
  exit 2
fi
# A trailing slash (tab completion of a folder) names the same thing.
while [ "${#target}" -gt 1 ] && [ "${target%/}" != "$target" ]; do target="${target%/}"; done

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# The folder or archive that holds the .app, from the target.
app=""
if [ -d "$target" ]; then
  case "$target" in
    *.xcarchive) apps=("$target"/Products/Applications/*.app); app="${apps[0]}" ;;
    *.app) app="$target" ;;
    *)
      ipas=("$target"/*.ipa)
      if [ "${#ipas[@]}" -ne 1 ] || [ ! -f "${ipas[0]}" ]; then
        echo "FAIL: $target is not an .app or an .xcarchive and holds no single .ipa" >&2
        exit 1
      fi
      target="${ipas[0]}"
      ;;
  esac
fi
case "$target" in
  *.ipa)
    if [ ! -f "$target" ]; then echo "FAIL: no .ipa at $target" >&2; exit 1; fi
    mkdir "$work/ipa"
    if ! unzip -q "$target" -d "$work/ipa" 2>/dev/null; then echo "FAIL: $target cannot be unzipped" >&2; exit 1; fi
    apps=("$work/ipa"/Payload/*.app)
    app="${apps[0]}"
    ;;
  *.app) app="$target" ;;
esac
if [ -z "$app" ] || [ ! -d "$app" ]; then
  echo "FAIL: no .app at $target" >&2
  exit 1
fi

fail=0
problem() { echo "FAIL: $*" >&2; fail=1; }
ok() { echo "ok: $*"; }
shown() { echo "<team>.${1#*.}"; }

pb() { /usr/libexec/PlistBuddy -c "Print :$2" "$1" 2>/dev/null; }

# The entitlements of a signed bundle as a plist in $2; false when it has none (unsigned, or signed without any).
entitlements() {
  codesign -d --entitlements - --xml "$1" > "$2" 2>/dev/null
  [ -s "$2" ] && pb "$2" "" >/dev/null 2>&1
}

# Whether the entitlements file $1 lets a debugger in. Xcode's distribution signature keeps the key with the value false; only absent or false passes.
debuggable() {
  local value
  value="$(pb "$1" get-task-allow)" || return 1
  [ "$value" != false ]
}

# The keychain access groups of the entitlements file $1, one per line.
groups_of() {
  local i=0 value
  while value="$(pb "$1" "keychain-access-groups:$i")"; do
    echo "$value"
    i=$((i + 1))
  done
}

app_info="$app/Info.plist"
bundle="$(pb "$app_info" CFBundleIdentifier)"
[ -n "$bundle" ] || { echo "FAIL: no CFBundleIdentifier in $app_info" >&2; exit 1; }

if codesign --verify --strict "$app" 2>/dev/null; then ok "the app's signature verifies"; else problem "the app's signature does not verify (unsigned, or changed after signing): codesign --verify --strict"; fi

flag="$(pb "$app_info" OpenCoachPush)"
if [ "$flag" = YES ]; then
  ok "flag OpenCoachPush = YES"
elif [ "$flag" = NO ] && [ "$allow_no_push" = 1 ]; then
  ok "flag OpenCoachPush = NO (a build without the push right, allowed)"
else
  problem "the flag OpenCoachPush in the app's Info.plist is '${flag:-missing}', not YES"
fi

# The extension: the one appex whose id is <bundle id>.notifications.
ext=""
for candidate in "$app"/PlugIns/*.appex; do
  [ -d "$candidate" ] || continue
  [ "$(pb "$candidate/Info.plist" CFBundleIdentifier)" = "$bundle.notifications" ] && ext="$candidate"
done
if [ -z "$ext" ]; then
  problem "no extension $bundle.notifications in $app/PlugIns"
else
  ext_info="$ext/Info.plist"
  if codesign --verify --strict "$ext" 2>/dev/null; then ok "the extension's signature verifies"; else problem "the extension's signature does not verify (unsigned, or changed after signing): codesign --verify --strict"; fi
  version_app="$(pb "$app_info" CFBundleVersion)"
  version_ext="$(pb "$ext_info" CFBundleVersion)"
  if [ -n "$version_app" ] && [ "$version_app" = "$version_ext" ]; then ok "CFBundleVersion $version_app in both"; else problem "CFBundleVersion differs: app '${version_app:-none}', extension '${version_ext:-none}'"; fi
  short_app="$(pb "$app_info" CFBundleShortVersionString)"
  short_ext="$(pb "$ext_info" CFBundleShortVersionString)"
  if [ -n "$short_app" ] && [ "$short_app" = "$short_ext" ]; then ok "CFBundleShortVersionString $short_app in both"; else problem "CFBundleShortVersionString differs: app '${short_app:-none}', extension '${short_ext:-none}'"; fi
fi

if [ "$flag" = NO ] && [ "$allow_no_push" = 1 ]; then
  [ "$fail" = 0 ] && echo "checked: no push right in this build, groups not checked"
  exit "$fail"
fi

if ! entitlements "$app" "$work/app.plist"; then
  problem "the app has no entitlements (not signed?): codesign -d --entitlements shows none"
else
  appid="$(pb "$work/app.plist" application-identifier)"
  expected_own="$appid"
  expected_push="$appid.push"
  case "$appid" in
    *."$bundle") ;;
    *) problem "application-identifier '$(shown "${appid:-none.none}")' does not end in the bundle id" ;;
  esac
  app_groups=()
  while IFS= read -r line; do app_groups+=("$line"); done < <(groups_of "$work/app.plist")
  if [ "${#app_groups[@]}" -ne 2 ]; then
    problem "the app has ${#app_groups[@]} keychain access group(s), it needs exactly two: its own first and the push group second"
  fi
  if [ "${#app_groups[@]}" -ge 1 ]; then
    if [ "${app_groups[0]}" = "$expected_own" ]; then ok "the app's first group is its own ($(shown "${app_groups[0]}"))"; else problem "the app's FIRST group is $(shown "${app_groups[0]}"), not its own $(shown "$expected_own"): the login token would move"; fi
  fi
  if [ "${#app_groups[@]}" -ge 2 ]; then
    if [ "${app_groups[1]}" = "$expected_push" ]; then ok "the app's second group is the push group"; else problem "the app's second group is $(shown "${app_groups[1]}"), not the push group $(shown "$expected_push")"; fi
  fi

  aps="$(pb "$work/app.plist" aps-environment)"
  if [ -z "$aps" ]; then
    problem "the app has no aps-environment"
  elif [ "$distribution" = 1 ]; then
    if [ "$aps" = production ]; then ok "aps-environment = production"; else problem "aps-environment is '$aps', not production: this is not the build that is uploaded (check the export, not the archive)"; fi
  else
    ok "aps-environment = $aps"
  fi
  if [ "$distribution" = 1 ]; then
    if debuggable "$work/app.plist"; then problem "the app has get-task-allow: a development signature, not a distribution one"; else ok "the app's get-task-allow is absent or false"; fi
  fi
  [ "$(pb "$app_info" OpenCoachPushGroup)" = "$expected_push" ] && ok "the app's Info.plist names the push group" || problem "OpenCoachPushGroup in the app's Info.plist is '$(shown "$(pb "$app_info" OpenCoachPushGroup)")', not the push group"

  if [ -n "$ext" ]; then
    if ! entitlements "$ext" "$work/ext.plist"; then
      problem "the extension has no entitlements (not signed?)"
    else
      ext_groups=()
      while IFS= read -r line; do ext_groups+=("$line"); done < <(groups_of "$work/ext.plist")
      if [ "${#ext_groups[@]}" -ne 1 ]; then
        problem "the extension has ${#ext_groups[@]} keychain access groups, it needs exactly one (the push group)"
      elif [ "${ext_groups[0]}" != "$expected_push" ]; then
        problem "the extension's group is $(shown "${ext_groups[0]}"), not the push group $(shown "$expected_push")"
      else
        ok "the extension has the push group only"
      fi
      if [ "$distribution" = 1 ]; then
        if debuggable "$work/ext.plist"; then problem "the extension has get-task-allow: a development signature, not a distribution one"; else ok "the extension's get-task-allow is absent or false"; fi
      fi
      [ "$(pb "$ext_info" OpenCoachPushGroup)" = "$expected_push" ] && ok "the extension's Info.plist names the push group" || problem "OpenCoachPushGroup in the extension's Info.plist is '$(shown "$(pb "$ext_info" OpenCoachPushGroup)")', not the push group"
    fi
  fi
fi

if [ "$fail" = 0 ]; then echo "checked: all good"; else echo "checked: FAILED" >&2; fi
exit "$fail"
