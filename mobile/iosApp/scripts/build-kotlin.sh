#!/bin/bash
# Builds the Kotlin framework (GarminCoachKit) for the SDK and configuration Xcode is building.
# Xcode does not read your shell profile, so find a JDK the way a terminal would.
set -euo pipefail

if [ -z "${JAVA_HOME:-}" ]; then
  for candidate in "$HOME/.sdkman/candidates/java/current" "$(/usr/libexec/java_home 2>/dev/null || true)" /opt/homebrew/opt/openjdk; do
    if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then export JAVA_HOME="$candidate"; break; fi
  done
fi
if [ -z "${JAVA_HOME:-}" ]; then
  echo "error: no JDK found. Set JAVA_HOME in Xcode (scheme environment) or install a JDK." >&2
  exit 1
fi

cd "$SRCROOT/.."
if [ "${CONFIGURATION:-}" = "Release" ]; then
  # The release link of the Kotlin/Native framework needs more heap than the 2 GB in gradle.properties: the first
  # Product > Archive ran out of Java heap (2026-12-14), as the full mobile build did before (retros 026, 027).
  ./gradlew -Dorg.gradle.jvmargs="-Xmx6g -Dfile.encoding=UTF-8" --max-workers=1 :mobile-ui:embedAndSignAppleFrameworkForXcode
else
  ./gradlew :mobile-ui:embedAndSignAppleFrameworkForXcode
fi
