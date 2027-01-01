#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p third_party
rev=$(cat client/presage.rev)
if [ ! -d third_party/presage ]; then
 git init -q third_party/presage
 git -C third_party/presage fetch --depth 1 https://github.com/whisperfish/presage.git "$rev"
 git -C third_party/presage checkout --detach "$rev"
fi
test "$(git -C third_party/presage rev-parse HEAD)" = "$rev"
if ! git -C third_party/presage apply --reverse --check "$PWD/client/presage.patch" 2>/dev/null; then
 git -C third_party/presage apply "$PWD/client/presage.patch"
fi
if ! git -C third_party/presage apply --reverse --check "$PWD/client/history.patch" 2>/dev/null; then
 git -C third_party/presage apply "$PWD/client/history.patch"
fi
rev=2a42b3354c9194700d08aa070f70a131a470e7dc
if [ ! -d third_party/rusqlite ]; then
 work=$(mktemp -d third_party/sql.XXXXXXXX)
 git init -q "$work"
 git -C "$work" fetch --depth 1 https://github.com/whisperfish/rusqlite.git "$rev"
 git -C "$work" checkout --detach "$rev"
 source_file="$work/libsqlite3-sys/src/sqlcipher_custom_crypto.rs"
 sed 's/-> \*const i8/-> *const core::ffi::c_char/g' "$source_file" > "$source_file.tmp"
 mv "$source_file.tmp" "$source_file"
 mv "$work" third_party/rusqlite
fi
test "$(git -C third_party/rusqlite rev-parse HEAD)" = "$rev"
test "$(grep -c -- '-> \*const core::ffi::c_char' third_party/rusqlite/libsqlite3-sys/src/sqlcipher_custom_crypto.rs)" = 3
rev=e4b545d588102fb21782c88cfef8e2e9f29d45d4
if [ ! -d third_party/service ]; then
 work=$(mktemp -d third_party/service.XXXXXXXX)
 git init -q "$work"
 git -C "$work" fetch --depth 1 https://github.com/whisperfish/libsignal-service-rs.git "$rev"
 git -C "$work" checkout --detach "$rev"
 mv "$work" third_party/service
fi
test "$(git -C third_party/service rev-parse HEAD)" = "$rev"
if ! git -C third_party/service apply --reverse --check "$PWD/client/service.patch" 2>/dev/null; then
 git -C third_party/service apply "$PWD/client/service.patch"
fi
