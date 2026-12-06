#!/bin/bash
# Format-80 search pack validation with Mojang 1.21.6's real registry loader.
# Usage: run-1.21.6.sh <mojang-bundler.jar> <server.txt> <asm-dir> <plugin-classes-dir> <work-dir>
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[ $# -eq 5 ] || { sed -n 2,3p "$0"; exit 2; }
BUNDLER=$(realpath "$1"); MAP=$(realpath "$2"); ASM_DIR=$(realpath "$3"); PLUGIN=$(realpath "$4")
mkdir -p "$5"; WORK=$(realpath "$5")
H=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$H/../../.." && pwd)
J=${JAVA_HOME:?set JAVA_HOME to Java 21 or newer}/bin
mkdir -p "$WORK/bundle" "$WORK/remap-classes" "$WORK/classes" "$WORK/run"
unzip -q -o "$BUNDLER" 'META-INF/versions/*' 'META-INF/libraries/*' -d "$WORK/bundle"
SERVER=$(find "$WORK/bundle/META-INF/versions" -name 'server-*.jar' | head -1)
ASM=$(find "$ASM_DIR" -name '*.jar' | sort | paste -sd:)
"$J/javac" --release 21 -encoding UTF-8 -cp "$ASM" -d "$WORK/remap-classes" "$ROOT/harness/neoforge/Remap.java"
"$J/java" -cp "$WORK/remap-classes:$ASM" harness.Remap "$SERVER" "$MAP" "$WORK/server-named.jar"
CP="$WORK/server-named.jar:$(find "$WORK/bundle/META-INF/libraries" -name '*.jar' | sort | paste -sd:):$PLUGIN"
"$J/javac" --release 21 -encoding UTF-8 -cp "$CP" -d "$WORK/classes" "$H/PackCheck1216.java"
(cd "$WORK/run" && "$J/java" -Xmx2G -cp "$WORK/classes:$CP" harness.PackCheck1216 "$WORK/server-named.jar" "$WORK")
