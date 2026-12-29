#!/usr/bin/env bash
# Copies the app's saves off the Nova, into backups/<time>/: files/save with every world's database (characters,
# storage, everything the servers keep) and the client's config.json. Each database copy is checked before it counts.
# The app may run meanwhile: SQLite's log travels with the database, and a copy torn by a checkpoint is taken again.
# Needs a debuggable build (run-as), which scripts/build-apk.sh makes without --release.
# Usage: scripts/backup-save.sh   (GAME_APP=<app ID>, default com.nostalre.nova; BACKUPS=<dir>, default backups/;
#   ADB_SERIAL=<serial> with several Novas)
# Prints the backup's folder last. To go back to one, see docs/saves.md.
set -euo pipefail
source "$(dirname "$0")/common.sh"

ANDROID_SERIAL=$(nova_serial)
export ANDROID_SERIAL
if ! adb shell run-as "$GAME_APP" true </dev/null >/dev/null 2>&1; then
	echo "$GAME_APP cannot be read: it is not installed, or a release build (export the save in the app instead)" >&2
	exit 1
fi
# every world's database on the device, with a checksum each. Any world: someone may play Classic only. It fails when the
# device does not answer, which must not pass for "no save"
databases() {
	local out
	out=$(adb shell "run-as $GAME_APP sh -c 'for db in files/save/ragnarok.db files/save/*/ragnarok.db; do [ -f \$db ] && cksum \$db; done; echo end'" \
		</dev/null 2>/dev/null | tr -d '\r') || return 1
	[ "${out##*$'\n'}" = end ] || return 1
	printf '%s\n' "$out" | sed '$d'
}
if ! before=$(databases); then echo "the Nova did not answer: no backup" >&2; exit 1; fi
if [ -z "$before" ]; then
	echo "$GAME_APP has no save yet" >&2
	exit 2
fi

dir="${BACKUPS:-$ROOT/backups}/$(date +%Y%m%d-%H%M%S)-$GAME_APP"
partial="$dir.partial"
mkdir -p "$partial"
trap 'rm -rf "$partial"' EXIT

# whether every database in the copy opens, is whole and has its characters' table
whole() {
	local db found=1
	while IFS= read -r db; do
		found=0
		[ "$(sqlite3 "$db" 'PRAGMA integrity_check' 2>/dev/null)" = ok ] || return 1
		sqlite3 "$db" 'SELECT COUNT(*) FROM char' >/dev/null 2>&1 || return 1
	done < <(find "$partial/save" -name ragnarok.db)
	return $found
}

for try in 1 2 3; do
	rm -rf "$partial/save"
	adb exec-out "run-as $GAME_APP tar -cf - -C files save" </dev/null 2>/dev/null | tar -xf - -C "$partial" 2>/dev/null || true
	# the same databases before and after: a checkpoint in between moves the log's changes into a database that was
	# already copied, and what is left passes every check without them
	after=$(databases) || after=""
	if [ "$before" = "$after" ] && [ "$(wc -l <<< "$before")" -eq "$(find "$partial/save" -name ragnarok.db 2>/dev/null | wc -l)" ] && whole; then break; fi
	before=$after
	if [ "$try" = 3 ]; then
		echo "the save could not be copied whole; nothing was changed on the device" >&2
		exit 1
	fi
	sleep 1
done
adb exec-out "run-as $GAME_APP sh -c 'cat files/config.json 2>/dev/null'" </dev/null > "$partial/config.json" || true
while IFS= read -r db; do
	echo "${db#"$partial/"}: $(sqlite3 "$db" "SELECT COUNT(*) || ' characters: ' || COALESCE(GROUP_CONCAT(name, ', '), 'none') FROM char")"
done < <(find "$partial/save" -name ragnarok.db | sort) | tee "$partial/characters.txt"
mv "$partial" "$dir"
echo "$dir"
