#!/usr/bin/env bash
# Run a project's harness several times in a row with the same selection, one output directory per run.
# Used for the determinism study (projects/<id>/DETERMINISM.md). By default all runs share ONE container
# (tools/run.sh --batch): the image's entrypoint is called once per run, so each run still gets its own test JVM,
# but files a run leaves in the container (outside its output directory) are seen by the next runs.
#
# Usage: tools/run-repeated.sh <id> [options] [run.sh arguments]
#
#   -n, --runs N     number of measured runs (default 5)
#   --out-dir DIR    parent directory of the run directories (default data/<id>/runs)
#   --prefix NAME    run directories are NAME-1 .. NAME-N (default run); also the RUN_LABEL of each run
#   --start N        first run index (default 1), to resume an interrupted series
#   --container-per-run  a fresh container for each run (one tools/run.sh call per run), as before 2026-12-10
#
# Everything else goes to tools/run.sh as is: VAR=VALUE container variables, --classes-file FILE, --suite,
# --build, --no-build, --validate, and "-- extra docker run args" (e.g. "-- --cpus=1" for a slowed-down series).
# Selection, image and Docker arguments come from projects/<id>/run.env, as for tools/run.sh.
# An existing run directory is deleted before its run. Each run's console is kept in
# <run directory>.console.log; this script prints only a summary per run. Exit code: the highest run exit code.
set -euo pipefail
root=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
cd "$root"

usage() { sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//' >&2; exit 64; }
die() { echo "run-repeated.sh: $*" >&2; exit 64; }

[ $# -ge 1 ] || usage
case $1 in -h|--help) usage ;; esac
id=$1; shift

runs=5 start=1 prefix=run out_dir=data/$id/runs dry_run=false per_run=false
pass=()
while [ $# -gt 0 ]; do
  case $1 in
    -n|--runs) runs=${2:?--runs needs a number}; shift ;;
    --out-dir) out_dir=${2:?--out-dir needs a directory}; shift ;;
    --prefix) prefix=${2:?--prefix needs a name}; shift ;;
    --start) start=${2:?--start needs a number}; shift ;;
    --container-per-run) per_run=true ;;
    --batch) die "--batch is set by this script" ;;
    --out) die "use --out-dir (the parent of the run directories), not --out" ;;
    --dry-run) dry_run=true; pass+=("$1") ;;
    --) pass+=("$@"); break ;;
    -h|--help) usage ;;
    *) pass+=("$1") ;;
  esac
  shift
done
case $runs$start in *[!0-9]*) die "--runs and --start must be numbers" ;; esac

filter() { grep -E '^(selection:|output:|\[.*\] exit |\[batch .*\] |\[.*\] (batch done|running)|run\.json:|validate:|run\.sh:|docker )' | sed 's/^/  /'; }
$dry_run || mkdir -p "$out_dir"

if ! $per_run; then
  names=()
  for (( i = start; i <= runs; i++ )); do
    names+=("$prefix-$i")
    $dry_run || rm -rf "${out_dir:?}/$prefix-$i" "$out_dir/$prefix-$i.console.log"
  done
  [ ${#names[@]} -gt 0 ] || die "no runs (--start is after --runs)"
  batch=$(IFS=,; echo "${names[*]}")
  set +e
  tools/run.sh "$id" --out "$out_dir" --batch "$batch" ${pass[@]+"${pass[@]}"} 2>&1 | filter
  rc=${PIPESTATUS[0]}
  set -e
  exit "$rc"
fi

rc_max=0
run_one() {
  local name=$1 dir=$out_dir/$1 rc
  $dry_run || rm -rf "$dir"
  echo "[$(date -u +%H:%M:%S)] $name -> $dir"
  set +e
  # The first run may build the image; later runs find it up to date.
  tools/run.sh "$id" --out "$dir" RUN_LABEL="$name" ${pass[@]+"${pass[@]}"} 2>&1 | filter
  rc=${PIPESTATUS[0]}
  set -e
  [ "$rc" -le "$rc_max" ] || rc_max=$rc
}

for (( i = start; i <= runs; i++ )); do
  run_one "$prefix-$i"
done
exit "$rc_max"
