#!/usr/bin/env bash
# Run every class of a selection in its own container (its own JVM), one output directory per class. Comparing the
# test sessions of these runs with the same tests in a combined run shows whether a test's logs depend on the classes
# that ran before it in the same JVM (static caches, one-time warnings, ports and directories of earlier tests). Used for DETERMINISM.md.
#
# Usage: projects/zookeeper/scripts/run-isolated.sh [OUT_DIR] [-- extra "docker run" args]
#   OUT_DIR  parent directory, one sub-directory per class (default data/zookeeper/runs/isolated)
# Environment:
#   IMAGE         image to run (default zookeeper-test-logs)
#   CLASSES_FILE  test classes, one per line, '#' comments (default scripts/sample-classes.txt)
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
OUT_DIR=${1:-"$ROOT/data/zookeeper/runs/isolated"}
shift $(( $# > 1 ? 1 : $# ))
[ "${1:-}" = "--" ] && shift
IMAGE=${IMAGE:-zookeeper-test-logs}
CLASSES_FILE=${CLASSES_FILE:-$HERE/sample-classes.txt}

mkdir -p "$OUT_DIR"
OUT_DIR=$(cd "$OUT_DIR" && pwd)
for cls in $(grep -v '^\s*#' "$CLASSES_FILE" | grep -v '^\s*$'); do
  dir="$OUT_DIR/${cls##*.}"
  rm -rf "$dir"; mkdir -p "$dir"
  t0=$SECONDS; rc=0
  docker run --rm -v "$dir:/output" -e RUN_LABEL="isolated-${cls##*.}" -e TEST_CLASSES="$cls" "$@" "$IMAGE" \
    > /dev/null 2>&1 || rc=$?
  echo "[$(date -u +%H:%M:%S)] ${cls##*.}: exit $rc, $((SECONDS - t0)) s"
done
