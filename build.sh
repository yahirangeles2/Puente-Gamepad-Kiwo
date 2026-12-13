#!/bin/bash
# Compila Puente Gamepad Kiwo con herramientas directas del SDK (sin Gradle).
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/android-sdk/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-$HOME/workspace/android-sdk}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
OUT_DIR="$HOME/workspace/your_files/puente-gamepad-kiwo"
mkdir -p build/gen build/classes build/dex "$OUT_DIR"

rm -rf build/gen build/classes build/dex
mkdir -p build/gen build/classes build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/linked.apk -I "$JAR" --manifest AndroidManifest.xml \
    -A assets --java build/gen --min-sdk-version 26 --target-sdk-version 34 \
    --version-code 11 --version-name 1.10 build/res.zip

javac -encoding UTF-8 --release 11 -classpath "$JAR" \
    -d build/classes $(find src build/gen -name '*.java')
"$BT/d8" --release --min-api 23 --lib "$JAR" --output build/dex \
    $(find build/classes -name '*.class')
cp build/linked.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

KS=debug.keystore
if [ ! -f "$KS" ]; then
    keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias debug \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Puente Gamepad Kiwo debug" >/dev/null
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --out "$OUT_DIR/Puente-Gamepad-Kiwo.apk" build/aligned.apk
echo "APK: $OUT_DIR/Puente-Gamepad-Kiwo.apk"
ls -l "$OUT_DIR/Puente-Gamepad-Kiwo.apk"
"$BT/apksigner" verify --verbose "$OUT_DIR/Puente-Gamepad-Kiwo.apk"
"$BT/aapt2" dump badging "$OUT_DIR/Puente-Gamepad-Kiwo.apk" | head -20
