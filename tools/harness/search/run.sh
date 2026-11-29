#!/bin/bash
# Search-index pack check. Usage: run.sh <mojang-server.jar> <libraries-dir> <plugin-classes-dir> <work-dir>
# (same inputs as client/run.sh; reuses client/FabricDecode.java for the samples). Prints "PACK OK format <n>".
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 4 ] || { sed -n 2,3p "$0"; exit 2; }
SERVER=$(realpath "$1"); LIBS=$(realpath "$2"); PLUGIN=$(realpath "$3"); mkdir -p "$4"; WORK=$(realpath "$4")
H=$(cd "$(dirname "$0")" && pwd); J=${JAVA_HOME:?set JAVA_HOME}/bin
CP="$SERVER:$(find "$LIBS" -name '*.jar' | sort | paste -sd:):$PLUGIN"
mkdir -p "$WORK/classes" "$WORK/run"
"$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP" -d "$WORK/classes" "$H/PackCheck.java" "$H/../client/FabricDecode.java" "$H/../client/LiveRegistry.java" 2>&1 | grep -v '^注' 
( cd "$WORK/run" && "$J/java" -Xmx2G -cp "$WORK/classes:$CP" harness.PackCheck "$SERVER" "$WORK" ) 2>"$WORK/stderr.log" | grep -v '^ok   '
