#!/bin/bash
# Offline REI harness: proves the REI target's bytes with each client version's own Minecraft code.
# Usage: run.sh <plugin-classes-dir> <work-dir> <spec> [<spec> ...]
#   plugin-classes-dir  build/classes/java/main of the plugin build under test
#   work-dir            scratch output (extracted jars, compiled harness, logs); created if missing
#   spec                <label>=<official server bundler jar>                Mojang-named 26.x jar:
#                                                                            display-sync check + recipe-book check
#                       <label>=<official server bundler jar>@<server.txt>   obfuscated 1.21.x jar + Mojang's mapping file:
#                                                                            display-sync check
# Example:
#   harness/rei/run.sh build/classes/java/main /tmp/rei-work 26.3=server-26.3-bundler.jar 1.21.11=1.21.11/server.jar@1.21.11/server.txt
# Needs JAVA_HOME = Java 25. Executes only the official Mojang jars (and their bundled libraries); REI, Architectury
# and ViaVersion are never run. Prints "### overall: PASS" only when every check of every version passed.
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 3 ] || { sed -n 2,14p "$0"; exit 2; }
PLUGIN=$(realpath "$1"); mkdir -p "$2"; WORK=$(realpath "$2"); shift 2
H=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$H/../.." && pwd)
J=${JAVA_HOME:?set JAVA_HOME}/bin
rc=0
declare -a LABELS=() RESULTS=()

extract() {   # bundler -> $WORK/mc/<label>/{server.jar,lib/}
  local label=$1 jar=$2 d="$WORK/mc/$1"
  if [ ! -f "$d/server.jar" ]; then
    rm -rf "$d"; mkdir -p "$d/x"
    (cd "$d/x" && unzip -q -o "$jar" 'META-INF/versions/*' 'META-INF/libraries/*') || return 1
    mv "$(find "$d/x/META-INF/versions" -name 'server-*.jar' | head -1)" "$d/server.jar"
    mv "$d/x/META-INF/libraries" "$d/lib"; rm -rf "$d/x"
  fi
  echo "$(cd "$d/lib" && find "$PWD" -name '*.jar' | sort | paste -sd:)"
}

FIRST_LIBS=""
for spec in "$@"; do
  label=${spec%%=*}; rest=${spec#*=}; jar=$(realpath "${rest%%@*}")
  libs=$(extract "$label" "$jar") || { echo "### $label: cannot extract $jar"; rc=1; continue; }
  [ -z "$FIRST_LIBS" ] && FIRST_LIBS=$libs
done

mkdir -p "$WORK/classes/sync"
"$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$FIRST_LIBS:$PLUGIN" -d "$WORK/classes/sync" "$H/Names.java" "$H/SyncCheck.java" \
  || { echo "### compile SyncCheck FAILED"; exit 1; }

for spec in "$@"; do
  label=${spec%%=*}; rest=${spec#*=}
  d="$WORK/mc/$label"; [ -f "$d/server.jar" ] || continue
  libs=$(cd "$d/lib" && find "$PWD" -name '*.jar' | sort | paste -sd:)
  CP="$d/server.jar:$libs:$PLUGIN"
  mapping=""; [[ "$rest" == *@* ]] && mapping=$(realpath "${rest#*@}")
  mkdir -p "$WORK/run/$label"
  echo "### $label: display sync"
  ( cd "$WORK/run/$label" && "$J/java" -Xmx1G -cp "$WORK/classes/sync:$CP" harness.rei.SyncCheck "$label" $mapping ) 2>"$WORK/run/$label/sync.err" \
    | tee "$WORK/run/$label/sync.log"
  r=${PIPESTATUS[0]}; [ $r = 0 ] || rc=1
  res="sync $([ $r = 0 ] && echo PASS || echo FAIL)"
  if [ -z "$mapping" ]; then
    mkdir -p "$WORK/classes/book-$label"
    if "$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP" -d "$WORK/classes/book-$label" \
        "$H/BookCheck.java" "$ROOT/tools/harness/client/FabricDecode.java" "$ROOT/tools/harness/client/LiveRegistry.java" 2>"$WORK/run/$label/book-javac.err"; then
      echo "### $label: recipe-book entries"
      ( cd "$WORK/run/$label" && "$J/java" -Xmx2G -cp "$WORK/classes/book-$label:$CP" harness.rei.BookCheck "$d/server.jar" "$WORK/run/$label" ) \
        2>"$WORK/run/$label/book.err" | tee "$WORK/run/$label/book.log"
      r=${PIPESTATUS[0]}
    else
      echo "### $label: compile BookCheck FAILED"; cat "$WORK/run/$label/book-javac.err"; r=1
    fi
    [ $r = 0 ] || rc=1
    res="$res, book $([ $r = 0 ] && echo PASS || echo FAIL)"
  fi
  LABELS+=("$label"); RESULTS+=("$res")
done

echo "### summary"
for i in "${!LABELS[@]}"; do echo "  ${LABELS[$i]}: ${RESULTS[$i]}"; done
echo "### overall: $([ $rc = 0 ] && echo PASS || echo FAIL)"
exit $rc
