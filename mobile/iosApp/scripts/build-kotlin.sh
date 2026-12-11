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
./gradlew :mobile-ui:embedAndSignAppleFrameworkForXcode
