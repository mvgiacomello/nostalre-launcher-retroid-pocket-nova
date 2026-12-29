#!/usr/bin/env bash
# Builds the Android app: rAthena's servers, the bridge, the English text importer (english/) and nostalRE for Android, a fresh database (the app creates
# the account), staged into out/build/apk and packed by Gradle. Game files are not bundled, the app reads them from
# storage.
# Usage: scripts/build-apk.sh [--only PART[,PART...] | --skip-native] [--classic | --no-classic]
#                             [--release [--unsigned]]
#                             [--app-id ID [--app-name NAME]]
#   --only: rebuild only these native parts and reuse the last build of the others: server, bridge, english, client
#   --skip-native: rebuild none of them
#   --classic: also build and pack the pre-renewal servers (lib*classic.so). Without it they are still rebuilt and
#   packed when an earlier build left them in out/android/bin-classic; --no-classic leaves them out
#   --app-id: another application ID (com.nostalre.nova.test): installs beside the real app, with its own data
#   --release: the release build (not debuggable) for publishing, signed with the release key; it needs the key in
#   ~/.gradle/gradle.properties (NOSTALRE_STORE_FILE, NOSTALRE_STORE_PASSWORD, NOSTALRE_KEY_ALIAS,
#   NOSTALRE_KEY_PASSWORD). --unsigned: without that key, still make it, as out/nostalre-unsigned.apk: nobody can
#   install it before signing it with a key of their own. Without --release a debug build, signed with the
#   release key too when it is there.
# NOSTALRE_DIR=<checkout> builds another nostalRE checkout than client/, RATHENA_DIR=<checkout> other servers.
# Output: out/nostalre.apk, or out/<app ID>.apk with --app-id
set -euo pipefail
source "$(dirname "$0")/common.sh"
# android/app/build.gradle.kts packs out/build/apk, wherever OUT points
[ "$OUT" = "$ROOT/out" ] || { echo "build-apk.sh builds in out/ only: unset NOSTALRE_OUT" >&2; exit 1; }
parts=server,bridge,english,client release=false unsigned=false classic=auto app_id="" app_name=""
while [ $# -gt 0 ]; do
	case "$1" in
		--skip-native) parts="" ;;
		--only) parts="${2:?--only needs a part}"; shift ;;
		--classic) classic=yes ;;
		--no-classic) classic=no ;;
		--app-id) app_id="${2:?--app-id needs an ID}"; shift ;;
		--app-name) app_name="${2:?--app-name needs a name}"; shift ;;
		--release) release=true ;;
		--unsigned) unsigned=true ;;
		*) echo "unknown option: $1" >&2; exit 1 ;;
	esac
	shift
done
if $unsigned && ! $release; then echo "--unsigned is for --release: a debug build always has a key" >&2; exit 1; fi
for part in ${parts//,/ }; do
	case "$part" in
		server | bridge | english | client) ;;
		*) echo "unknown part: $part (server, bridge, english, client)" >&2; exit 1 ;;
	esac
done
builds() { case ",$parts," in *",$1,"*) true ;; *) false ;; esac; }
classic_bin="$OUT/android/bin-classic"
if [ "$classic" = auto ]; then
	if [ -x "$classic_bin/map-server" ]; then classic=yes; else classic=no; fi
fi

client_info="$(native_client_info "$CLIENT")"
{ read -r client_package; read -r client_library; } <<< "$client_info"
english="$ROOT/english/target/aarch64-linux-android/release/nostalre-english"

if builds server; then
	"$ROOT/scripts/build-server.sh" android
	if [ "$classic" = yes ]; then "$ROOT/scripts/build-server.sh" android classic; fi
fi
if builds bridge; then "$ROOT/scripts/build-bridge.sh" android; fi
if builds english; then
	( cd "$ROOT/english" && ANDROID_NDK_HOME="$NDK" cargo ndk -t "$ANDROID_ABI" -P "$ANDROID_API" build --release )
fi
if builds client; then
	( cd "$CLIENT" && ANDROID_NDK_HOME="$NDK" cargo ndk -t "$ANDROID_ABI" -P "$ANDROID_API" \
		build --release -p "$client_package" --lib )
