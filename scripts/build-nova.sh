#!/usr/bin/env bash
# Builds nostalRE Nova and installs it on the Retroid Pocket Nova, over the installed one, so characters stay.
# Usage: scripts/build-nova.sh [--install | --install-only] [build-apk.sh options...]
#   (nothing)        builds out/nostalre.apk
#   --install        builds, then installs
#   --install-only   installs the last build
#   --no-backup      with either: install although the save could not be backed up
# Before installing: the APK must be com.nostalre.nova, signed with the installed app's key and not older; the servers
# must be stopped (they save as they stop); and the save is copied to backups/ (scripts/backup-save.sh). It never
# uninstalls and never clears data: either deletes every character.
set -euo pipefail
source "$(dirname "$0")/common.sh"
app=com.nostalre.nova
apk="$OUT/nostalre.apk"
build=true install=false backup=true
args=()
for arg in "$@"; do
	case "$arg" in
		--install) install=true ;;
		--install-only) install=true build=false ;;
		--no-backup) backup=false ;;
		--app-id) echo "build-nova.sh installs the real app only; for a test build use scripts/test-nova.sh" >&2; exit 1 ;;
		*) args+=("$arg") ;;
	esac
done
# the ${args[@]+...} form: bash 3.2 (macOS) takes an empty array for an unset one
if $build; then "$ROOT/scripts/build-apk.sh" ${args[@]+"${args[@]}"}; fi
$install || exit 0

[ -f "$apk" ] || { echo "no build at $apk" >&2; exit 1; }
got=$(apk_package "$apk")
[ "$got" = "$app" ] || { echo "$apk is '$got', not $app: not installing" >&2; exit 1; }

ANDROID_SERIAL=$(nova_serial)
export ANDROID_SERIAL
# asked in a way that fails when the device does not answer: "not installed" means that there is no save to back up
packages=$(adb shell pm list packages "$app" </dev/null | tr -d '\r')
installed=""
if grep -qx "package:$app" <<< "$packages"; then
	installed=$(adb shell pm path "$app" </dev/null | tr -d '\r' | sed -n 's/^package://p' | sed -n 1p)
	[ -n "$installed" ] || { echo "$app is installed, but the Nova does not say where: not installing" >&2; exit 1; }
fi
if [ -n "$installed" ]; then
	old=$(mktemp -d)
	trap 'rm -rf "$old"' EXIT
	adb pull "$installed" "$old/base.apk" </dev/null >/dev/null
	was=$(apk_signer "$old/base.apk") now=$(apk_signer "$apk")
	if [ -z "$now" ] || [ "$was" != "$now" ]; then
		echo "the build is signed with another key than the installed app: Android will not update it." >&2
		echo "  installed: ${was:-unknown}" >&2
		echo "  build:     ${now:-unsigned}" >&2
		echo "Do not uninstall to get around it: that deletes your characters. Build with the first key (docs/saves.md)." >&2
		exit 1
	fi
	if [ "$(apk_version_code "$apk")" -lt "$(apk_version_code "$old/base.apk")" ]; then
		echo "the build is older than the installed app ($(apk_version_code "$apk") < $(apk_version_code "$old/base.apk"))" >&2
		exit 1
	fi

	# an install kills the app at once: what the servers have not saved would be lost
	for try in $(seq 0 60); do
		[ -n "$(server_pids)" ] || break
		[ "$try" != 0 ] || echo "Close the app on the Nova (swipe it away from Recents) so its servers save; waiting up to a minute..."
		if [ "$try" = 60 ]; then echo "the servers are still running: not installing" >&2; exit 1; fi
		sleep 1
	done
	if $backup; then
		status=0
		GAME_APP=$app "$ROOT/scripts/backup-save.sh" || status=$?
		# 2: nothing to back up yet
		if [ "$status" != 0 ] && [ "$status" != 2 ]; then
			echo "no backup, so not installing (--no-backup installs anyway)" >&2
			exit 1
		fi
		if [ -n "$(server_pids)" ]; then echo "the app was opened again during the backup: close it and start over" >&2; exit 1; fi
	fi
fi
adb install -r "$apk" </dev/null
echo "Installed $(apk_version "$apk") on the Nova"
