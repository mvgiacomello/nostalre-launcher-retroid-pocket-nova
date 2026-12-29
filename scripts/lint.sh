#!/usr/bin/env bash
# Static checks: nothing is built or run. Shell syntax (bash 3.2 as macOS has it, when this machine does), shellcheck,
# workflow files (actionlint), Python syntax, JSON files, Rust formatting and clippy, and Android lint.
# Usage: scripts/lint.sh [check...]   (default all: shell shellcheck actionlint python json rustfmt clippy android)
# Both linters (shellcheck, actionlint) come from the PATH, else from pinned docker images; rustfmt and clippy need the rustup
# components (make setup). A missing tool skips its check loudly here; with CI=true, or LINT_STRICT=1, it fails.
set -uo pipefail
source "$(dirname "$0")/common.sh"
cd "$ROOT" || exit 1

SHELLCHECK_IMAGE=koalaman/shellcheck:v0.10.0
ACTIONLINT_IMAGE=rhysd/actionlint:1.7.7
strict=false
if [ "${CI:-}" = true ] || [ "${LINT_STRICT:-0}" = 1 ]; then strict=true; fi
# a CI machine's own version is whatever its image has this month: the pinned images only
own_tools=true
[ "${CI:-}" != true ] || own_tools=false
failed=() skipped=()

pass() { echo "ok    $1"; }
fail() { echo "FAIL  $1"; failed+=("$1"); }
result() { if [ "$2" = 0 ]; then pass "$1"; else fail "$1"; fi; }
skip() { # skip <check> <why>
	if $strict; then
		echo "$2" >&2
		fail "$1"
	else
		printf '\n  !!!! SKIPPED: %s\n  !!!! %s\n  !!!! CI runs it and can still fail.\n\n' "$1" "$2" >&2
		skipped+=("$1")
	fi
}
# in_docker <image> <args...>: on the repository, read only and without network
in_docker() { docker run --rm --network none -v "$ROOT:/repo:ro" -w /repo "$@"; }
has_docker() { command -v docker >/dev/null && docker info >/dev/null 2>&1; }

# this repository's own files (the submodules have their own checks), new ones included
own_files() { git ls-files --cached --others --exclude-standard -- "$@" | sort -u | while IFS= read -r f; do [ -f "$f" ] && echo "$f"; done; }

check_shell() {
	local f bad=0
	while IFS= read -r f; do bash -n "$f" || bad=1; done < <(own_files '*.sh')
	if [ -x /bin/bash ] && /bin/bash --version | grep -q 'version 3\.2'; then
		while IFS= read -r f; do /bin/bash -n "$f" || bad=1; done < <(own_files '*.sh')
	fi
	result "shell syntax" $bad
}

check_shellcheck() {
	local files=() f
	while IFS= read -r f; do files+=("$f"); done < <(own_files '*.sh')
	if $own_tools && command -v shellcheck >/dev/null; then
		shellcheck -S warning "${files[@]}"
	elif has_docker; then
		in_docker "$SHELLCHECK_IMAGE" -S warning "${files[@]}"
	else
		skip shellcheck "no shellcheck on the PATH and docker is not running"
		return
	fi
	result shellcheck $?
}

check_actionlint() {
	if $own_tools && command -v actionlint >/dev/null; then
		actionlint
	elif has_docker; then
		in_docker "$ACTIONLINT_IMAGE" -color
	else
		skip actionlint "no actionlint on the PATH and docker is not running"
		return
	fi
	result actionlint $?
}

check_python() {
	local files=() f
	while IFS= read -r f; do files+=("$f"); done < <(own_files '*.py')
	# compiled in memory: no __pycache__ left behind
	python3 -I -c '
import ast, sys
bad = 0
for path in sys.argv[1:]:
    try:
        ast.parse(open(path, encoding="utf-8").read(), path)
    except SyntaxError as e:
        print(f"{path}:{e.lineno}: {e.msg}")
        bad = 1
sys.exit(bad)' "${files[@]}"
	result "python syntax" $?
}

check_json() {
	local files=() f
	while IFS= read -r f; do files+=("$f"); done < <(own_files '*.json' ':!english/tests/fixtures')
	[ ${#files[@]} -gt 0 ] || return
	python3 -I -c '
import json, sys
bad = 0
for path in sys.argv[1:]:
    try:
        json.load(open(path, encoding="utf-8"))
    except ValueError as e:
        print(f"{path}: {e}")
        bad = 1
sys.exit(bad)' "${files[@]}"
	result "json files" $?
}

check_rustfmt() {
	if ! (cd "$CLIENT" && rustfmt --version >/dev/null 2>&1); then
		skip rustfmt "rustfmt is not installed: make setup"
		return
	fi
	local bad=0 f
	while IFS= read -r f; do
		# by stdin: a file given by name takes its modules along
		(cd "$CLIENT" && rustfmt --edition 2024 --check < "$f" >/dev/null 2>&1) || { echo "not formatted: $f"; bad=1; }
	done < <(
		git ls-files --cached --others --exclude-standard 'english/*.rs' | sed "s|^|$ROOT/|"
		# not client/rust-ro and vendor: generated, or from other projects
		git -C "$CLIENT" ls-files 'client/*.rs' 'lib/*.rs' | sort -u
	)
	result rustfmt $bad
}

check_clippy() {
	# the client's toolchain for both: every new Rust has new warnings, and the machine's own is another one each month
	local toolchain
	toolchain=$(sed -n 's/^channel = "\(.*\)"/\1/p' "$CLIENT/rust-toolchain.toml")
	if ! (cd "$CLIENT" && RUSTUP_TOOLCHAIN="$toolchain" cargo clippy --version >/dev/null 2>&1); then
		skip clippy "clippy is not installed: make setup"
		return
	fi
	# -D warnings reaches this crate only; what the client's crates it tests with print is not ours to fix
	(cd "$ROOT/english" && RUSTUP_TOOLCHAIN="$toolchain" cargo clippy --quiet --locked --all-targets -- -D warnings 2>&1 | grep -A12 '^error'
		[ "${PIPESTATUS[0]}" = 0 ])
	result "clippy (english)" $?
	# upstream's client has hundreds of style warnings: only what clippy calls plainly wrong (deny by default) fails.
	# Not its tests: ui-core's use 3.14 as any number, which clippy takes for a bad pi
	(cd "$CLIENT" && cargo clippy --quiet --locked --workspace --lib --bins --examples 2>&1 | grep -A8 '^error'
		[ "${PIPESTATUS[0]}" = 0 ])
	result "clippy (client)" $?
}

check_android() {
	if [ ! -d "$SDK/platforms" ]; then
		skip "android lint" "no Android SDK at $SDK"
		return
	fi
	(cd "$ROOT/android" && ./gradlew --quiet lintDebug)
	result "android lint" $?
}

checks=("$@")
[ ${#checks[@]} -gt 0 ] || checks=(shell shellcheck actionlint python json rustfmt clippy android)
for check in "${checks[@]}"; do
	case "$check" in
		shell | shellcheck | actionlint | python | json | rustfmt | clippy | android) "check_$check" ;;
		*) echo "unknown check: $check" >&2; exit 1 ;;
	esac
done
[ ${#skipped[@]} -eq 0 ] || echo "skipped: ${skipped[*]}"
[ ${#failed[@]} -eq 0 ] || { echo "failed: ${failed[*]}" >&2; exit 1; }
