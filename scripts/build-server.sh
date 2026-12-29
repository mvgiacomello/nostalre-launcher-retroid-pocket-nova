#!/usr/bin/env bash
# Builds rAthena (server/: SQLite backend, nostalRE's packet version) for the host or Android.
# Usage: scripts/build-server.sh host|android [renewal|classic]
#   renewal (default): into out/<target>/bin
#   classic: the pre-renewal servers, into out/<target>/bin-classic. The era is compiled in (PRERE), so a world is a
#   second set of servers with its own database, never a setting. The packet version stays the client's.
set -euo pipefail
source "$(dirname "$0")/common.sh"

usage="usage: build-server.sh host|android [renewal|classic]"
target="${1:?$usage}"
era="${2:-renewal}"
case "$era" in
	renewal) suffix="" ;;
	classic) suffix="-classic" ;;
	*) echo "unknown era: $era ($usage)" >&2; exit 1 ;;
esac
build="$OUT/build/server-$target$suffix"
bin="$OUT/$target/bin$suffix"
args=(
	-S "$RATHENA" -B "$build" -G Ninja
	-DCMAKE_BUILD_TYPE=Release
	-DENABLE_SQLITE=ON
	-DENABLE_WEB_SERVER=OFF
	-DPACKETVER="$PACKETVER"
	-DCMAKE_RUNTIME_OUTPUT_DIRECTORY="$bin"
	-DCMAKE_ARCHIVE_OUTPUT_DIRECTORY="$build/lib"
	-DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$build/lib"
)
if [ "$era" = classic ]; then args+=( -DCMAKE_CXX_FLAGS=-DPRERE ); fi

case "$target" in
	host) ;;
	android)
		# shellcheck disable=SC2207
		args+=( $(android_cmake_args)
			# in-tree 3rdparty headers live outside the NDK sysroot
			-DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=BOTH
			# try-run checks cannot execute when cross compiling; both hold on Android
			-DHAVE_TLS_EXITCODE=0
			-DHAVE_MONOTONIC_CLOCK_EXITCODE=0
			# no librt on Android, clock functions are in libc
			-DRT_LIBRARY="$NDK_PREBUILT/sysroot/usr/lib/aarch64-linux-android/$ANDROID_API/libc.so" )
		;;
	*) echo "unknown target: $target ($usage)" >&2; exit 1 ;;
esac

cmake "${args[@]}"
# NINJA_JOBS=<n>: leave cores for other work
ninja -C "$build" ${NINJA_JOBS:+-j"$NINJA_JOBS"} login-server char-server map-server

if [ "$target" = android ]; then
	for exe in login-server char-server map-server; do
		"$NDK_BIN/llvm-strip" "$bin/$exe"
	done
fi
echo "Built: $bin"