fi

# every part there, before the last stage is thrown away
missing=()
for file in "$OUT"/android/bin/{login-server,char-server,map-server,grf-server} "$english" "$client_library"; do
	[ -f "$file" ] || missing+=("$file")
done
if [ "$classic" = yes ]; then
	for file in "$classic_bin"/{login-server,char-server,map-server}; do [ -f "$file" ] || missing+=("$file"); done
fi
if [ ${#missing[@]} -gt 0 ]; then
	printf 'not built yet: %s\n' "${missing[@]}" >&2
	echo "build those parts first (without --skip-native, or with --only naming them)" >&2
	exit 1
fi

stage="$OUT/build/apk"
libs="$stage/jniLibs/$ANDROID_ABI"
rm -rf "$stage" && mkdir -p "$libs" "$stage/assets"

# executables ship as lib*.so: only the native library dir may hold files an app can run
for bin in login-server char-server map-server grf-server; do
	cp "$OUT/android/bin/$bin" "$libs/lib${bin//-/}.so"
done
if [ "$classic" = yes ]; then
	for bin in login-server char-server map-server; do
		cp "$classic_bin/$bin" "$libs/lib${bin//-/}classic.so"
	done
fi
"$NDK_BIN/llvm-strip" -o "$libs/libnostalreenglish.so" "$english"
"$NDK_BIN/llvm-strip" -o "$libs/$(basename "$client_library")" "$client_library"

# the licenses and notices of what the APK carries: this repository (the app, the bridge, rAthena's GPL) and
# nostalRE's own
notices="$stage/assets/licenses"
mkdir -p "$notices/nostalre/rust-ro" "$notices/nostalre/winit" "$notices/nostalre/fonts"
cp "$ROOT/LICENSE" "$ROOT/NOTICE" "$notices/"
cp "$CLIENT/LICENSE.md" "$CLIENT/NOTICE" "$notices/nostalre/"
cp -r "$CLIENT/LICENSES" "$notices/nostalre/"
cp "$CLIENT/rust-ro/LICENSE.md" "$notices/nostalre/rust-ro/"
cp "$CLIENT/vendor/winit/LICENSE" "$notices/nostalre/winit/"
cp "$CLIENT/lib/renderer/src/fonts/"*.txt "$notices/nostalre/fonts/"

server="$stage/server"
stage_server "$server"
( cd "$server" && python3 -I -m zipfile -c "$stage/assets/server.zip" conf db npc )
RA_DB="$stage/assets/ragnarok.db" "$ROOT/scripts/make-db.sh" --force

gradle=( ./gradlew --quiet )
output="$OUT/nostalre.apk"
if [ -n "$app_id" ]; then
	gradle+=( --init-script "$ROOT/scripts/app-id.init.gradle" "-PnovaAppId=$app_id" )
	if [ -n "$app_name" ]; then gradle+=( "-PnovaAppName=$app_name" ); fi
	output="$OUT/$app_id.apk"
fi
if $release; then
	outputs="$ROOT/android/app/build/outputs/apk/release"
	rm -f "$outputs"/*.apk # an earlier signed one must not pass for this one
	( cd "$ROOT/android" && "${gradle[@]}" assembleRelease )
	apk="$outputs/app-release.apk"
	if [ -f "$apk" ]; then
		"$(build_tools)/apksigner" verify "$apk"
	elif $unsigned; then
		apk="$outputs/app-release-unsigned.apk"
		output="${output%.apk}-unsigned.apk"
	else
		echo "no release key: the release build is unsigned (see --release above)" >&2
		exit 1
	fi
else
	( cd "$ROOT/android" && "${gradle[@]}" assembleDebug )
	apk="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
fi
if [ -n "$app_id" ] && [ "$(apk_package "$apk")" != "$app_id" ]; then
	echo "the build is $(apk_package "$apk"), not $app_id" >&2
	exit 1
fi
cp "$apk" "$output"
case "$output" in
	*-unsigned.apk) echo "Built: $output   (Android installs it only once it is signed)" ;;
	*) echo "Built: $output   (install: scripts/build-nova.sh --install-only, or adb install -r)" ;;
esac
