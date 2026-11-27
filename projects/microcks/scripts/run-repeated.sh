#!/usr/bin/env bash
# Run the log-extraction container several times in a row, one output directory per run.
#
# Usage: log-extraction/scripts/run-repeated.sh [RUNS] [OUT_DIR] [-- extra "docker run" args]
#   RUNS     number of runs (default 5)
#   OUT_DIR  parent directory for run-1 .. run-N (default log-extraction/runs)
# Environment:
#   IMAGE         image to run (default microcks-test-logs)
#   CACHE_VOLUME  Docker-in-Docker image cache volume (default microcks-test-logs-docker)
#   WARMUP=true   do one extra, discarded run first (fills the image cache)
#   START=N       first run index (default 1), to resume an interrupted series
set -euo pipefail

RUNS=${1:-5}
OUT_DIR=${2:-"$(dirname "$0")/../runs"}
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
    "$@" "$IMAGE" > "$dir/console.log" 2>&1 || echo "  (container exit code $?)"
  grep -E '"(app|harness)_log_records"|"(successful|failed)"' "$dir/run-info.json" | tr -d ' \n' || true; echo
}

if [ "${WARMUP:-false}" = "true" ]; then
  run_one warmup "$@"
fi
for (( i = ${START:-1}; i <= RUNS; i++ )); do
  run_one "run-$i" "$@"
done
