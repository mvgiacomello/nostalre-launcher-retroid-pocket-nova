#!/usr/bin/env bash
# Prepares a checkout: submodules, the project's Python (out/venv), the Rust target and components, cargo-ndk; then says
# what else this machine lacks and how to get it. It installs nothing system-wide: that is yours to decide.
# Usage: scripts/setup.sh [--check]   (--check only reports)
set -euo pipefail
source "$(dirname "$0")/common.sh"
check=false
case "${1:-}" in
	"") ;;
	--check) check=true ;;
	*) echo "unknown option: $1" >&2; exit 1 ;;
esac
missing=0
lacks() { echo "missing: $1"; echo "         $2"; missing=$((missing + 1)); }
has() { command -v "$1" >/dev/null 2>&1; }
if [ "$(uname -s)" = Darwin ]; then install="brew install"; else install="sudo apt-get install"; fi

if ! $check; then
	# only what was never checked out: update would move a submodule someone is working in
	git -C "$ROOT" submodule status | sed -n 's/^-[0-9a-f]* \([^ ]*\).*/\1/p' | while IFS= read -r module; do
		git -C "$ROOT" submodule update --init "$module"
	done
	[ -x "$ROOT/out/venv/bin/python3" ] || python3 -m venv "$ROOT/out/venv"
	"$ROOT/out/venv/bin/python3" -m pip install --quiet --disable-pip-version-check -r "$ROOT/scripts/requirements.txt"
	if has rustup; then
		# in the client's folder too: it pins its own toolchain
		for dir in "$ROOT/english" "$CLIENT"; do
			( cd "$dir" && rustup target add aarch64-linux-android && rustup component add rustfmt clippy )
		done
		has cargo-ndk || cargo install --locked cargo-ndk
	fi
fi

has rustup || lacks "rustup" "https://rustup.rs, or $install rustup"
has cargo-ndk || lacks "cargo-ndk (the Android builds)" "cargo install --locked cargo-ndk"
( cd "$CLIENT" 2>/dev/null && cargo clippy --version && rustfmt --version ) >/dev/null 2>&1 || lacks "rustfmt or clippy (make lint)" "make setup"
"$ROOT/out/venv/bin/python3" -c 'import yaml' 2>/dev/null || lacks "PyYAML (make check-data)" "make setup"
for tool in cmake ninja sqlite3 perl git; do has "$tool" || lacks "$tool" "$install $([ "$tool" = ninja ] && [ "$install" != "brew install" ] && echo ninja-build || echo "$tool")"; done
[ -d "$SDK/platforms" ] || lacks "the Android SDK (in $SDK)" "Android Studio, or set ANDROID_HOME"
[ -d "$NDK" ] || lacks "the Android NDK (in $NDK)" "sdkmanager 'ndk;30.0.16248370', or set ANDROID_NDK_HOME"
java=${JAVA_HOME:+$JAVA_HOME/bin/java}
"${java:-java}" -version >/dev/null 2>&1 || lacks "a JDK 17 or later (Gradle)" "$install $([ "$install" = "brew install" ] && echo openjdk@17 || echo openjdk-17-jdk)"
has shellcheck || { has docker && docker info >/dev/null 2>&1; } || lacks "shellcheck and actionlint, or docker to run them (make lint)" "$install shellcheck actionlint"
has adb || lacks "adb (only for the device)" "comes with the Android SDK's platform-tools"

if [ "$missing" = 0 ]; then echo "ready: make help"; else echo "$missing missing; the parts that do not need them work"; fi
