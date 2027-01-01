#!/bin/bash
# Read a small set of device characteristics only. No serial, content, or app list.
set -eu
set -o pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
adb="$sdk/platform-tools/adb"
if [ ! -x "$adb" ]; then
    adb=$(command -v adb) || { echo 'Android SDK Platform-Tools を導入してください。' >&2; exit 1; }
fi
prop() { "$adb" -d shell getprop "$1" | tr -d '\r\n'; }
model=$(prop ro.product.model)
api=$(prop ro.build.version.sdk)
version=$(prop ro.build.version.release)
abis=$(prop ro.product.cpu.abilist)
if [ -z "$abis" ]; then abis=$(prop ro.product.cpu.abi); fi
printf '機種名  %s\nAndroid  %s   API %s\nABI  %s\n' "$model" "$version" "$api" "$abis"
"$adb" -d shell wm size || echo '画面サイズはアプリ内で確認してください。'
"$adb" -d shell wm density || echo '画面密度はアプリ内で確認してください。'
if [ "$api" != 22 ]; then echo '想定した API 22 と異なります。接続先を確認してください。' >&2; exit 2; fi
case ",$abis," in
    *,armeabi-v7a,*) echo 'API 22 と armeabi-v7a が一致しました。ライブラリはまだ未検証です。' ;;
    *) echo 'armeabi-v7a を確認できません。接続先と ABI を確認してください。' >&2; exit 3 ;;
esac
