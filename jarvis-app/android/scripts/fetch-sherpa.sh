#!/usr/bin/env bash
# Fetches sherpa-onnx (the neural voices, 0.4.0) for the Android build.
# Its ONNX runtime is renamed to libsherpa-ort.so so it can sit beside the older one
# that the "Hey Jarvis" wake word uses; each library then finds its own copy.
set -euo pipefail
VER=1.13.8
SHA=633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96
APP="$(cd "$(dirname "$0")/../app" && pwd)"
OUT="$APP/sherpa"
if [ -f "$OUT/.done-$VER" ]; then echo "sherpa-onnx $VER already in place"; exit 0; fi
command -v patchelf >/dev/null || python3 -m pip install --quiet patchelf
rm -rf "$OUT"; mkdir -p "$OUT/jni" "$OUT/tmp"
curl -fsSL --retry 3 -o "$OUT/tmp/s.aar" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VER/sherpa-onnx-$VER.aar"
echo "$SHA  $OUT/tmp/s.aar" | sha256sum -c -
unzip -q "$OUT/tmp/s.aar" -d "$OUT/tmp/x"
cp "$OUT/tmp/x/classes.jar" "$OUT/sherpa-onnx.jar"
for abi in arm64-v8a x86_64; do
  d="$OUT/jni/$abi"; mkdir -p "$d"
  cp "$OUT/tmp/x/jni/$abi/libonnxruntime.so" "$d/libsherpa-ort.so"
  cp "$OUT/tmp/x/jni/$abi/libsherpa-onnx-jni.so" "$d/"
  patchelf --page-size 16384 --set-soname libsherpa-ort.so "$d/libsherpa-ort.so"
  patchelf --page-size 16384 --replace-needed libonnxruntime.so libsherpa-ort.so "$d/libsherpa-onnx-jni.so"
  if readelf -d "$d/libsherpa-onnx-jni.so" | grep -q '\[libonnxruntime.so\]'; then echo "patch failed for $abi"; exit 1; fi
done
rm -rf "$OUT/tmp"; touch "$OUT/.done-$VER"
echo "sherpa-onnx $VER ready in $OUT"
ls -la "$OUT/jni"/*
