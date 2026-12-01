#!/usr/bin/env bash
# Builds Jarvis-Careva.apk (signed release) with Gradle.
# Needs: JDK 17+, ANDROID_HOME (or local.properties with sdk.dir), and the signing keystore
#   (JARVIS_KEYSTORE, default ~/.jarvis-android.keystore; alias "jarvis").
#   ANDROID_HOME=~/Android/Sdk JARVIS_KEYSTORE=~/.jarvis-android.keystore bash build.sh
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -f local.properties ] && [ -n "${ANDROID_HOME:-}" ]; then echo "sdk.dir=$ANDROID_HOME" > local.properties; fi
KEYSTORE="${JARVIS_KEYSTORE:-$HOME/.jarvis-android.keystore}"
[ -f "$KEYSTORE" ] || { echo "Signing keystore not found: $KEYSTORE (set JARVIS_KEYSTORE)" >&2; exit 1; }
export JARVIS_KEYSTORE="$KEYSTORE"
./gradlew :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk Jarvis-Careva.apk
echo "Built $(pwd)/Jarvis-Careva.apk"
