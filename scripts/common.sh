# Shared paths and settings, sourced by the other scripts.
# shellcheck shell=bash disable=SC2034 # its variables are theirs to use
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# build output, databases and logs; NOSTALRE_OUT=<dir> keeps a second set (the tests, another server checkout)
OUT="${NOSTALRE_OUT:-$ROOT/out}"
# the rAthena checkout: the server/ submodule, or another one (RATHENA_DIR)
RATHENA="${RATHENA_DIR:-$ROOT/server}"
BRIDGE="$ROOT/bridge"
# the nostalRE checkout: the client/ submodule, or another one (NOSTALRE_DIR)
CLIENT="${NOSTALRE_DIR:-$ROOT/client}"
GAME_DATA="$ROOT/game-data"

# nostalRE speaks one packet version, 20250716 (`rathena_table::PACKETVER`), to Renewal servers: the servers are
# built for it (docs in client/docs/packet-status-20250716.md)
PACKETVER=20250716
ANDROID_API=26
ANDROID_ABI=arm64-v8a
case "$(uname -s)" in
	Darwin)
		SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}" NDK_HOST=darwin-x86_64
		# Homebrew's own Rust has no Android target and hides rustup's; Gradle's JDK is not on the PATH either
		PATH="$HOME/.cargo/bin:/opt/homebrew/opt/rustup/bin:$PATH:$SDK/platform-tools"
		[ -n "${JAVA_HOME:-}" ] || ! [ -d /opt/homebrew/opt/openjdk@17 ] ||
			export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
		;;
	*) SDK="${ANDROID_HOME:-$HOME/Android/Sdk}" NDK_HOST=linux-x86_64 ;;
esac
export ANDROID_HOME="$SDK"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/30.0.16248370}"
NDK_PREBUILT="$NDK/toolchains/llvm/prebuilt/$NDK_HOST"
NDK_BIN="$NDK_PREBUILT/bin"
# the world the host scripts run, NOSTALRE_ERA=renewal|classic: its servers (build-server.sh host <era>) and its own
# database, as in the app
ERA="${NOSTALRE_ERA:-renewal}"
if [ "$ERA" = classic ]; then ERA_SUFFIX=-classic; else ERA_SUFFIX=""; fi
HOST_BIN="$OUT/host/bin$ERA_SUFFIX"
HOST_DB="$OUT/db$ERA_SUFFIX"
# the project's own Python, with what the table generators need (make setup), else the system's
PYTHON="$ROOT/out/venv/bin/python3"
[ -x "$PYTHON" ] || PYTHON=python3
# skill spam test: one cast every this many ms
SKILL_SPAM_CAST_MS=800

# Whether something accepts connections on 127.0.0.1:$1 (bash's own /dev/tcp: macOS has no ss)
port_open() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

# Whether run-servers.sh's servers for the other world are up, on port ${1:-6900}: both worlds use the same ports, and a
# client of one must not play on the other
other_world_runs() {
	local running
	running=$(cat "$OUT/logs/servers-era" 2>/dev/null) || return 1
	[ "$running" != "$ERA" ] && port_open "${1:-6900}"
}

# Waits up to $1 s for a line of file $3 to contain $2 (not every macOS has timeout). Returns 1 when none came.
wait_for_line() {
	local tries=$1
	until grep -aqF "$2" "$3" 2>/dev/null; do
		[ "$tries" -gt 0 ] || return 1
		tries=$((tries - 1))
		sleep 1
	done
}

# grep -aoP for every system: each match of the Perl expression $1, one a line, in the files (or stdin) after it. \K
# leaves out what is before it. macOS's grep has no -P.
grep_matches() {
	local re=$1
	shift
	RE="$re" perl -ne 'BEGIN { $re = qr/$ENV{RE}/ } while (/$re/g) { print "$&\n" }' "$@"
}

# The newest Android build tools' folder
build_tools() {
	local dir
	# shellcheck disable=SC2012 # version folders: no odd names, and sort -V orders them
	dir=$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)
	[ -n "$dir" ] || { echo "no Android build tools in $SDK" >&2; return 1; }
	echo "$dir"
}

# The app ID inside an APK file
apk_package() { "$(build_tools)/aapt2" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }

