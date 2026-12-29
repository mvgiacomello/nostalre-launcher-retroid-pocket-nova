#!/usr/bin/env bash
# Runs rAthena's login, char and map servers on this machine (SQLite, out/db), for nostalRE on the desktop
# (scripts/run-nostalre.sh starts them itself). Ctrl+C stops them.
# Needs: scripts/build-server.sh host, make-db.sh.
# Usage: scripts/run-servers.sh   (NOSTALRE_ERA=classic: the pre-renewal world, build-server.sh host classic)
# SECOND_MAP_SERVER=<map> runs a second map server (port 5122) that alone loads that map: a warp there is a
# map-server move (0x0ac7). The configuration files stay as they are; the two servers read generated ones.
set -euo pipefail
source "$(dirname "$0")/common.sh"

logs="$OUT/logs"
db="$HOST_DB"
mkdir -p "$logs"
rm -f "$logs/map.log" # the ready wait below must not find the last run's line
[ -f "$db/ragnarok.db" ] || { echo "no database, run scripts/make-db.sh first (RA_DB=$db/ragnarok.db)" >&2; exit 1; }

if other_world_runs; then echo "the $(cat "$logs/servers-era") world's servers are running: stop them first" >&2; exit 1; fi
echo "$ERA" > "$logs/servers-era"
trap 'kill $(jobs -p) 2>/dev/null; wait' EXIT INT TERM
server_imports "$RATHENA"

second_map="${SECOND_MAP_SERVER:-}"
first_conf=() second_conf=""
if [ -n "$second_map" ]; then
	confs="$OUT/second-map-server"
	mkdir -p "$confs"
	rm -f "$logs/map2.log"
	printf 'import: conf/map_athena.conf\ndelmap: %s\n' "$second_map" > "$confs/first.conf"
	printf 'import: conf/map_athena.conf\ndelmap: all\nmap: %s\nmap_port: 5122\n' "$second_map" > "$confs/second.conf"
	first_conf=(--map-config "$confs/first.conf")
	second_conf="$confs/second.conf"
fi

(
	# its own trap, on the servers' PIDs: killing the subshell alone leaves them running
	pids=""
	trap 'kill $pids 2>/dev/null; wait' EXIT INT TERM
	cd "$RATHENA"
	export RA_SQLITE_DIR="$db" PATH="$HOST_BIN:$PATH"
	# started through PATH: rathena changes into the binary's directory when given a path
	login-server > "$logs/login.log" 2>&1 &
	pids="$pids $!"
	sleep 1; char-server > "$logs/char.log" 2>&1 &
	pids="$pids $!"
	sleep 1; map-server ${first_conf[@]+"${first_conf[@]}"} > "$logs/map.log" 2>&1 &
	pids="$pids $!"
	if [ -n "$second_conf" ]; then
		map-server --map-config "$second_conf" > "$logs/map2.log" 2>&1 &
		pids="$pids $!"
	fi
	wait
) &

for log in map ${second_map:+map2}; do
	wait_for_line 180 'Map-server connected to char-server' "$logs/$log.log" ||
		{ echo "the servers did not come up in 3 minutes (see $logs)" >&2; exit 1; }
done
echo "Ready: login server on 127.0.0.1:6900  (logs in $logs)"
wait
