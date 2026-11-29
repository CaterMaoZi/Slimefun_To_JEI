#!/bin/bash
# Offline neoforge:recipe_content decoder for one client version. Usage:
#   run.sh <minecraft-version> <refs-dir> <plugin-classes-dir> <work-dir> [payload.bin ...]
#     minecraft-version   a line of versions.txt (1.21.4 ... 26.3); its reference jars come from fetch.sh
#     refs-dir            folder filled by fetch.sh (mojang-<v>/, neoforge-<nf>/, asm-9.11.1/)
#     plugin-classes-dir  build/classes/java/main of the plugin build under test
#     work-dir            scratch output (unpacked bundler, remapped jar, compiled harness, dumps, logs)
# Extra arguments are payload files to decode (from /slimefuntojei dump neoforge-jei <protocol|player>), optionally after
#   --pack <dir>    (26.x) the server's <world>/datapacks/slimefuntojei_index folder: needed once the search index is
#                   live (the dumps then contain marker books); the client's enchantment order comes from the dump's
#                   .json sidecar, else from --order, else the server's own order
#   --order <file>  enchantment keys in the order the client received them (one per line)
# Prints "### <version> (<protocol>): PASS" only when every check passed. Needs JAVA_HOME (Java 25).
# Executes only the official Mojang server jar (remapped with Mojang's mappings for 1.21.x), ASM (remapping), the
# RecipeContentPayload class of the NeoForge universal jar and the plugin's pure encoder classes.
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 4 ] || { sed -n 2,15p "$0"; exit 2; }
V=$1; REFS=$(realpath "$2"); PLUGIN=$(realpath "$3"); mkdir -p "$4"; WORK=$(realpath "$4"); shift 4
FILES=(); LIVE=()
while [ $# -gt 0 ]; do
    case "$1" in
        --pack|--order) LIVE+=("$1" "$(realpath "$2")"); shift 2 ;;
        *) FILES+=("$(realpath "$1")"); shift ;;
    esac
done
H=$(cd "$(dirname "$0")" && pwd)
J=${JAVA_HOME:?set JAVA_HOME}/bin
LINE=$(awk -v v="$V" '$1==v' "$H/versions.txt"); [ -n "$LINE" ] || { echo "unknown version $V (see versions.txt)"; exit 2; }
PROTO=$(echo "$LINE" | awk '{print $2}'); NF=$(echo "$LINE" | awk '{print $3}')
D="$WORK/$V"; mkdir -p "$D/bundle" "$D/run" "$D/out"
fail() { echo "### $V ($PROTO): FAIL ($1)"; exit 1; }

# 1. the official server jar and its libraries, from the bundler
[ -s "$REFS/mojang-$V/server.jar" ] || fail "missing $REFS/mojang-$V/server.jar, run fetch.sh"
if [ ! -d "$D/bundle/META-INF/versions" ]; then
    unzip -q -o "$REFS/mojang-$V/server.jar" 'META-INF/versions/*' 'META-INF/libraries/*' -d "$D/bundle" || fail "unzip bundler"
fi
SERVER=$(find "$D/bundle/META-INF/versions" -name 'server-*.jar' | head -1); [ -n "$SERVER" ] || fail "no server jar in bundler"
LIBS=$(find "$D/bundle/META-INF/libraries" -name '*.jar' | sort | paste -sd:)

# 2. 1.21.x: remap to Mojang names with Mojang's server mappings
if [ -s "$REFS/mojang-$V/server.txt" ]; then
    ASM=$(find "$REFS/asm-9.11.1" -name '*.jar' | sort | paste -sd:)
    if [ ! -s "$D/server-named.jar" ]; then
        mkdir -p "$WORK/remap-classes"
        "$J/javac" -nowarn -encoding UTF-8 --release 21 -cp "$ASM" -d "$WORK/remap-classes" "$H/Remap.java" || fail "compile Remap"
        "$J/java" -cp "$WORK/remap-classes:$ASM" harness.Remap "$SERVER" "$REFS/mojang-$V/server.txt" "$D/server-named.jar.part" \
            && mv "$D/server-named.jar.part" "$D/server-named.jar" || fail "remap"
    fi
    SERVER="$D/server-named.jar"
fi
CP="$SERVER:$LIBS:$PLUGIN"

if [ "$NF" = "-" ]; then   # no NeoForge JEI for this version: registry dump for the Via step checks only
    "$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP:$D/neoforge" -d "$D/classes" "$H/NeoForgeDecode.java" 2>"$D/javac.log" || fail "compile harness"
    ( cd "$D/run" && "$J/java" -Xmx2G -cp "$D/classes:$CP" harness.NeoForgeDecode registry "$D/out/registry.tsv" ) >"$D/log.txt" 2>"$D/stderr.log" || fail "registry"
    echo "### $V ($PROTO): registry only -> $D/out/registry.tsv"; exit 0
