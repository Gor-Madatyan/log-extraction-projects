#!/usr/bin/env bash
# Run the log-extraction container several times in a row with the same selection, one output directory per run.
# Used for the determinism study (DETERMINISM.md).
#
# Usage: projects/atlasmap/scripts/run-repeated.sh [RUNS] [OUT_DIR] [-- extra "docker run" args]
#   RUNS     number of runs (default 5)
#   OUT_DIR  parent directory for run-1 .. run-N (default data/atlasmap/runs/determinism)
# Environment:
#   IMAGE         image to run (default atlasmap-test-logs)
#   TEST_CLASSES  selection passed to the container; empty (default) = whole suite
#   CLASSES_FILE  alternatively, test classes one per line, '#' comments (e.g. scripts/sample-classes.txt)
#   WARMUP=true   do one extra, discarded run first
#   START=N       first run index (default 1), to resume an interrupted series
# Runs are sequential on purpose: parallel containers would change timing and thread interleaving.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
RUNS=${1:-5}
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
OUT_DIR=${2:-"$ROOT/data/atlasmap/runs/determinism"}
shift $(( $# > 2 ? 2 : $# ))
[ "${1:-}" = "--" ] && shift
IMAGE=${IMAGE:-atlasmap-test-logs}
TEST_CLASSES=${TEST_CLASSES:-}
if [ -z "$TEST_CLASSES" ] && [ -n "${CLASSES_FILE:-}" ]; then
  TEST_CLASSES=$(grep -v '^\s*#' "$CLASSES_FILE" | grep -v '^\s*$' | paste -sd, -)
fi

mkdir -p "$OUT_DIR"
OUT_DIR=$(cd "$OUT_DIR" && pwd)
echo "image=$IMAGE runs=$RUNS out=$OUT_DIR selection=${TEST_CLASSES:-<whole suite>}"

run_one() {
  local name=$1; shift
  local dir="$OUT_DIR/$name"
  rm -rf "$dir"; mkdir -p "$dir"
  local t0=$SECONDS rc=0
  echo "[$(date -u +%H:%M:%S)] $name -> $dir"
  docker run --rm --network none -v "$dir:/output" -e RUN_LABEL="$name" -e TEST_CLASSES="$TEST_CLASSES" "$@" "$IMAGE" \
    > /dev/null 2>&1 || rc=$?
  echo "  exit $rc (1 = test failures, 2 = bad selection, 3 = harness error), $((SECONDS - t0)) s"
  python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); print("  complete=%s counts=%s" % (m["complete"], m["counts"]))' "$dir/run.json" || true
}

if [ "${WARMUP:-false}" = "true" ]; then
  run_one warmup "$@"
fi
for (( i = ${START:-1}; i <= RUNS; i++ )); do
  run_one "run-$i" "$@"
done