apk_version_code() { "$(build_tools)/aapt2" dump badging "$1" | sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p"; }
apk_version() { "$(build_tools)/aapt2" dump badging "$1" | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p"; }
# The SHA-256 of the certificate an APK is signed with; empty when it is not signed
apk_signer() {
	"$(build_tools)/apksigner" verify --print-certs "$1" 2>/dev/null |
		sed -n 's/.*certificate SHA-256 digest: *\([0-9a-f]*\).*/\1/p' | head -1
}

# The Nova's adb serial, by its model: never whatever else is plugged in. ADB_SERIAL picks one of several, and must
# still be a Nova.
nova_serial() {
	local serial model
	command -v adb >/dev/null || { echo "adb is not on the PATH ($SDK/platform-tools)" >&2; return 1; }
	for serial in ${ADB_SERIAL:-$(adb devices | awk '$2 == "device" { print $1 }')}; do
		model=$(adb -s "$serial" shell getprop ro.product.model </dev/null | tr -d '\r')
		if [ "$model" = "Retroid Pocket Nova" ]; then
			echo "$serial"
			return 0
		fi
	done
	echo "no authorized Retroid Pocket Nova found (check 'adb devices')" >&2
	return 1
}

native_client_info() {
	( cd "$1" && cargo metadata --offline --no-deps --format-version 1 ) | python3 -c '
import json, sys
metadata = json.load(sys.stdin)
package, = (p for p in metadata["packages"] if p["name"] == "nostalre-client")
library, = (t for t in package["targets"] if "cdylib" in t["crate_types"])
binary, = (t for t in package["targets"] if "bin" in t["kind"])
print(package["name"])
print(metadata["target_directory"] + "/aarch64-linux-android/release/lib" + library["name"] + ".so")
print(metadata["target_directory"] + "/release/" + binary["name"])
'
}

# CMake arguments for an NDK cross build
android_cmake_args() {
	echo -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
		-DANDROID_ABI="$ANDROID_ABI" \
		-DANDROID_PLATFORM="android-$ANDROID_API"
}

# rAthena's import/ override folders, fresh from import-tmpl where missing (the servers warn without them)
server_imports() {
	local tmpl
	for tmpl in "$1"/conf/import-tmpl "$1"/conf/msg_conf/import-tmpl "$1"/db/import-tmpl; do
		[ -d "${tmpl%-tmpl}" ] || cp -r "$tmpl" "${tmpl%-tmpl}"
	done
}

# conf, db and npc of the server checkout into folder $1, as the app ships them: tracked files only, import/ fresh from
# import-tmpl, so local server tweaks (git ignored) stay out
stage_server() {
	mkdir -p "$1"
	( cd "$RATHENA" && git ls-files -z conf db npc | tar --null -T - -cf - ) | tar -xf - -C "$1"
	server_imports "$1"
}

# server.zip and a new ragnarok.db into folder $1, as the APK carries them; nothing to do when they are from the same
# source already
stage_assets() {
	local dest=$1 work="$1.partial" from
	from="$(git -C "$RATHENA" rev-parse HEAD) $(git -C "$RATHENA" diff HEAD -- conf db npc sql-files tools | git hash-object --stdin)"
	if [ -f "$dest/server.zip" ] && [ -f "$dest/ragnarok.db" ] && [ "$(cat "$dest.from" 2>/dev/null)" = "$from" ]; then return 0; fi
	rm -rf "$work" "$dest.from" && mkdir -p "$work" "$dest"
	stage_server "$work/server"
	( cd "$work/server" && python3 -I -m zipfile -c "$work/server.zip" conf db npc )
	RA_DB="$work/ragnarok.db" "$ROOT/scripts/make-db.sh" --force
	# a log left beside the old database is not this one's
	rm -f "$dest"/ragnarok.db*
	mv "$work/server.zip" "$work/ragnarok.db" "$dest/"
	rm -rf "$work"
	echo "$from" > "$dest.from"
}

# The PIDs of game servers running on the device, of any copy of the app (they share the ports); empty when none do
server_pids() {
	adb shell "pidof libloginserver.so libcharserver.so libmapserver.so libloginserverclassic.so libcharserverclassic.so libmapserverclassic.so" \
		</dev/null 2>/dev/null | tr -d '\r' || true
}

# A GM command (or any line) into the chat of the native game on the USB-connected device: Enter opens the chat
# line, the text goes in as key events (spaces as %s), Enter sends it
game_chat() {
	adb shell "input keyevent KEYCODE_ENTER; input text '${1// /%s}'; input keyevent KEYCODE_ENTER"
	sleep 0.15
}

GAME_APP=${GAME_APP:-com.nostalre.nova}
# the activities keep upstream's Kotlin package
GAME_PACKAGE=io.github.siklyde.nostalre

# A query on the device server's database (files/save/ragnarok.db with its WAL), on a copy taken in one go (tar):
# a copy torn by a checkpoint fails the query, and is taken again. Returns 1 when three copies fail.
device_sql() {
	local dir try out
	dir=$(mktemp -d)
	for try in 1 2 3; do
		rm -f "$dir"/ragnarok.db*
		adb exec-out "run-as $GAME_APP sh -c 'cd files/save && tar -cf - ragnarok.db*'" 2>/dev/null | tar -xf - -C "$dir" 2>/dev/null
		if out=$(sqlite3 "$dir/ragnarok.db" "$1" 2>/dev/null); then
			rm -rf "$dir"
			printf '%s\n' "$out"
			return 0
		fi
		sleep 0.5
	done
	rm -rf "$dir"
	echo "the device database could not be read" >&2
	return 1
}

# A count from device_sql, never empty: anything but a number is a failure, not a 0
device_count() {
	local n
	n=$(device_sql "$1") || return 1
	[[ $n =~ ^[0-9]+$ ]] || { echo "the device database answered '$n' instead of a number" >&2; return 1; }
	echo "$n"
}

# The device's clock, as the server writes it into its logs
device_now() { adb shell "date '+%Y-%m-%d %H:%M:%S'" | tr -d '\r'; }

sql_text() { printf "'%s'" "${1//\'/\'\'}"; }

# Whether the game screen itself is in front (not the app's hub, another app or a launcher): keys and taps go to
# whatever is, and on a launcher Enter opens things
game_in_front() {
	adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep -q "$GAME_APP/$GAME_PACKAGE.GameActivity"
}

# Before typing into the game: the screen awake (woken if asleep; input stalls while it is off), not locked, and
# the game in front. Returns 1 with the reason otherwise.
game_ready() {
	if ! adb shell dumpsys power | grep -q 'mWakefulness=Awake'; then
		adb shell input keyevent KEYCODE_WAKEUP
		sleep 1
	fi
	if adb shell dumpsys window | grep -q 'isKeyguardShowing=true'; then
		echo "the device is locked: unlock it and start again" >&2
		return 1
	fi
	if ! game_in_front; then
		echo "the game is not in front: open it and enter the game" >&2
		return 1
	fi
}

# The character in game: the last one selected
game_character() { device_sql "SELECT name FROM charlog WHERE char_msg = 'char select' ORDER BY id DESC LIMIT 1"; }

# Whether the server logged this command after row $2 and at or after time $3 (atcommandlog), looking for 5 s: one
# copy of the database can miss a fresh row, so a command is not taken as lost (and sent again: a toggle sent twice
# undoes itself) sooner. The time keeps an older identical command from counting when a stale copy gave too low a
# row. Returns 2 when the database cannot be read.
game_logged() {
	local i n
	for i in 1 2 3 4 5; do
		n=$(device_count "SELECT COUNT(*) FROM atcommandlog WHERE atcommand_id > $2 AND atcommand_date >= $(sql_text "$3") AND command = $(sql_text "$1")") || return 2
		[ "$n" -gt 0 ] && return 0
		sleep 1
	done
	return 1
}

# An @command into the game, confirmed in the server's command log. rAthena logs only commands that succeed, so a
# missing row means one of two things, told apart by a probe that always succeeds and cannot be mistaken for any
# other row (@me with a random word): the server refused the command (the probe arrives: returns 1), or the input
# went nowhere. Then two fixes are tried, each followed by one more try: Enter alone (the chat line was already
# open, so game_chat's own Enters closed and reopened it around the text), then the death menu's first button
# (Return to last save point, at 958,620 on the RP6). Input still lost, or the database unreadable: returns 1, and
# from then on at once (GAME_BLOCKED), since a cleanup after it would only wait on the same.
game_command() {
	local command=$1 last since fix probe status
	[ -z "${GAME_BLOCKED:-}" ] || return 1
	if ! last=$(device_count "SELECT COALESCE(MAX(atcommand_id), 0) FROM atcommandlog") || ! since=$(device_now); then
		GAME_BLOCKED=1
		return 1
	fi
	for fix in none enter death-menu; do
		if ! game_in_front; then
			echo "the game left the front: no more keys sent" >&2
			GAME_BLOCKED=1
			return 1
		fi
		case "$fix" in
			enter) adb shell input keyevent KEYCODE_ENTER; sleep 0.5 ;;
			death-menu) adb shell input tap 958 620; sleep 3 ;;
		esac
		game_chat "$command"
		game_logged "$command" "$last" "$since"
		status=$?
		[ "$status" = 0 ] && return 0
		[ "$status" = 2 ] && break
		probe="@me probe-$RANDOM$RANDOM"
		game_chat "$probe"
		game_logged "$probe" "$last" "$since"
		status=$?
		if [ "$status" = 0 ]; then
			echo "the server refused $command" >&2
			return 1
		fi
		[ "$status" = 2 ] && break
	done
	[ "$status" = 2 ] || echo "the game never received $command (chat blocked by a window?)" >&2
	GAME_BLOCKED=1
	return 1
}

# Monster immunity (@monsterignore, alias @battleignore) is a toggle that resets when a character is selected, so its
# state is the number of toggles since then: on (odd) or off (even). Toggles only when it is not already as wanted;
# returns 1 when the state cannot be read.
set_immunity() {
	local want=$1 name since toggles
	name=$(game_character) && [ -n "$name" ] || { echo "no character in game" >&2; return 1; }
	since=$(device_sql "SELECT time FROM charlog WHERE char_msg = 'char select' AND name = $(sql_text "$name") ORDER BY id DESC LIMIT 1") && [ -n "$since" ] || return 1
	toggles=$(device_count "SELECT COUNT(*) FROM atcommandlog WHERE char_name = $(sql_text "$name") AND command IN ('@monsterignore', '@battleignore') AND atcommand_date >= $(sql_text "$since")") || return 1
	if { [ "$want" = on ] && [ $((toggles % 2)) = 0 ]; } || { [ "$want" = off ] && [ $((toggles % 2)) = 1 ]; }; then
		game_command '@monsterignore'
	fi
}
