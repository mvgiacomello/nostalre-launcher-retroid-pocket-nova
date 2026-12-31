#!/usr/bin/env bash
# The client tables generated from rAthena's data still match it: regenerate each into a temporary file and compare
# with the one in the tree. A difference means rAthena changed (rerun the script) or someone edited the output.
#
# Usage: scripts/check-generated.sh [--write]   (--write puts the new tables in place instead of comparing; the packet
#   table needs the host servers built from the same source: scripts/build-server.sh host)
set -euo pipefail

source "$(dirname "$0")/common.sh"
"$PYTHON" -c 'import yaml' 2>/dev/null || { echo "PyYAML is missing: make setup" >&2; exit 1; }
write=false
case "${1:-}" in
    "") ;;
    --write) write=true ;;
    *) echo "unknown option: $1" >&2; exit 1 ;;
esac
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

stale=0
# same NEW OLD: whether the table in the tree is the new one; with --write it is made so
same() {
    cmp -s "$1" "$2" && return
    $write || return 1
    cp "$1" "$2"
    echo "wrote $2"
}
# FILE is under the client, or under BASE
check() {
    local script=$1 file=$2 base=${3:-$CLIENT} out
    out="$TMP/$(basename "$file")"
    "$PYTHON" "$ROOT/scripts/$script" "$RATHENA" "$out" >/dev/null || { echo "failed: scripts/$script" >&2; stale=1; return; }
    if ! same "$out" "$base/$file"; then
        echo "stale: $base/$file differs from scripts/$script's output; make generate, don't edit the file" >&2
        stale=1
    fi
}
check skill-enum.py rust-ro/models/src/enums/skill_enums.rs
check effect-id.py rust-ro/models/src/enums/effect_id.rs
check item-tables.py lib/game/src/item_tables.rs
check package-tables.py lib/game/src/package_tables.rs
check game-master.py lib/game/data/game_master.tsv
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
            same "$TMP/$file" "$CLIENT/lib/network/data/$file" ||
                { echo "stale: $CLIENT/lib/network/data/$file; make generate" >&2; stale=1; }
        done
    fi
else
    echo "not checked: the packet table (no host servers' build)" >&2
fi
exit $stale
