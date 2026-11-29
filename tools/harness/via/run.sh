#!/bin/bash
# Via step check. Usage: run.sh <viaversion.jar> <viabackwards.jar> <plugin-classes-dir> <work-dir> <mapping-data-class> \
#                               <server-registry.tsv> <client-registry.tsv> <server proto> <client proto>
# Executes only the ViaVersion / ViaBackwards jars the test servers run and the plugin's pure classes.
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 9 ] || { sed -n 2,5p "$0"; exit 2; }
VV=$(realpath "$1"); VB=$(realpath "$2"); PLUGIN=$(realpath "$3"); mkdir -p "$4"; WORK=$(realpath "$4")
H=$(cd "$(dirname "$0")" && pwd); J=${JAVA_HOME:?set JAVA_HOME}/bin
CP="$VV:$VB:$PLUGIN"
[ $# -ge 10 ] && CP="$CP:$(find "$(realpath "${10}")" -name '*.jar' | grep -E 'guava|failureaccess|gson|fastutil|netty-buffer|netty-common' | sort | paste -sd:)"
"$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$CP" -d "$WORK/classes" "$H/ViaStepCheck.java" || { echo "### compile FAILED"; exit 1; }
( cd "$WORK" && "$J/java" -cp "$WORK/classes:$CP" harness.ViaStepCheck "$5" "$(realpath "$6")" "$(realpath "$7")" "$8" "$9" ) 2>"$WORK/stderr.log"
