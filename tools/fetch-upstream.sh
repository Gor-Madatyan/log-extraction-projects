#!/usr/bin/env bash
# Check out the pinned upstream commit of a project into work/<id>/src.
# Usage: tools/fetch-upstream.sh <id>
set -euo pipefail
root=$(git rev-parse --show-toplevel)
id=${1:?usage: fetch-upstream.sh <id>}
source "$root/projects/$id/upstream.env"
cache="$root/work/$id/repo.git"
src="$root/work/$id/src"
[ -d "$cache" ] || git init -q --bare "$cache"
git -C "$cache" fetch -q --depth 1 "$UPSTREAM_URL" "$UPSTREAM_COMMIT"
rm -rf "$src" && mkdir -p "$src"
git --git-dir="$cache" --work-tree="$src" checkout -q -f "$UPSTREAM_COMMIT" -- .
echo "$UPSTREAM_COMMIT" > "$root/work/$id/commit"
