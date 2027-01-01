#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
fail(){ echo "$*" >&2; exit 1; }
source scripts/sdk.sh
ndk="$sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/$host"
export PATH="$ndk/bin:$PATH"
lib="$ndk/sysroot/usr/lib/arm-linux-androideabi/22"
work=$(mktemp -d build/check.XXXXXXXX)
trap 'rm -rf -- "$work"' EXIT
export LC_ALL=C
mode=text-primary
apk="build/KYF33-$mode.apk"
"$bt/apksigner" verify --verbose --min-sdk-version 22 --max-sdk-version 22 "$apk" | grep 'v1 scheme.*true'
"$bt/zipalign" -c 4 "$apk"
"$bt/aapt2" dump badging "$apk" >"$work/info"
grep -E '^package:|^minSdkVersion:|^uses-permission|^native-code:' "$work/info"
grep -q "^minSdkVersion:'22'" "$work/info"
for scene in receive send counter; do
   unzip -Z1 "$apk" | grep -Ex "res/drawable-nodpi(-v4)?/scene_${scene}\.jpg" >/dev/null
done
for notice in NOTICE LICENSE LICENSES/*.txt; do
   unzip -p "$apk" "assets/$notice" | cmp - "$notice"
done
app=com.github.biphqq3j.gara_hisoka
grep -Fq "package: name='$app' versionCode='9' versionName='1.5' " "$work/info"
grep -qx "uses-permission: name='android.permission.INTERNET'" "$work/info"
grep -qx "uses-permission: name='android.permission.READ_CONTACTS'" "$work/info"
grep -qx "uses-permission: name='android.permission.CAMERA'" "$work/info"
test "$(grep -c '^uses-permission' "$work/info")" = 3
grep -Fx "application-label:'ひそか'" "$work/info"
grep -F "icon='res/drawable/hikyaku.xml'" "$work/info"
grep -qx "native-code: 'armeabi-v7a'" "$work/info"
mkdir "$work/$mode"
unzip -q -j "$apk" 'lib/armeabi-v7a/*.so' -d "$work/$mode"
test -s "$work/$mode/libc++_shared.so"
for so in "$work/$mode"/*.so; do
  echo "$mode / $(basename "$so")"
  llvm-readelf -h "$so" >"$work/header"
  grep 'Class:.*ELF32' "$work/header"
  grep 'Machine:.*ARM' "$work/header"
  llvm-readelf -d "$so"|sed -n 's/.*Shared library: \[\(.*\)\]/\1/p' >"$work/libs"
  while read -r name; do
    echo "$name" >&2
    if [ "$name" = libc++_shared.so ]; then from="$work/$mode"; else from="$lib"; fi
    llvm-nm -D --defined-only "$from/$name"
  done <"$work/libs" |awk '{print $NF}'|cut -d@ -f1|sort -u >"$work/exports"
  llvm-nm -D --undefined-only "$so"|awk '$1=="U"{print $NF}'|cut -d@ -f1|sort -u >"$work/imports"
  comm -23 "$work/imports" "$work/exports" >"$work/missing"
  if [ -s "$work/missing" ]; then cat "$work/missing"; exit 1; fi
  if [ "$(basename "$so")" = libc++_shared.so ]; then continue; fi
  llvm-nm -D --defined-only "$so" | grep Java_com_github_biphqq3j_gara_1hisoka_ >"$work/jni"
  for symbol in Scanner_decode Scanner_validate Manual_cancel Manual_perform; do
      grep -q "Java_com_github_biphqq3j_gara_1hisoka_$symbol$" "$work/jni"
  done
done
