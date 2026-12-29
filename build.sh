#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/workspace/tools/jdk" ]; then JAVA_HOME="$HOME/workspace/tools/jdk"; fi
if [ -n "${JAVA_HOME:-}" ]; then export JAVA_HOME; export PATH="$JAVA_HOME/bin:$PATH"; fi
SDK="${ANDROID_SDK:-${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}}"
BT="$SDK/build-tools/36.0.0"; [ -d "$BT" ] || BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -n 1)"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
OUT_DIR="${OUT_DIR:-../../files}"; mkdir -p "$OUT_DIR"
KEYSTORE="${NUKTA_KEYSTORE:-../../private/release.keystore}"
KEYPASS_FILE="${NUKTA_KEYPASS_FILE:-../../private/keystore-password.txt}"
rm -rf build/gen build/classes build/dex build/compiled.zip build/unsigned.apk build/aligned.apk
mkdir -p build/gen build/classes build/dex
"$BT/aapt2" compile --dir res -o build/compiled.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  --java build/gen --min-sdk-version 26 --target-sdk-version 36 \
  --version-code 6 --version-name 1.0.0 -A assets build/compiled.zip
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/classes @build/sources.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex $(find build/classes -name '*.class')
cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..
# native whisper libs, stored uncompressed for direct loading
for abi in arm64-v8a armeabi-v7a; do
  mkdir -p "build/lib/$abi" && cp "jniLibs/$abi/libnukta_whisper.so" "build/lib/$abi/"
done
(cd build && zip -q -0 -r unsigned.apk lib)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")" && chmod 700 "$(dirname "$KEYSTORE")"
  if [ ! -f "$KEYPASS_FILE" ]; then
    python3 -c "import secrets,string; print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(24)))" > "$KEYPASS_FILE"
    chmod 600 "$KEYPASS_FILE"
  fi
  keytool -genkeypair -keystore "$KEYSTORE" -alias nukta -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$(cat "$KEYPASS_FILE")" -keypass "$(cat "$KEYPASS_FILE")" \
    -dname "CN=Nukta, O=Adda, C=BD" >/dev/null 2>&1
  chmod 600 "$KEYSTORE"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias nukta \
  --ks-pass "file:$KEYPASS_FILE" --out "$OUT_DIR/Nukta.apk" build/aligned.apk
rm -f "$OUT_DIR/Nukta.apk.idsig"
echo "Built: $OUT_DIR/Nukta.apk"
