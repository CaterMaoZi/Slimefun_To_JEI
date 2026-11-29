#!/bin/bash
# Runs fetch.sh and run.sh for every version of versions.txt. Usage: run-all.sh <refs-dir> <plugin-classes-dir> <work-dir>
# Prints one PASS / FAIL line per client version; exit code 0 only when all passed.
# SPDX-License-Identifier: Apache-2.0
set -uo pipefail
[ $# -ge 3 ] || { sed -n 2,3p "$0"; exit 2; }
H=$(cd "$(dirname "$0")" && pwd)
"$H/fetch.sh" "$1" || exit 1
rc=0; summary=()
for v in $(grep -v '^#' "$H/versions.txt" | awk 'NF{print $1}'); do
    out=$("$H/run.sh" "$v" "$1" "$2" "$3" 2>&1); r=$?
    echo "$out"
    summary+=("$(echo "$out" | grep '^### ' | tail -1)")
    [ $r = 0 ] || rc=1
done
echo; echo "=== summary"; printf '%s\n' "${summary[@]}"
echo "### overall: $([ $rc = 0 ] && echo PASS || echo FAIL)"
exit $rc