fi

# 3. NeoForge's RecipeContentPayload, the only code taken from the NeoForge jar (plus the NeoForge interfaces it
#    declares, e.g. the 21.5 marker interface ClientDispatchPayload; checked to contain no code of their own)
NFJAR="$REFS/neoforge-$NF/neoforge-$NF-universal.jar"; [ -s "$NFJAR" ] || fail "missing $NFJAR, run fetch.sh"
rm -rf "$D/neoforge"; mkdir -p "$D/neoforge"
unzip -q -o "$NFJAR" 'net/neoforged/neoforge/network/payload/RecipeContentPayload*.class' -d "$D/neoforge" || fail "RecipeContentPayload not in $NFJAR"
for sup in $("$J/javap" -cp "$D/neoforge" net.neoforged.neoforge.network.payload.RecipeContentPayload | grep -m1 ' class ' \
        | grep -o 'net\.neoforged\.[A-Za-z0-9_.$]*' | grep -v 'RecipeContentPayload$'); do
    f="${sup//.//}.class"
    unzip -q -o "$NFJAR" "$f" -d "$D/neoforge" || fail "$sup not in $NFJAR"
    "$J/javap" -p -c -cp "$D/neoforge" "$sup" | grep -q 'Code:' && fail "$sup has code; not loaded"
    "$J/javap" -cp "$D/neoforge" "$sup" | grep -m1 'interface' | grep -q 'net\.neoforged' \
        && "$J/javap" -cp "$D/neoforge" "$sup" | grep -m1 'interface' | grep -o 'extends .*' | grep -q 'net\.neoforged' && fail "$sup extends NeoForge types"
    echo "NeoForge interface $sup (no code) extracted"
done

# 4. compile the harness against this version and run it
rm -rf "$D/classes"
"$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP:$D/neoforge" -d "$D/classes" "$H/NeoForgeDecode.java" 2>"$D/javac.log" \
    || { cat "$D/javac.log"; fail "compile harness"; }
DECODE=("${FILES[@]}"); [ ${#LIVE[@]} -gt 0 ] && DECODE=()    # with --pack: decoded by NeoForgeLive below
( cd "$D/run" && "$J/java" -Xmx3G -cp "$D/classes:$CP:$D/neoforge" harness.NeoForgeDecode run "$SERVER" "$D/out" "${DECODE[@]}" ) \
    >"$D/log.txt" 2>"$D/stderr.log"
rc=$?
grep -E "^(Minecraft|recipe_|model:|vanilla:|detail|decoded|FAIL|HARNESS|###)" "$D/log.txt" | head -60
[ $rc = 0 ] || fail "see $D/log.txt"

# 5. 26.x: search markers inside the NeoForge payload (marker pack loaded by the server's own registry loader)
MARKERS=""
if [ "$PROTO" -ge 775 ]; then
    "$J/javac" -nowarn -encoding UTF-8 --release 25 -cp "$CP:$D/neoforge" -d "$D/classes" "$H/NeoForgeDecode.java" "$H/NeoForgeMarkers.java" \
        "$H/NeoForgeLive.java" "$H/../../tools/harness/client/LiveRegistry.java" \
        2>"$D/javac-markers.log" || { cat "$D/javac-markers.log"; fail "compile marker check"; }
    ( cd "$D/run" && "$J/java" -Xmx2G -cp "$D/classes:$CP:$D/neoforge" harness.NeoForgeMarkers "$D/markers" ) >"$D/markers.log" 2>>"$D/stderr.log" \
        || { grep -E "FAIL|MARKERS" "$D/markers.log"; fail "markers, see $D/markers.log"; }
    grep -E "^(marker pack|MARKERS)" "$D/markers.log"
    MARKERS=", search markers ok"
fi

# 6. live dumps with search markers (--pack)
if [ ${#LIVE[@]} -gt 0 ]; then
    [ "$PROTO" -ge 775 ] || fail "--pack: search markers exist for 26.x clients only"
    ( cd "$D/run" && "$J/java" -Xmx3G -cp "$D/classes:$CP:$D/neoforge" harness.NeoForgeLive --server "$SERVER" "${LIVE[@]}" "${FILES[@]}" ) \
        >"$D/live.log" 2>>"$D/stderr.log" || { grep -E "^(###|client|decoded|summary|FAIL|  MISMATCH|LIVE)" "$D/live.log" | head -40; fail "live dumps, see $D/live.log"; }
    grep -E "^(###|client|decoded|summary|LIVE)" "$D/live.log"
    MARKERS="$MARKERS, ${#FILES[@]} live dump(s) ok"
fi
echo "### $V ($PROTO): PASS (NeoForge $NF$MARKERS, log $D/log.txt)"
