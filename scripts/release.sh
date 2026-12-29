#!/usr/bin/env bash
# A release's files, in out/release/: the APK (both worlds, not debuggable), SHA256SUMS and notes.md, which names the
# commits it was built from. It publishes nothing: .github/workflows/release.yml does, as a draft (docs/releasing.md).
# Usage: scripts/release.sh [--tag nova-vX.Y.Z] [--allow-unsigned]
#   --tag: fail unless it is this version's tag (android/app/build.gradle.kts has the version)
#   --allow-unsigned: without the signing key, make an APK that says "unsigned" in its name and notes, not none
set -euo pipefail
source "$(dirname "$0")/common.sh"
tag="" unsigned=()
while [ $# -gt 0 ]; do
	case "$1" in
		--tag) tag="${2:?--tag needs a tag}"; shift ;;
		--allow-unsigned) unsigned=(--unsigned) ;;
		*) echo "unknown option: $1" >&2; exit 1 ;;
	esac
	shift
done

version=$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"$/\1/p' "$ROOT/android/app/build.gradle.kts")
[ -n "$version" ] || { echo "no versionName in android/app/build.gradle.kts" >&2; exit 1; }
if [ -n "$tag" ] && [ "$tag" != "nova-v$version" ]; then
	echo "the tag is $tag, but the app's version is $version: expected nova-v$version" >&2
	exit 1
fi
# the notes name commits: what was built must be them. A submodule on another commit than recorded counts too
if [ -n "$(git -C "$ROOT" status --porcelain --untracked-files=no)" ]; then
	echo "uncommitted changes (submodules included): a release is built from commits only" >&2
	exit 1
fi

rm -f "$OUT/nostalre-unsigned.apk" # there afterwards only when this build made it
"$ROOT/scripts/build-apk.sh" --classic --release ${unsigned[@]+"${unsigned[@]}"}
name="nostalre-nova-$version-arm64" built="$OUT/nostalre.apk" signer=""
if [ -f "$OUT/nostalre-unsigned.apk" ]; then
	name="$name-unsigned" built="$OUT/nostalre-unsigned.apk"
else
	signer=$(apk_signer "$built")
	[ -n "$signer" ] || { echo "$built has no signature" >&2; exit 1; }
fi

dir="$OUT/release"
rm -rf "$dir" && mkdir -p "$dir"
cp "$built" "$dir/$name.apk"
if command -v sha256sum >/dev/null; then sum=(sha256sum); else sum=(shasum -a 256); fi
( cd "$dir" && "${sum[@]}" "$name.apk" > SHA256SUMS )
{
	if [ -z "$signer" ]; then
		echo "> **Unsigned build.** Android does not install it: sign it with a key of your own first. It cannot update an"
		echo "> installed nostalRE Nova."
		echo
	fi
	echo "nostalRE Nova $version for 64-bit ARM, Android 11 or later. It holds no game files: you bring your own"
	echo "(README, *Install*)."
	echo
	echo "| Built from | Commit |"
	echo "| --- | --- |"
	echo "| Launcher, app and bridge | $(git -C "$ROOT" rev-parse HEAD) |"
	echo "| Client | $(git -C "$CLIENT" rev-parse HEAD) |"
	echo "| Servers | $(git -C "$RATHENA" rev-parse HEAD) |"
	echo
	echo "APK SHA-256: \`$(cut -d ' ' -f 1 "$dir/SHA256SUMS")\`"
	[ -z "$signer" ] || echo "Signing certificate SHA-256: \`$signer\`"
} > "$dir/notes.md"
echo "Release files in $dir:"
ls "$dir"
