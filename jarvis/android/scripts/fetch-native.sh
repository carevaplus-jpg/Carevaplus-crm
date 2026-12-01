#!/usr/bin/env bash
# Downloads, verifies (SHA-256) and puts into place everything the wake word, offline voice and
# hand tracking need:
#   - sherpa-onnx v1.12.21 JNI + onnxruntime libraries -> app/src/main/jniLibs/{arm64-v8a,x86_64}
#     (git-ignored; the release APK packages arm64-v8a only, debug builds also x86_64)
#   - the k2-fsa gigaspeech 3.3M keyword-spotting model -> app/src/main/assets/kws/
#   - the MediaPipe hand landmarker model               -> app/src/main/assets/hand_landmarker.task
# The model files are also committed, so on a fresh checkout this normally only fetches the .so files.
# Idempotent: a file already in place with the expected SHA-256 is left alone.
# Needs: bash, curl, tar (bzip2), sha256sum.   Usage: bash scripts/fetch-native.sh
set -euo pipefail
cd "$(dirname "$0")/.."

SHERPA_TARBALL_URL="https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/sherpa-onnx-v1.12.21-android.tar.bz2"
SHERPA_TARBALL_SHA256="e7651c7ddee3c32b4d5f7cac97dd418d65d8d2ee5330a62cf36a5aa580c45215"
KWS_BASE_URL="https://huggingface.co/mobilebytesensei/sherpa-onnx-kws-zipformer-gigaspeech-3.3M/resolve/main"
HAND_URL="https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/latest/hand_landmarker.task"

JNI_DIR=app/src/main/jniLibs
ASSETS=app/src/main/assets

# "ABI/library  sha256" for each native library taken from the tarball.
NATIVE_LIBS=(
    "arm64-v8a/libsherpa-onnx-jni.so 6b8be61f0e2df0da32900782b1d32a2aebab219f6b20e59a4995cfc3023fdf73"
    "arm64-v8a/libonnxruntime.so     c7c0e6b0f9c364a4df4bfc9a3a3576b691899e96f4d9beb60f3b3a7ce4bf572c"
    "x86_64/libsherpa-onnx-jni.so    9d9658026a0155b05913ed705e2783187ca49c963a10eccd468ec8217b83ef51"
    "x86_64/libonnxruntime.so        1eda995a3d24e48492aa2e671f4b69624d32a7c227dc7e0904c433e83df1aa7e"
)
# "file  sha256" for each keyword-spotting model file.
KWS_FILES=(
    "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx 1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678"
    "decoder-epoch-12-avg-2-chunk-16-left-64.onnx      f61ebd3eed3773a44d088d53dfae92dbb6aec4839f4dcaee2d402414741663a3"
    "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx  eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c"
    "tokens.txt                                        fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53"
)
HAND_SHA256="fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"

# Downloads land in a private temporary directory, never inside the project.
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

has_sha() {  # $1 = file, $2 = expected sha256
    [ -f "$1" ] && [ "$(sha256sum "$1" | cut -d' ' -f1)" = "$2" ]
}

download() {  # $1 = url, $2 = expected sha256; prints the path of the verified download
    local dir out
    dir="$(mktemp -d "$WORK/dl.XXXXXX")"
    out="$dir/file"
    curl -fsSL --retry 3 -o "$out" "$1" >&2
    if ! has_sha "$out" "$2"; then
        echo "SHA-256 mismatch for $1 (got $(sha256sum "$out" | cut -d' ' -f1), want $2)" >&2
        exit 1
    fi
    echo "$out"
}

install_file() {  # $1 = url, $2 = destination, $3 = expected sha256
    if has_sha "$2" "$3"; then echo "ok       $2"; return; fi
    local src
    src="$(download "$1" "$3")"
    mkdir -p "$(dirname "$2")"
    mv -f "$src" "$2"
    echo "fetched  $2"
}

# --- sherpa-onnx native libraries ------------------------------------------------------------
native_ok=1
for entry in "${NATIVE_LIBS[@]}"; do
    read -r lib sha <<<"$entry"
    has_sha "$JNI_DIR/$lib" "$sha" || native_ok=0
done
if [ "$native_ok" = 1 ]; then
    echo "ok       $JNI_DIR: sherpa-onnx libraries"
else
    tarball="$(download "$SHERPA_TARBALL_URL" "$SHERPA_TARBALL_SHA256")"
    extract="$(mktemp -d "$WORK/x.XXXXXX")"
    members=()
    for entry in "${NATIVE_LIBS[@]}"; do read -r lib sha <<<"$entry"; members+=("./jniLibs/$lib"); done
    listing="$(tar -tjf "$tarball")"
    for member in "${members[@]}"; do
        if ! grep -qxF "$member" <<<"$listing"; then
            echo "The sherpa-onnx tarball has no $member (expected that path in $SHERPA_TARBALL_URL)" >&2
            exit 1
        fi
    done
    # Extract only the named members, into an empty directory, without restoring ownership.
    tar -xjf "$tarball" -C "$extract" --no-same-owner --no-same-permissions "${members[@]}"
    for entry in "${NATIVE_LIBS[@]}"; do
        read -r lib sha <<<"$entry"
        src="$extract/jniLibs/$lib"
        if ! has_sha "$src" "$sha"; then echo "SHA-256 mismatch for $lib in the tarball" >&2; exit 1; fi
        mkdir -p "$(dirname "$JNI_DIR/$lib")"
        cp -f "$src" "$JNI_DIR/$lib"
        echo "fetched  $JNI_DIR/$lib"
    done
fi

# --- keyword-spotting model ------------------------------------------------------------------
for entry in "${KWS_FILES[@]}"; do
    read -r name sha <<<"$entry"
    install_file "$KWS_BASE_URL/$name" "$ASSETS/kws/$name" "$sha"
done
[ -f "$ASSETS/kws/keywords.txt" ] || { echo "Missing $ASSETS/kws/keywords.txt (committed file)" >&2; exit 1; }

# --- hand landmarker -------------------------------------------------------------------------
install_file "$HAND_URL" "$ASSETS/hand_landmarker.task" "$HAND_SHA256"

echo "Native libraries and models are in place."
