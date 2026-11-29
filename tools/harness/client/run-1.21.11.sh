#!/bin/bash
# Offline fabric:recipe_sync decoder for 1.21.11 clients (protocol 774, the 1.21.x wire layout).
# Usage: run-1.21.11.sh <mojang-bundler.jar> <server.txt> <asm-dir> <plugin-classes-dir> <work-dir> [payload.bin ...]
#   mojang-bundler.jar  official Mojang 1.21.11 server jar as downloaded (the bundler), never a modified jar
#   server.txt          Mojang's published server mappings for 1.21.11 (renames the obfuscated classes, Remap.java)
#   asm-dir             folder with the ASM 9.x jars (asm, asm-commons, asm-tree) used by Remap.java
#   plugin-classes-dir  build/classes/java/main of the plugin build under test
#   work-dir            scratch output (unpacked bundler, renamed jar, compiled harness, dumps)
# Extra arguments are payload files to decode (from /slimefuntojei dump fabric-jei 774). 1.21.11 has no verified search
# markers, so live 774 dumps never contain marker books.
# Prints "### overall: PASS" only when every step passed. Needs JAVA_HOME (Java 21+; 25 works).
# Executes only the official Mojang server classes (renamed with Mojang's own mappings), ASM and the plugin's pure
# encoder classes.
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 5 ] || { sed -n 2,13p "$0"; exit 2; }
BUNDLER=$(realpath "$1"); MAP=$(realpath "$2"); ASMDIR=$(realpath "$3"); PLUGIN=$(realpath "$4"); mkdir -p "$5"; WORK=$(realpath "$5"); shift 5
FILES=(); for f in "$@"; do FILES+=("$(realpath "$f")"); done
H=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$H/../../.." && pwd)
J=${JAVA_HOME:?set JAVA_HOME}/bin
mkdir -p "$WORK/bundle" "$WORK/classes" "$WORK/remap-classes" "$WORK/run" "$WORK/dumps"
if [ ! -d "$WORK/bundle/META-INF/versions" ]; then
    unzip -q -o "$BUNDLER" 'META-INF/versions/*' 'META-INF/libraries/*' -d "$WORK/bundle" || { echo "### unzip FAILED"; exit 1; }
fi
SERVER=$(find "$WORK/bundle/META-INF/versions" -name 'server-*.jar' | head -1)
[ -n "$SERVER" ] || { echo "### no server jar in the bundler"; exit 1; }
ASM=$(find "$ASMDIR" -name '*.jar' | sort | paste -sd:)
if [ ! -s "$WORK/server-named.jar" ]; then
    "$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$ASM" -d "$WORK/remap-classes" "$ROOT/harness/neoforge/Remap.java" \
        || { echo "### compile Remap FAILED"; exit 1; }
    "$J/java" -cp "$WORK/remap-classes:$ASM" harness.Remap "$SERVER" "$MAP" "$WORK/server-named.jar.part" \
        && mv "$WORK/server-named.jar.part" "$WORK/server-named.jar" || { echo "### remap FAILED"; exit 1; }
fi
CP="$WORK/server-named.jar:$(find "$WORK/bundle/META-INF/libraries" -name '*.jar' | sort | paste -sd:):$PLUGIN"
"$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$CP" -d "$WORK/classes" "$H/FabricDecode2111.java" 2>"$WORK/javac.log" \
    || { cat "$WORK/javac.log"; echo "### compile FAILED"; exit 1; }
rc=0
step() { echo "### $1"; shift; ( cd "$WORK/run" && "$J/java" -Xmx2G -cp "$WORK/classes:$CP" harness.FabricDecode2111 "$@" ) 2>"$WORK/stderr.log" || rc=1; }
step "encode + decode every detail level (vanilla recipes of 1.21.11 + samples)" gen "$WORK/server-named.jar" "$WORK/dumps"
step "registry dump" registry "$WORK/dumps/registry.tsv"
[ ${#FILES[@]} -gt 0 ] && step "decode given payloads" decode "${FILES[@]}"
echo "### overall: $([ $rc = 0 ] && echo PASS || echo FAIL)"
exit $rc
