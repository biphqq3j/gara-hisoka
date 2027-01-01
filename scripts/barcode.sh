# ZXing 3.5 calls List.sort, unavailable on API 22. 3.3.3 uses Collections.sort.
zxing="$root/third_party/core-3.3.3.jar"
checksum=5820f81e943e4bce0329306621e2d6255d2930b0a6ce934c5c23c0d6d3f20599
if [ ! -e "$zxing" ]; then
    curl --fail --location --proto '=https' --proto-redir '=https' \
        -o "$work/qr.jar" https://repo.maven.apache.org/maven2/com/google/zxing/core/3.3.3/core-3.3.3.jar
    test "$(shasum -a 256 "$work/qr.jar" | awk '{print $1}')" = "$checksum" || fail 'ZXing の検証に失敗しました'
    mv "$work/qr.jar" "$zxing"
fi
test "$(shasum -a 256 "$zxing" | awk '{print $1}')" = "$checksum" || fail 'ZXing の検証に失敗しました'
