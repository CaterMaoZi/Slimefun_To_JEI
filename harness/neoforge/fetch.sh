#!/bin/bash
# Downloads every reference jar the NeoForge harness needs into <refs>/<name>/ (one new folder per artifact) and checks
# each file against the checksum published next to it. Existing files are re-checked, never re-downloaded.
#   mojang-<v>/server.jar + server.txt   official Mojang server bundler + server mappings (1.21.x; 26.x is unobfuscated)
#   neoforge-<v>/neoforge-<v>-universal.jar   NeoForge universal jar (only RecipeContentPayload is ever loaded from it)
#   asm-9.11.1/asm*.jar                  ASM (remaps the obfuscated 1.21.x jars to Mojang names)
# Usage: fetch.sh <refs-dir> [version ...]   (default: every client version of harness/neoforge/versions.txt)
# Sources: piston-meta.mojang.com (sha1 from the version JSON), maven.creeperhost.net (NeoForge mirror; maven.neoforged.net
# is not reachable from the build host; sha1 from the mirror), repo1.maven.org (sha1 from Maven Central).
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[ $# -ge 1 ] || { sed -n 2,9p "$0"; exit 2; }
mkdir -p "$1"; REFS=$(realpath "$1"); shift
H=$(cd "$(dirname "$0")" && pwd)
VERSIONS=("$@"); [ ${#VERSIONS[@]} -gt 0 ] || mapfile -t VERSIONS < <(grep -v '^#' "$H/versions.txt" | awk 'NF{print $1}')

sha1ok() { [ -s "$1" ] && [ "$(sha1sum "$1" | cut -d' ' -f1)" = "$2" ]; }
get() {  # url out sha1
    local url=$1 out=$2 sum=$3
    if sha1ok "$out" "$sum"; then return 0; fi
    [ -e "$out" ] && { echo "checksum mismatch for existing $out (want $sum)"; exit 1; }
    mkdir -p "$(dirname "$out")"
    curl -fsSL -m 600 -o "$out.part" "$url"
    sha1ok "$out.part" "$sum" || { rm -f "$out.part"; echo "checksum mismatch: $url"; exit 1; }
    mv "$out.part" "$out"; echo "fetched $out"
}
json() { python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1]));
for k in sys.argv[2].split("."): d=d[k] if not isinstance(d,list) else d[int(k)]
print(d)' "$1" "$2"; }

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
curl -fsSL -m 60 -o "$TMP/manifest.json" https://piston-meta.mojang.com/mc/game/version_manifest_v2.json
for v in "${VERSIONS[@]}"; do
    nf=$(awk -v v="$v" '$1==v{print $3}' "$H/versions.txt")
    url=$(python3 -I -c 'import json,sys; m=json.load(open(sys.argv[1]))
print(next(x["url"] for x in m["versions"] if x["id"]==sys.argv[2]))' "$TMP/manifest.json" "$v")
    curl -fsSL -m 60 -o "$TMP/$v.json" "$url"
    get "$(json "$TMP/$v.json" downloads.server.url)" "$REFS/mojang-$v/server.jar" "$(json "$TMP/$v.json" downloads.server.sha1)"
    if python3 -I -c 'import json,sys; sys.exit(0 if "server_mappings" in json.load(open(sys.argv[1]))["downloads"] else 1)' "$TMP/$v.json"; then
        get "$(json "$TMP/$v.json" downloads.server_mappings.url)" "$REFS/mojang-$v/server.txt" "$(json "$TMP/$v.json" downloads.server_mappings.sha1)"
    fi
    if [ -n "$nf" ] && [ "$nf" != "-" ]; then
        base="https://maven.creeperhost.net/net/neoforged/neoforge/$nf/neoforge-$nf-universal.jar"
        get "$base" "$REFS/neoforge-$nf/neoforge-$nf-universal.jar" "$(curl -fsSL -m 60 "$base.sha1" | cut -c1-40)"
    fi
done
for a in asm asm-tree asm-commons; do
    base="https://repo1.maven.org/maven2/org/ow2/asm/$a/9.11.1/$a-9.11.1.jar"
    get "$base" "$REFS/asm-9.11.1/$a-9.11.1.jar" "$(curl -fsSL -m 60 "$base.sha1" | cut -c1-40)"
done
echo "refs ok: ${VERSIONS[*]}"
