#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?Путь к android.jar API 35}" "${BUILD_TOOLS:?Папка build-tools 35}" "${VOCAL_KEYSTORE:?Путь к keystore}" "${VOCAL_STORE_PASSWORD:?Пароль}" "${VOCAL_KEY_ALIAS:?Алиас}"
export VOCAL_KEY_PASSWORD="${VOCAL_KEY_PASSWORD:-$VOCAL_STORE_PASSWORD}"
mkdir -p out; tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o "$tmp/res.zip"
sed 's/<manifest /<manifest package="tj.vocalstudio" /' app/src/main/AndroidManifest.xml > "$tmp/AndroidManifest.xml"
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest "$tmp/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 5 --version-name 1.3.1 -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 8 -encoding UTF-8 -cp "$ANDROID_JAR" -d "$tmp/classes" $(find app/src/main/java -name '*.java')
jar cf "$tmp/classes.jar" -C "$tmp/classes" .
"$BUILD_TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$tmp/dex" "$tmp/classes.jar"
(cd "$tmp/dex" && zip -q "$tmp/base.apk" classes*.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$tmp/base.apk" "$tmp/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$VOCAL_KEYSTORE" --ks-key-alias "$VOCAL_KEY_ALIAS" --ks-pass env:VOCAL_STORE_PASSWORD --key-pass env:VOCAL_KEY_PASSWORD --out out/Vocal-Studio-1.3.1.apk "$tmp/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs out/Vocal-Studio-1.3.1.apk
"$BUILD_TOOLS/zipalign" -c -v 4 out/Vocal-Studio-1.3.1.apk
