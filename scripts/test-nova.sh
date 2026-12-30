#!/usr/bin/env bash
# End-to-end test on the Retroid Pocket Nova: installs a separate TEST app (com.nostalre.nova.test, its own data),
# starts it, makes a character through the hub, enters the game, opens the main windows, visits five maps, leaves, and
# checks that nothing crashed, no new file is missing and the save has it all. About five minutes; hands off meanwhile.
# The real app is never installed, stopped or written to. The two share the server ports, so the test does not
# start while any game server runs. Each has its own backup folder in the shared storage: the real app's is copied to this
# machine first, and the run fails if it changed.
# Usage: scripts/test-nova.sh [--apk FILE | --skip-native] [--game-dir DIR] [--keep]
#   --apk: test this APK (it must be the test app) instead of building one; --skip-native: package the last native build
#   --game-dir: the game files' folder on the device (default: the one the installed nostalRE Nova uses, read only)
#   --keep: leave the test app installed after a run
# Results: out/nova-test/<time>/: a screenshot per step, the client's and servers' logs, summary.txt
set -euo pipefail
source "$(dirname "$0")/common.sh"

REAL_APP=com.nostalre.nova
# fixed on purpose, never from the environment: this app gets uninstalled
GAME_APP=com.nostalre.nova.test
ACCOUNT=novatest
PASSWORD=ragnarokoffline # Account.kt's
CHARACTER=NovaTest
MAPS=(prontera geffen payon prt_fild08 pay_dun00)
WINDOWS=(ToggleInventory ToggleEquipment ToggleSkillTree ToggleStatus ToggleQuest ToggleParty ToggleWorldMap ToggleGraphicOptions)
SHARED_BACKUPS="/sdcard/nostalRE Nova"
# the test app's own (Saves.kt), removed after a run
TEST_BACKUPS="/sdcard/nostalRE Nova test"

apk="" native=() game_dir="" keep=false
while [ $# -gt 0 ]; do
	case "$1" in
		--apk) apk="${2:?--apk needs a file}"; shift ;;
		--skip-native) native=(--skip-native) ;;
		--game-dir) game_dir="${2:?--game-dir needs a folder}"; shift ;;
		--keep) keep=true ;;
		*) echo "unknown option: $1" >&2; exit 1 ;;
	esac
	shift
done

ANDROID_SERIAL=$(nova_serial)
export ANDROID_SERIAL
if [ -n "$(server_pids)" ]; then
	echo "a game is running on the Nova: close it first (swipe it away, so it saves)" >&2
	exit 1
fi
if adb shell dumpsys window </dev/null | grep -q 'isKeyguardShowing=true'; then
	echo "the Nova is locked: unlock it and start again" >&2
	exit 1
fi

if [ -z "$apk" ]; then
	"$ROOT/scripts/build-apk.sh" ${native[@]+"${native[@]}"} --app-id "$GAME_APP" --app-name "nostalRE Test"
	apk="$OUT/$GAME_APP.apk"
fi
[ "$(apk_package "$apk")" = "$GAME_APP" ] || { echo "$apk is not the test app ($GAME_APP)" >&2; exit 1; }

if [ -z "$game_dir" ]; then
	game_dir=$(adb shell run-as "$REAL_APP" cat shared_prefs/game.xml </dev/null 2>/dev/null | tr -d '\r' |
		sed -n 's/.*<string name="game_dir">\(.*\)<\/string>.*/\1/p' || true)
fi
game_dir=${game_dir:-/storage/emulated/0/nostalRE}
adb shell "ls '$game_dir/data.grf'" </dev/null >/dev/null 2>&1 || { echo "no data.grf in $game_dir on the Nova (--game-dir)" >&2; exit 1; }

