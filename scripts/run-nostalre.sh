#!/usr/bin/env bash
# Desktop trial of nostalre-client (native Rust/wgpu RO client) against our servers, built for its packet
# version. Builds the servers and a database (account tester/tester, GM) on first use, points the client's
# config.json at game-data/ and the local login server, then runs both. Quitting the client stops the servers it
# started; servers already running for that version are used as they are.
# The client speaks one packet version (PACKETVER, common.sh) to a Renewal server.
# Needs: nostalre-client checked out (the client is built incrementally before each run).
# Usage: scripts/run-nostalre.sh   (NOSTALRE_DIR=<checkout>, default client/;
#   NOSTALRE_ERA=classic for the pre-renewal world;
#   NOSTALRE_TRACE=0 to trace only unhandled packets;
#   NOSTALRE_SCRIPT=<file> NOSTALRE_CHAR_ID=<id>: log in as tester, enter that character and run the script,
#   see scripts/run-nostalre-script.sh)
set -euo pipefail
source "$(dirname "$0")/common.sh"

if other_world_runs; then
	echo "the $(cat "$OUT/logs/servers-era") world's servers are running: stop them first" >&2
	exit 1
fi
client="$CLIENT"
client_info="$(native_client_info "$client")"
exe="${client_info##*$'\n'}"
# always build: a no-op when nothing changed, and a run never shows a client older than the code
( cd "$client" && cargo build -q --release --bin "${exe##*/}" )
[ -x "$HOST_BIN/map-server" ] || "$ROOT/scripts/build-server.sh" host "$ERA"
[ -f "$HOST_DB/ragnarok.db" ] || RA_DB="$HOST_DB/ragnarok.db" "$ROOT/scripts/make-db.sh" --test-account

# what the app writes, for the desktop; everything else the client keeps as it wrote it
python3 -I "$ROOT/scripts/client_config.py" "$client" "$ROOT/game-data" "$OUT" "$ERA"

logs="$OUT/logs"
if port_open 6900; then
	echo "servers already running: using them"
else
	rm -f "$logs/map.log" # the wait below must not find the last run's line
	"$ROOT/scripts/run-servers.sh" &
	servers=$!
	trap 'kill $servers 2>/dev/null; wait' EXIT INT TERM
	wait_for_line 180 'Map-server connected to char-server' "$logs/map.log" ||
		{ echo "the servers did not come up in 3 minutes (see $logs)" >&2; exit 1; }
fi

# the client reads config.json from the working directory; NOSTALRE_LOG gives a second client its own log
( cd "$client" && "$exe" ) 2>&1 | tee "${NOSTALRE_LOG:-$logs/nostalre-client.log}"
