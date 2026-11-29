#!/bin/bash
# Static check of the JEI "+" channel families on the real JEI and Forge jars (read with ASM, never executed).
# Usage: run.sh <refs-dir> <plugin-classes-dir> <work-dir>    (runs fetch.sh first). Prints "### forge: PASS".
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 3 ] || { sed -n 2,3p "$0"; exit 2; }
H=$(cd "$(dirname "$0")" && pwd); J=${JAVA_HOME:?set JAVA_HOME}/bin
"$H/fetch.sh" "$1" || { echo "### forge: FAIL (fetch)"; exit 1; }
REFS=$(realpath "$1"); PLUGIN=$(realpath "$2"); mkdir -p "$3"; WORK=$(realpath "$3")
ASM="$REFS/asm-9.11.1/asm-9.11.1.jar"
"$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$ASM:$PLUGIN" -d "$WORK/classes" "$H/ChannelCheck.java" || { echo "### forge: FAIL (compile)"; exit 1; }
"$J/java" -cp "$WORK/classes:$ASM:$PLUGIN" harness.ChannelCheck "$REFS" "$H/jars.txt" | tee "$WORK/channels.log" | grep -v '^ok   '
rc=${PIPESTATUS[0]}
echo "### forge: $([ $rc = 0 ] && echo PASS || echo FAIL) (log $WORK/channels.log)"
exit $rc
