#!/bin/bash
# Downloads the JEI / Forge jars of jars.txt into <refs>/<folder>/ (one new folder per jar), each checked against the
# .sha1 its Maven repository publishes. Existing files are re-checked, never re-downloaded. Usage: fetch.sh <refs-dir>
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[ $# -ge 1 ] || { sed -n 2,3p "$0"; exit 2; }
mkdir -p "$1"; REFS=$(realpath "$1"); H=$(cd "$(dirname "$0")" && pwd)
grep -v '^#' "$H/jars.txt" | awk 'NF' | while read -r dir base path family; do
    out="$REFS/$dir/$(basename "$path")"
    sum=$(curl -fsSL -m 60 "$base/$path.sha1" | cut -c1-40)
    if [ -s "$out" ] && [ "$(sha1sum "$out" | cut -d' ' -f1)" = "$sum" ]; then continue; fi
    [ -e "$out" ] && { echo "checksum mismatch for existing $out"; exit 1; }
    mkdir -p "$REFS/$dir"
    curl -fsSL -m 600 -o "$out.part" "$base/$path"
    [ "$(sha1sum "$out.part" | cut -d' ' -f1)" = "$sum" ] || { rm -f "$out.part"; echo "checksum mismatch: $base/$path"; exit 1; }
    mv "$out.part" "$out"; echo "fetched $out"
done
base=https://repo1.maven.org/maven2/org/ow2/asm/asm/9.11.1/asm-9.11.1.jar; out="$REFS/asm-9.11.1/asm-9.11.1.jar"
sum=$(curl -fsSL -m 60 "$base.sha1" | cut -c1-40)
if ! { [ -s "$out" ] && [ "$(sha1sum "$out" | cut -d' ' -f1)" = "$sum" ]; }; then
    mkdir -p "$REFS/asm-9.11.1"; curl -fsSL -m 600 -o "$out.part" "$base"
    [ "$(sha1sum "$out.part" | cut -d' ' -f1)" = "$sum" ] || { rm -f "$out.part"; echo "checksum mismatch: $base"; exit 1; }
    mv "$out.part" "$out"
fi
echo "refs ok"