run="$OUT/nova-test/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$run"
echo "Results in $run"
fails=0
ok() { echo "ok    $1" | tee -a "$run/summary.txt"; }
bad() { echo "FAIL  $1" | tee -a "$run/summary.txt"; fails=$((fails + 1)); }
shot() { adb exec-out screencap -p </dev/null > "$run/$1.png"; }
# standard input into a file of the test app's own
put() { adb shell -T "run-as $GAME_APP sh -c 'cat > $1'"; }
app_file() { adb exec-out "run-as $GAME_APP cat $1" </dev/null 2>/dev/null; }
# the app's records of what died (ExitRecords.kt), a folder each: a server that crashed is running again a moment later,
# and its log is a new one
exits() { adb exec-out "run-as $GAME_APP sh -c 'cd files/logs/exits 2>/dev/null && ls'" </dev/null 2>/dev/null | tr -d '\r' || true; }
# without the folder (the real app was never on this device) an empty list, not an error
listing() { adb shell "[ -d '$SHARED_BACKUPS' ] || exit 0; cd '$SHARED_BACKUPS' && find . -type f -exec md5sum {} +" </dev/null | tr -d '\r' | sort -k2; }
key() { adb shell input keyevent "$1" </dev/null; }
# wait_until <seconds> <command...>
wait_until() {
	local end=$((SECONDS + $1))
	shift
	until "$@"; do
		[ $SECONDS -lt $end ] || return 1
		sleep 1
	done
}
stop() {
	bad "$1"
	shot "stopped" || true
	exit 1
}
finish() {
	local status=$?
	trap - EXIT
	app_file files/client.log > "$run/client.log" || true
	for server in login-server char-server map-server grf-server; do
		app_file "files/logs/$server.log" > "$run/$server.log" || true
	done
	if [ -n "$(exits)" ]; then
		adb exec-out "run-as $GAME_APP tar -cf - -C files/logs exits" </dev/null 2>/dev/null | tar -xf - -C "$run" 2>/dev/null || true
	fi
	adb logcat -b crash -d </dev/null > "$run/crash.txt" 2>/dev/null || true
	if [ -n "$stay_on" ]; then adb shell settings put global stay_on_while_plugged_in "$stay_on" </dev/null || true; fi
	adb shell am force-stop "$GAME_APP" </dev/null || true
	if ! $keep; then
		adb uninstall "$GAME_APP" </dev/null >/dev/null 2>&1 || true
		adb shell "rm -rf '$TEST_BACKUPS'" </dev/null || true
	fi
	listing > "$run/backups-after.txt" || true
	if ! cmp -s "$run/backups-before.txt" "$run/backups-after.txt"; then
		bad "the shared backup folder changed during the test; the copy from before is in $run/shared-backups"
	fi
	if [ "$status" = 0 ] && [ "$fails" = 0 ]; then echo "PASSED: $run"; else echo "FAILED: $run" >&2; exit 1; fi
	exit 0
}

# nobody touches the screen for minutes, and the game's own does not keep it on. The player's setting comes back at the end
stay_on=$(adb shell settings get global stay_on_while_plugged_in </dev/null | tr -d '\r')
[[ $stay_on =~ ^[0-9]+$ ]] || stay_on=0
listing > "$run/backups-before.txt"
if [ -s "$run/backups-before.txt" ]; then adb pull "$SHARED_BACKUPS" "$run/shared-backups" </dev/null >/dev/null; fi
trap finish EXIT
adb shell svc power stayon true </dev/null

# --- a fresh test app, set up as a player would have it -------------------------
adb uninstall "$GAME_APP" </dev/null >/dev/null 2>&1 || true
adb install "$apk" </dev/null >/dev/null
adb shell appops set --uid "$GAME_APP" MANAGE_EXTERNAL_STORAGE allow </dev/null
adb shell pm grant "$GAME_APP" android.permission.POST_NOTIFICATIONS </dev/null 2>/dev/null || true
adb shell run-as "$GAME_APP" mkdir -p shared_prefs files/save </dev/null
prefs() { printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>%s</map>\n" "$1"; }
prefs "<string name=\"game_dir\">$game_dir</string>" | put shared_prefs/game.xml
prefs "<string name=\"username\">$ACCOUNT</string>" | put shared_prefs/account.xml
# asked on a first start, each a screen before the hub
prefs '<boolean name="offered" value="true" />' | put shared_prefs/english.xml
prefs '<boolean name="asked" value="true" />' | put shared_prefs/play_style.xml
# the app's own new database, with its account made a game master: the script warps
seed="$run/seed.db"
RA_DB="$seed" "$ROOT/scripts/make-db.sh" --force >/dev/null
sqlite3 "$seed" "INSERT INTO login (userid, user_pass, sex, email, group_id) VALUES ('$ACCOUNT', '$PASSWORD', 'M', 'a@a.com', 99)"
rm -f "$seed-wal" "$seed-shm"
put files/save/ragnarok.db < "$seed"
{
	echo "wait 5"
	echo "shot 10-arrived"
	echo "wait 2"
	for window in "${WINDOWS[@]}"; do
		printf 'menu %s\nwait 2\nshot 20-%s\nwait 2\nescape\nwait 1\n' "$window" "$window"
	done
	for map in "${MAPS[@]}"; do
		printf 'chat @warp %s\nwait_map %s\nwait 4\nshot 30-%s\nwait 2\n' "$map" "$map" "$map"
	done
	# an NPC's dialog, with its portrait: the Healer stands in Prontera
	printf 'chat @warp prontera 156 187\nwait_map prontera\nwait 3\ntalk\nwait 2\nshot 40-dialog\nwait 2\nescape\nwait 1\n'
	echo "quit"
} > "$run/script.txt"
put files/test-script.txt < "$run/script.txt"
echo "NOSTALRE_SCRIPT=test-script.txt" | put files/env.txt
adb logcat -b crash -c </dev/null

# --- the hub ----------------------------------------------------------------------
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell am start -W -n "$GAME_APP/$GAME_PACKAGE.MainActivity" </dev/null >/dev/null
servers_ready() { app_file files/logs/map-server.log | grep -aq 'Map-server connected to char-server'; }
wait_until 180 servers_ready || stop "the servers did not come up"
ok "the servers are up"
sleep 3
shot 00-hub
key KEYCODE_BUTTON_X
sleep 2
# the name's field, wherever the layout has it. uiautomator gives up when the screen does not come to rest, and the
# character on it moves: then where the Nova's 1280x960 has it
field=$(adb exec-out uiautomator dump /dev/tty </dev/null 2>/dev/null | tr '>' '\n' | grep 'class="android.widget.EditText"' |
	sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | head -1 || true)
if [ -n "$field" ]; then
	read -r left top right bottom <<< "$field"
	adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2)) </dev/null
