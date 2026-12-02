#!/usr/bin/env bash
# Run the log-extraction container several times in a row, one output directory per run.
#
# Usage: projects/microcks/scripts/run-repeated.sh [RUNS] [OUT_DIR] [-- extra "docker run" args]
#   RUNS     number of runs (default 5)
#   OUT_DIR  parent directory for run-1 .. run-N (default data/microcks/runs). Each run directory holds the
#            standard output (app-logs.jsonl, harness-logs.jsonl, run.json, raw/); the docker output of run N is
#            also kept in raw/console.log by the container itself.
# Environment:
#   IMAGE         image to run (default microcks-test-logs)
#   CACHE_VOLUME  Docker-in-Docker image cache volume (default microcks-test-logs-docker)
#   WARMUP=true   do one extra, discarded run first (fills the image cache)
#   START=N       first run index (default 1), to resume an interrupted series
set -euo pipefail

RUNS=${1:-5}
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
OUT_DIR=${2:-"$ROOT/data/microcks/runs"}
shift $(( $# > 2 ? 2 : $# ))
[ "${1:-}" = "--" ] && shift
IMAGE=${IMAGE:-microcks-test-logs}
CACHE_VOLUME=${CACHE_VOLUME:-microcks-test-logs-docker}

mkdir -p "$OUT_DIR"
OUT_DIR=$(cd "$OUT_DIR" && pwd)

run_one() {
  local name=$1; shift
  local dir="$OUT_DIR/$name"
  rm -rf "$dir"; mkdir -p "$dir"
  echo "[$(date -u +%H:%M:%S)] $name -> $dir"
  docker run --rm --privileged \
    -v "$CACHE_VOLUME:/var/lib/docker" \
    -v "$dir:/output" \
    -e RUN_LABEL="$name" \
    "$@" "$IMAGE" > /dev/null 2>&1 || echo "  (container exit code $?: 1 = test failures, 2 = bad selection, 3 = harness error)"
  grep -E '"(app_records|harness_records|tests_successful|tests_failed|complete)"' "$dir/run.json" | tr -d ' \n' || true; echo
}

if [ "${WARMUP:-false}" = "true" ]; then
  run_one warmup "$@"
fi
for (( i = ${START:-1}; i <= RUNS; i++ )); do
  run_one "run-$i" "$@"
done
