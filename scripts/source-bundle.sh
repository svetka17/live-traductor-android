#!/usr/bin/env bash
# Export tracked sources only. TinyASR also hosts model files, never archive its whole tree.
set -euo pipefail
cd "$(dirname "$0")/.."
dest=${1:?output file required}
ref=${2:-HEAD}
rev=$(git show "$ref:scripts/native.sh" | sed -n 's/^rev=//p')
[[ $rev =~ ^[0-9a-f]{40}$ ]]
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive --prefix=LiveTraductor/ "$ref" | tar -xf - -C "$tmp"
# git archive can prefetch unrelated blobs from a partial clone. Use only checked-out tracked files.
test "$(git -C native-deps/tiny rev-parse HEAD)" = "$rev"
git -C native-deps/tiny diff --exit-code --quiet "$rev" -- Cargo.toml LICENSE README.md include src
mkdir "$tmp/TinyASR"
git -C native-deps/tiny ls-files -z -- Cargo.toml LICENSE README.md include src |
    tar -C native-deps/tiny -cf - --null -T - | tar -xf - -C "$tmp/TinyASR"
test -s "$tmp/TinyASR/src/lib.rs"
git rev-parse "$ref" > "$tmp/LiveTraductor/REVISION"
echo "$rev" > "$tmp/TinyASR/REVISION"
if find "$tmp" -type f | grep -Ei '\.(p12|pfx|jks|keystore|pem|key|apk|gguf|tzf|onnx|gz|wav|pcm|mp3|m4a)$|/local\.properties$'; then
    echo "Unexpected material in the source archive" >&2
    exit 1
fi
tar -czf "$dest" -C "$tmp" LiveTraductor TinyASR
