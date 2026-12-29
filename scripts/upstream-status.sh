#!/usr/bin/env bash
# What the projects we follow have that nova has not: new commits per repository, whether they would conflict, and the
# ones that touch what needs care (saves, packets, the app ID, workflows). It fetches into refs/upstream-status/ and
# changes nothing else: no merge, no branch, no issue. docs/upstreams.md says what to do with the answer.
# Usage: scripts/upstream-status.sh   (Markdown on stdout; on GitHub Actions, in the run's summary too)
# UPSTREAMS="<folder> <name> <url> <branch>" lines replace the list below.
set -euo pipefail
source "$(dirname "$0")/common.sh"

SHOWN=15 # commits listed for each project; the count says how many there are
UPSTREAMS="${UPSTREAMS:-\
. si-klyde https://github.com/si-klyde/nostalre-launcher.git main
. alvarodms https://github.com/alvarodms/nostalre-launcher.git main
client si-klyde https://github.com/si-klyde/nostalre.git main
client alvarodms https://github.com/alvarodms/nostalre.git main
client eppy https://github.com/Eppy-xDYS/nostalre.git main
server si-klyde https://github.com/si-klyde/rathena-nostalre.git nostalre
server alvarodms https://github.com/alvarodms/rathena-nostalre.git nostalre}"
# what a merge must not change unseen
CARE='^(sql-files/|src/(common|char)/|lib/network/|android/app/build\.gradle\.kts|android/app/src/main/java/.*/(Save|Backup|Account|Installer)|\.github/)'

report() {
	local folder=$1 name=$2 url=$3 branch=$4 repo="$ROOT/$1" ref="refs/upstream-status/$2" new count files base ported
	[ "$folder" != . ] || folder=launcher
	if ! git -C "$repo" fetch --quiet --no-tags "$url" "+refs/heads/$branch:$ref"; then
		echo "- **$folder** from $name: could not be fetched ($url, $branch)"
		return 1
	fi
	# without the ones ported with cherry-pick -x, which leaves their name in ours
	ported=$(git -C "$repo" log --format=%b "$ref..HEAD" | sed -n 's/^(cherry picked from commit \([0-9a-f]*\))$/\1/p')
	new=$(git -C "$repo" rev-list --no-merges "HEAD..$ref" | grep -vxF "${ported:-none}" || true)
	if [ -z "$new" ]; then
		echo "- **$folder** from $name: nothing new"
		return
	fi
	count=$(wc -l <<< "$new" | tr -d ' ')
	echo "- **$folder** from $name: $count new"
	# shellcheck disable=SC2046 # one commit each
	git -C "$repo" log --no-walk --format='  - `%h` %s (%an, %as)' $(head -n "$SHOWN" <<< "$new")
	[ "$count" -le "$SHOWN" ] || echo "  - and $((count - SHOWN)) more"
	if ! base=$(git -C "$repo" merge-base HEAD "$ref"); then
		echo "  - no common history here (a shallow clone?): conflicts not checked"
		return
	fi
	files=$(git -C "$repo" diff --name-only "$base" "$ref" | grep -E "$CARE" || true)
	[ -z "$files" ] || printf '  - look closely at: %s\n' "$(paste -s -d ' ' - <<< "$files")"
	# merge-tree merges without touching the checkout: 0 clean, 1 conflicts, their files after the tree's line. Without
	# the commit graph: git looks a submodule's commits up in this repository's, and stops at "invalid commit position"
	local merged status=0
	merged=$(git -C "$repo" -c core.commitGraph=false merge-tree --write-tree --name-only --no-messages HEAD "$ref" 2>/dev/null) || status=$?
	case "$status" in
		0) echo "  - merges without conflicts" ;;
		1) printf '  - conflicts in: %s\n' "$(sed 1d <<< "$merged" | paste -s -d ' ' -)" ;;
		*) echo "  - conflicts not checked (git 2.38 or later can)" ;;
	esac
}

out=$(mktemp)
trap 'rm -f "$out"' EXIT
failed=0
{
	echo "## Upstream"
	echo
	while read -r folder name url branch; do
		[ -n "$folder" ] || continue
		report "$folder" "$name" "$url" "$branch" || failed=1
	done <<< "$UPSTREAMS"
} > "$out"
cat "$out"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then cat "$out" >> "$GITHUB_STEP_SUMMARY"; fi
exit $failed