else
	adb shell input tap 260 748 </dev/null
fi
sleep 1
adb shell input text "$CHARACTER" </dev/null
sleep 1
shot 01-new-character
key KEYCODE_BUTTON_START
created() { [ "$(device_count "SELECT COUNT(*) FROM char WHERE name = '$CHARACTER'" 2>/dev/null)" = 1 ]; }
wait_until 30 created || stop "the hub did not make the character"
ok "character created in the hub"
sleep 3
shot 02-hub-with-character

# --- the game -----------------------------------------------------------------------
key KEYCODE_BUTTON_A
game_runs() { [ -n "$(adb shell pidof "$GAME_APP:game" </dev/null | tr -d '\r')" ]; }
wait_until 60 game_runs || stop "the game did not start"
played() { grep -aqE 'script done|script: Quit' "$run/client.log"; }
taken=0 end=$((SECONDS + 420)) arrive=$((SECONDS + 60))
while :; do
	app_file files/client.log > "$run/client.log" || true
	# one screenshot per "script shot" line, as it comes
	shots=$(sed -n 's/.*script shot \([A-Za-z0-9_-]*\).*/\1/p' "$run/client.log")
	count=$(printf '%s' "$shots" | grep -c . || true)
	if [ "$count" -gt "$taken" ]; then
		shot "$(printf '%s\n' "$shots" | tail -1)"
		taken=$count
	fi
	if played; then break; fi
	if ! game_runs; then
		# it may have quit between the two looks
		app_file files/client.log > "$run/client.log" || true
		played || stop "the game ended before its script did"
		break
	fi
	[ "$taken" -gt 0 ] || [ $SECONDS -lt $arrive ] || stop "the game did not get past its loading screen in a minute"
	[ $SECONDS -lt $end ] || stop "the script did not finish in 7 minutes"
	sleep 0.3
done
ok "played the script ($taken screenshots)"
game_gone() { ! game_runs; }
wait_until 30 game_gone || bad "the game did not close"

# --- what it left -----------------------------------------------------------------
if python3 "$ROOT/tests/device/check_log.py" "$run/client.log" --maps "$(IFS=,; echo "${MAPS[*]}")" > "$run/findings.txt"; then
	ok "client log"
else
	bad "client log:"
	sed 's/^/        /' "$run/findings.txt" | tee -a "$run/summary.txt"
fi
adb logcat -b crash -d </dev/null > "$run/crash.txt"
if grep -q "$GAME_APP" "$run/crash.txt"; then bad "a crash is in $run/crash.txt"; else ok "no crash"; fi
died=$(exits | sed 's/^[0-9]*-[0-9]*-[0-9]*-//' | sort | uniq -c | awk '{ printf "%s%s (%s)", sep, $2, $1; sep = ", " }')
if [ -n "$died" ]; then bad "died during the test: $died; see $run/exits"; else ok "every server stayed up"; fi
saved() { [ "$(device_sql "SELECT last_map FROM char WHERE name = '$CHARACTER' AND online = 0" 2>/dev/null)" = prontera ]; }
if wait_until 60 saved; then ok "the character is saved where it was left"; else bad "the save does not have the character in Prontera"; fi
