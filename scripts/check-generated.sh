#!/usr/bin/env bash
# The client tables generated from rAthena's data still match it: regenerate each into a temporary file and compare
# with the one in the tree. A difference means rAthena changed (rerun the script) or someone edited the output.
#
# Usage: scripts/check-generated.sh
set -euo pipefail

source "$(dirname "$0")/common.sh"
"$PYTHON" -c 'import yaml' 2>/dev/null || { echo "PyYAML is missing: make setup" >&2; exit 1; }
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

stale=0
# FILE is under the client, or under BASE
check() {
    local script=$1 file=$2 base=${3:-$CLIENT} out
    out="$TMP/$(basename "$file")"
    "$PYTHON" "$ROOT/scripts/$script" "$RATHENA" "$out" >/dev/null || { echo "failed: scripts/$script" >&2; stale=1; return; }
    if ! cmp -s "$out" "$base/$file"; then
        echo "stale: $base/$file differs from scripts/$script's output; rerun it, don't edit the file" >&2
        stale=1
    fi
}
check skill-enum.py rust-ro/models/src/enums/skill_enums.rs
check effect-id.py rust-ro/models/src/enums/effect_id.rs
check item-tables.py lib/game/src/item_tables.rs
check package-tables.py lib/game/src/package_tables.rs
check upgrade-tables.py lib/game/src/upgrade_tables.rs
check job-tables.py lib/game/src/job_tables.rs
check skill-tree.py lib/game/src/skill_tree_tables.rs
check job-names.py android/app/src/main/java/io/github/siklyde/nostalre/JobNames.kt "$ROOT"
# the packet table needs the host servers' build (scripts/build-server.sh host), which a table check alone does not
if [ -f "$OUT/build/server-host/build.ninja" ]; then
    table="rathena-$PACKETVER"
    if ! "$ROOT/scripts/packetdb-dump.sh" "$TMP/$table.tsv" >/dev/null; then
        echo "failed: scripts/packetdb-dump.sh" >&2
        stale=1
    else
        for file in "$table.tsv" "$table-layout.tsv"; do
            cmp -s "$TMP/$file" "$CLIENT/lib/network/data/$file" ||
                { echo "stale: $CLIENT/lib/network/data/$file; rerun scripts/packetdb-dump.sh" >&2; stale=1; }
        done
    fi
else
    echo "not checked: the packet table (no host servers' build)" >&2
fi
exit $stale
