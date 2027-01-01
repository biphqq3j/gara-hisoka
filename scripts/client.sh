#!/bin/bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
root=$PWD
fail() { echo "$*" >&2; exit 1; }
source scripts/sdk.sh
mode=primary
[ "$#" -le 1 ] && [ "${1:-primary}" = primary ] || fail 'Usage: bash scripts/client.sh [primary]'
source_file=client/primary/Manual.java
manifest=client/primary/AndroidManifest.xml
bash scripts/prepare-client.sh
export ANDROID_HOME="$sdk" ANDROID_NDK_HOME="$sdk/ndk/30.0.16248370"
export CARGO_TARGET_DIR="$root/build/target" CARGO_BUILD_JOBS=4
mkdir -p build
test "$(git -C third_party/presage rev-parse HEAD)" = "$(cat client/presage.rev)"
(cd client/native && env "BINDGEN_EXTRA_CLANG_ARGS_armv7-linux-androideabi=--target=armv7a-linux-androideabi22" cargo ndk -t armeabi-v7a --platform 22 build --lib --locked)
work=$(mktemp -d "$root/build/text.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/classes" "$work/lib/armeabi-v7a"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
so="$work/lib/armeabi-v7a/libkyftext.so"
"$bin/llvm-strip" -o "$so" "$CARGO_TARGET_DIR/armv7-linux-androideabi/debug/libkyftext.so"
"$bin/llvm-readelf" -hd "$so"|grep -E 'Class|Machine|NEEDED'
sources=("$source_file")
sources+=(client/primary/Scanner.java client/primary/Picture.java client/primary/MenuKey.java client/primary/SafetyCard.java client/primary/ConversationCsv.java client/primary/MailScene.java)
"$bin/llvm-strip" -o "$work/lib/armeabi-v7a/libc++_shared.so" "$bin/../sysroot/usr/lib/arm-linux-androideabi/libc++_shared.so"
classpath="$platform"
source scripts/barcode.sh
classpath="$classpath:$zxing"
javac --release 8 -encoding UTF-8 -classpath "$classpath" -d "$work/classes" "${sources[@]}"
inputs=("$work"/classes/com/github/biphqq3j/gara_hisoka/*.class)
inputs+=("$zxing")
"$bt/d8" --min-api 22 --lib "$platform" --output "$work" "${inputs[@]}"
"$bt/aapt2" compile --dir client/res -o "$work/res.zip"
mkdir "$work/notices"
cp LICENSE NOTICE "$work/notices/"
cp -R LICENSES "$work/notices/"
"$bt/aapt2" link -A "$work/notices" --manifest "$manifest" -I "$platform" -o "$work/base.apk" "$work/res.zip"
(cd "$work" && zip -q -0 base.apk classes.dex lib/armeabi-v7a/*.so)
"$bt/zipalign" -P 16 -f 4 "$work/base.apk" "$work/aligned.apk"
key="$root/build/text-$mode.p12"
if [ ! -e "$key" ] && [ -e "build/KYF33-text-primary.apk" ]; then
 fail "更新用署名鍵がありません。新規生成せずに停止しました。"
fi
if [ ! -e "$key" ]; then
 openssl rand -hex 32 > "$key.pass"
 keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias hisoka -storepass:file "$key.pass" -keypass:file "$key.pass" -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Hisoka local $mode"
fi
"$bt/apksigner" sign --ks "$key" --ks-pass "file:$key.pass" --min-sdk-version 22 --v1-signing-enabled true --out "$work/signed.apk" "$work/aligned.apk"
"$bt/apksigner" verify --verbose --min-sdk-version 22 "$work/signed.apk"
"$bt/aapt2" dump badging "$work/signed.apk"|grep -E 'package:|SdkVersion|native-code'
if [ -e "build/KYF33-text-primary.apk" ]; then
    for app in "$work/signed.apk" build/KYF33-text-primary.apk; do
        "$bt/apksigner" verify --min-sdk-version 22 --max-sdk-version 22 --print-certs "$app" | grep 'certificate SHA-256 digest' >"$work/$(basename "$app").cert"
    done
    cmp -s "$work/signed.apk.cert" "$work/KYF33-text-primary.apk.cert" || fail "旧版の署名と異なります"
    echo "更新用署名一致"
fi
mv "$work/signed.apk" "build/KYF33-text-$mode.apk"
