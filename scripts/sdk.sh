# Shared by probe and client builds.
case "$(uname -s)" in
  Darwin) sdk_default="$HOME/Library/Android/sdk"; host=darwin-x86_64
    jbr='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
    if [ -z "${JAVA_HOME:-}" ] && [ -x "$jbr/bin/java" ]; then export JAVA_HOME="$jbr"; fi ;;
  Linux) sdk_default="$HOME/Android/Sdk"; host=linux-x86_64 ;;
  *) fail 'macOS または Linux を使用してください。' ;;
esac
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$sdk_default}}"
# Only select already installed SDKs. Avoid GNU sort -V on macOS.
platform=
best=0
platform_re='^android-([0-9]+)([.][0-9]+)?$'
for path in "$sdk"/platforms/android-*; do
    [ -s "$path/android.jar" ] || continue
    name=${path##*/}
    [[ $name =~ $platform_re ]] || continue
    api=${BASH_REMATCH[1]}
    [ "$api" -ge 35 ] || continue
    if [ -f "$path/source.properties" ] && grep -Eq '^AndroidVersion[.]CodeName[ ]*=[ ]*[^[:space:]]' "$path/source.properties" &&
       ! grep -Eq '^AndroidVersion[.]CodeName[ ]*=[ ]*REL[[:space:]]*$' "$path/source.properties"; then
        continue
    fi
    if [ "$api" -gt "$best" ]; then
        platform="$path/android.jar"
        best=$api
    fi
    if [ "$name" = android-36 ]; then platform="$path/android.jar"; break; fi
done
[ -n "$platform" ] || fail 'SDK Platforms で Android SDK Platform 36 を確認してください。35 以降の正式版も利用できます。'
bt=
best=0
tools_re='^([0-9]+)[.]([0-9]+)[.]([0-9]+)$'
for path in "$sdk"/build-tools/*; do
    name=${path##*/}
    [[ $name =~ $tools_re ]] || continue
    [ "${BASH_REMATCH[1]}" -ge 35 ] || continue
    score=$((10#${BASH_REMATCH[1]} * 1000000 + 10#${BASH_REMATCH[2]} * 1000 + 10#${BASH_REMATCH[3]}))
    [ "$score" -gt "$best" ] || continue
    for tool in d8 aapt2 zipalign apksigner; do
        [ -x "$path/$tool" ] || continue 2
    done
    bt=$path
    best=$score
done
[ -n "$bt" ] || fail 'SDK Tools で Android SDK Build-Tools 35.0.0 以降の正式版を確認してください。'
platform_dir=${platform%/*}
printf 'SDK Platform  %s   Build-Tools  %s\n' "${platform_dir##*/}" "${bt##*/}"
if [ -d "$HOME/.cargo/bin" ]; then export PATH="$PATH:$HOME/.cargo/bin"; fi
for tool in javac keytool zip unzip; do
  command -v "$tool" >/dev/null 2>&1 || fail "$tool が見つかりません。JDK 17 または 21 と zip / unzip が必要です。"
done
