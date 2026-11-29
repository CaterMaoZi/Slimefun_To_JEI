#!/bin/bash
# Offline fabric:recipe_sync decoder for 26.x clients (protocols 775-777).
# Usage: run.sh <mojang-server.jar> <libraries-dir> <plugin-classes-dir> <work-dir> [payload.bin ...]
#   mojang-server.jar   official Mojang server jar of the CLIENT version (e.g. server-26.3.jar from the bundler's
#                       META-INF/versions/<v>/), never a modified jar
#   libraries-dir       that bundler's META-INF/libraries folder (all *.jar below it are used)
#   plugin-classes-dir  build/classes/java/main of the plugin build under test
#   work-dir            scratch output (dumps, compiled harness classes)
# Extra arguments are payload files to decode (from /slimefuntojei dump fabric-jei <protocol|player>).
# Prints "### overall: PASS" only when every step passed. Needs JAVA_HOME (Java 25 for 26.x jars).
set -uo pipefail
[ $# -ge 4 ] || { sed -n 2,10p "$0"; exit 2; }
SERVER=$(realpath "$1"); LIBS=$(realpath "$2"); PLUGIN=$(realpath "$3"); mkdir -p "$4"; WORK=$(realpath "$4"); shift 4
FILES=(); for f in "$@"; do FILES+=("$(realpath "$f")"); done
H=$(cd "$(dirname "$0")" && pwd)
J=${JAVA_HOME:?set JAVA_HOME}/bin
mkdir -p "$WORK/classes" "$WORK/run"
CP="$SERVER:$(find "$LIBS" -name '*.jar' | sort | paste -sd:):$PLUGIN"
"$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP" -d "$WORK/classes" "$H/FabricDecode.java" || { echo "### compile FAILED"; exit 1; }
rc=0
step() { echo "### $1"; shift; ( cd "$WORK/run" && "$J/java" -Xmx2G -cp "$WORK/classes:$CP" harness.FabricDecode "$@" ) 2>"$WORK/stderr.log" || rc=1; }
step "encode + decode every detail level (vanilla recipes of this jar + samples)" gen "$SERVER" "$WORK/dumps"
step "registry dump" registry "$WORK/dumps/registry.tsv"
[ ${#FILES[@]} -gt 0 ] && step "decode given payloads" decode "${FILES[@]}"
echo "### overall: $([ $rc = 0 ] && echo PASS || echo FAIL)"
exit $rc
