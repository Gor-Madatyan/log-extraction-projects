#!/usr/bin/env bash
# Build <id>-test-logs from projects/<id> and the pinned upstream checkout.
# Usage: tools/build.sh <id> [extra docker build arguments]
set -euo pipefail
root=$(git rev-parse --show-toplevel)
id=${1:?usage: build.sh <id> [docker build args]}; shift
source "$root/projects/$id/upstream.env"
if [ "$(cat "$root/work/$id/commit" 2>/dev/null)" != "$UPSTREAM_COMMIT" ]; then
  "$root/tools/fetch-upstream.sh" "$id"
fi
docker build \
  -f "$root/projects/$id/Dockerfile" \
  --build-context upstream="$root/work/$id/src" \
  --build-arg GIT_COMMIT="$UPSTREAM_COMMIT" \
  -t "$id-test-logs" "$@" \
  "$root/projects/$id"
