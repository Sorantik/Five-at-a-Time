#!/usr/bin/env bash
# Build Five at a Time APK without Gradle.
# Signs with ../.five-at-a-time.keystore (created on first run; KEEP it —
# every update must use the same key or Android refuses to install over the
# old version and saved data is lost). Output: ../FiveAtATime-v1.4.apk
# (plain filename, keep .apk so Android recognises the download).
set -euo pipefail
cd "$(dirname "$0")"

TOOLCHAIN="$PWD/../../../proactivity/shiftquick-apk/toolchain"
export JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk-17.0.21.1+2}"
export ANDROID_HOME="${ANDROID_HOME:-$TOOLCHAIN/android-sdk}"
export PATH="$JAVA_HOME/bin:$PATH"

BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
KEYSTORE="../.five-at-a-time.keystore"
OUT="../FiveAtATime-v1.4.apk"
BUILD=build

if [ ! -f res/mipmap-xxxhdpi/ic_launcher.png ]; then
  python3 make_icon.py
fi

rm -rf "$BUILD" && mkdir -p "$BUILD/classes" "$BUILD/dex"

"$BT/aapt2" compile --dir res -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml "$BUILD/res.zip"

"$JAVA_HOME/bin/javac" -encoding UTF-8 -cp "$ANDROID_JAR" -d "$BUILD/classes" \
  $(find src -name '*.java')
"$BT/d8" --lib "$ANDROID_JAR" --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

(cd "$BUILD/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" \
    -alias ${KEYSTORE_PASSWORD:-change-me} -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass ${KEYSTORE_PASSWORD:-change-me} -keypass ${KEYSTORE_PASSWORD:-change-me} \
    -dname "CN=Five at a Time"
  echo "Created signing keystore: $KEYSTORE (keep it for updates)"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:${KEYSTORE_PASSWORD:-change-me} \
  --key-pass pass:${KEYSTORE_PASSWORD:-change-me} --out "$OUT" "$BUILD/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT"
"$BT/aapt2" dump badging "$OUT"
ls -lh "$OUT"
