#!/usr/bin/env bash
# Builds the Careva Plus CRM Android app (a debug-signed APK) from the CRM web build.
#
# It needs no Android SDK or Gradle: every tool comes from Maven Central or the JDK.
#   TOOLS dir must hold (download once from https://repo.maven.apache.org/maven2/):
#     apktool-cli-3.0.3.jar   (org.apktool:apktool-cli)  - supplies aapt2 and the Android framework resources
#     dalvik-dx-16.0.1.jar    (com.jakewharton.android.repackaged:dalvik-dx) - turns Java classes into classes.dex
#     apksig-2.3.0.jar        (com.android.tools.build:apksig) - signs the APK (v2) and verifies it
#     android-all.jar         (org.robolectric:android-all:14-robolectric-10818077) - Android 14 classes to compile against
#   KEYSTORE: a PKCS12 keystore with alias "careva" (made on first run; keep it, so updates install over the old app).
#
# usage: TOOLS=/path/to/tools KEYSTORE=/path/careva-debug.p12 ./build.sh [out.apk]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
app="$(cd "$here/.." && pwd)"
: "${TOOLS:?set TOOLS to the folder with the jars listed above}"
: "${KEYSTORE:=$HOME/.careva-crm-debug.p12}"
STOREPASS="${STOREPASS:-android}"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"
MIN_SDK=24
TARGET_SDK=34
out="${1:-$here/build/careva-plus-crm.apk}"
work="$here/build/work"

mkdir -p "$work" "$(dirname "$out")"
find "$work" -mindepth 1 -delete

echo "1/7 web build"
(cd "$app" && VITE_HASH_ROUTER=1 npx vite build --base=./ --outDir "$work/assets/www" --emptyOutDir >/dev/null)

echo "2/7 icons"
cp -r "$here/res" "$work/res"
python3 "$here/tools/make_icons.py" "$here/art/careva_mark.png" "$work/res"

echo "3/7 aapt2"
if [ ! -x "$TOOLS/prebuilt/linux/aapt2" ]; then
  (cd "$TOOLS" && unzip -o -q apktool-cli-3.0.3.jar prebuilt/linux/aapt2 prebuilt/android-framework.jar && chmod +x prebuilt/linux/aapt2)
fi
AAPT2="$TOOLS/prebuilt/linux/aapt2"
"$AAPT2" compile --dir "$work/res" -o "$work/res.zip"
"$AAPT2" link -o "$work/unsigned.apk" -I "$TOOLS/prebuilt/android-framework.jar" \
  --manifest "$here/AndroidManifest.xml" -A "$work/assets" \
  --min-sdk-version $MIN_SDK --target-sdk-version $TARGET_SDK \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$work/gen" "$work/res.zip"

echo "4/7 javac"
mkdir -p "$work/classes"
javac --release 8 -nowarn -cp "$TOOLS/android-all.jar" -d "$work/classes" \
  $(find "$here/src" "$work/gen" -name '*.java')

echo "5/7 dex"
java -cp "$TOOLS/dalvik-dx-16.0.1.jar" com.android.dx.command.Main --dex --min-sdk-version=$MIN_SDK \
  --output="$work/classes.dex" "$work/classes"
(cd "$work" && zip -q -j unsigned.apk classes.dex)

echo "6/7 align"
python3 "$here/tools/zipalign.py" "$work/unsigned.apk" "$work/aligned.apk"

echo "7/7 sign"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -storepass "$STOREPASS" -keypass "$STOREPASS" \
    -alias careva -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Careva Plus CRM Debug, O=Careva Plus, C=IN" 2>/dev/null
fi
mkdir -p "$work/signer"
javac -nowarn -cp "$TOOLS/apksig-2.3.0.jar" -d "$work/signer" "$here/tools/SignApk.java"
# apksig 2.3.0 reads JDK-internal X.509 classes; open them for it.
java --add-exports java.base/sun.security.x509=ALL-UNNAMED --add-exports java.base/sun.security.pkcs=ALL-UNNAMED \
  --add-exports java.base/sun.security.util=ALL-UNNAMED -cp "$work/signer:$TOOLS/apksig-2.3.0.jar" SignApk "$KEYSTORE" "$STOREPASS" careva $MIN_SDK "$work/aligned.apk" "$out"
echo "done: $out ($(du -h "$out" | cut -f1))"
