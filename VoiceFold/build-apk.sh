#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
D="$PWD/../deps"
SDK_JAR=${SDK_JAR:-"$D/android-35/android.jar"}
BT=${BT:-"$D/android-15"}
MODE=${1:-arm64}
ABI=arm64-v8a
if [ "$MODE" = x86_64 ]; then ABI=x86_64; fi
ROOT="$PWD"
B="$ROOT/build/apk-$MODE"
rm -rf "$B"
mkdir -p "$B"/{classes,resources,gen,package/lib/$ABI}
"$BT/aapt2" compile --dir res -o "$B/resources.zip"
"$BT/aapt2" link -o "$B/base.apk" -I "$SDK_JAR" --manifest AndroidManifest.xml -A assets --java "$B/gen" --min-sdk-version 26 --target-sdk-version 35 "$B/resources.zip"
java com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$BT/core-lambda-stubs.jar:$SDK_JAR" -d "$B/classes" $(find src "$B/gen" -name '*.java')
(cd "$B/classes" && zip -qr "$B/classes.jar" .)
"$BT/d8" --release --min-api 26 --lib "$SDK_JAR" --output "$B/package" "$B/classes.jar"
cp "$ROOT/build/$MODE/libvoice.so" "$B/package/lib/$ABI/"
(cd "$B/package" && zip -q -9 "$B/base.apk" classes.dex lib/"$ABI"/libvoice.so)
"$BT/zipalign" -p -f 4 "$B/base.apk" "$B/aligned.apk"
KEY=${KEYSTORE:-"$ROOT/../private/voicefold.p12"}
PASS=${KSPASSFILE:-"$ROOT/../private/key.pass"}
if [ ! -f "$KEY" ]; then
 mkdir -p "$(dirname "$KEY")"
 (umask 077; head -c32 /dev/urandom |base64 > "$PASS"
 keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -alias voicefold -keyalg RSA -keysize 3072 -validity 12000 -storepass:file "$PASS" -dname 'CN=VoiceFold, OU=Android, O=VoiceFold')
fi
"$BT/apksigner" sign --ks "$KEY" --ks-pass "file:$PASS" --v4-signing-enabled false --out "$B/VoiceFold.apk" "$B/aligned.apk"
"$BT/apksigner" verify --verbose --print-certs "$B/VoiceFold.apk"
"$BT/zipalign" -c -p 4 "$B/VoiceFold.apk"
ls -lh "$B/VoiceFold.apk"
