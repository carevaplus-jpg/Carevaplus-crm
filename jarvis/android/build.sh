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

# Native libraries are not committed. Fetch the wake-word/voice libraries when they are missing.
if [ ! -f app/src/main/jniLibs/arm64-v8a/libsherpa-onnx-jni.so ]; then
    echo "libsherpa-onnx-jni.so is missing - fetching the native libraries (scripts/fetch-native.sh)..."
    bash scripts/fetch-native.sh
fi
# The on-phone AI engine is built separately (build-native.sh, needs the Android NDK).
if ! ls app/src/main/jniLibs/arm64-v8a/libjarvis_llama*.so >/dev/null 2>&1; then
    echo "WARNING: libjarvis_llama*.so not found in app/src/main/jniLibs/arm64-v8a." >&2
    echo "WARNING: this APK will be built WITHOUT the 'On this phone' AI brain. Run build-native.sh first to include it." >&2
fi
./gradlew :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk Jarvis-Careva.apk
echo "Built $(pwd)/Jarvis-Careva.apk"
