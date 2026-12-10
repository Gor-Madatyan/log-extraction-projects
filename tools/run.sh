#!/usr/bin/env bash
# Run a project's harness image once, as its projects/<id>/run.env specifies, and write the output files.
#
# Usage: tools/run.sh <id> [options] [VAR=VALUE ...] [-- extra docker run args]
#
#   VAR=VALUE            container variable, passed to the container as is (-e VAR=VALUE); overrides run.env.
#                        Any variable the harness reads: TEST_CLASSES, TEST_SCOPE, LOG_LEVEL, RUN_ID, RUN_LABEL,
#                        CAPTURE_CONSOLE, MAX_STACK_DEPTH, RUNTIME_OPTS... (see projects/<id>/USAGE.md).
#                        TEST_CLASSES=... replaces the classes file; TEST_CLASSES= (empty) runs the whole suite.
#   --out DIR            output directory (default RUN_OUT_DIR, else data/<id>/output/run)
#   --classes-file FILE  run the classes listed in FILE (one per line, '#' comment lines) instead of RUN_CLASSES_FILE
#   --suite              whole suite: ignore RUN_CLASSES_FILE
#   --build              rebuild the image first (tools/build.sh)
#   --no-build           never build; fail if the image is missing
#   --validate           validate the output afterwards with RUN_VALIDATE
#   --dry-run            print the docker command and stop
#   --batch NAMES        several runs, one after the other, in ONE container: NAMES is a comma-separated list of run
#                        names (letters, digits, . _ -). --out is then the parent directory: run NAME writes
#                        <out>/NAME, its console <out>/NAME.console.log, and gets RUN_LABEL=NAME. The image's own
#                        entrypoint is called once per run, so every run still gets a fresh test JVM.
#                        Used by tools/run-repeated.sh. Exit code: the highest run exit code.
#   -- ARGS              extra "docker run" arguments, after RUN_DOCKER_ARGS (e.g. -- --cpus=2 --network none)
#
# Without --build/--no-build the image is built when it is missing or its GIT_COMMIT differs from upstream.env.
# The console goes to the terminal and to <out>.console.log. Exit code: the container's (0 ok, 1 test failures,
# 2 bad selection, 3 harness error); 4 if the container exited 0 but validation failed; 64 usage error.
#
# projects/<id>/run.env (bash, sourced; paths relative to the repository root; every entry optional):
#   RUN_IMAGE=<id>-test-logs
#   RUN_OUT_DIR=data/<id>/output/run
#   RUN_CLASSES_FILE=projects/<id>/scripts/sample-classes.txt   # empty or unset: whole suite
#   RUN_ENV=(TEST_SCOPE=unit ...)                               # default container variables
#   RUN_DOCKER_ARGS=(--privileged ...)                           # extra docker run arguments
#   RUN_VALIDATE=(python3 ... {out} ...)                         # validation command; {out} = output directory
set -euo pipefail
root=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
cd "$root"

usage() { sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//' >&2; exit 64; }
die() { echo "run.sh: $*" >&2; exit 64; }

[ $# -ge 1 ] || usage
case $1 in -h|--help) usage ;; esac
id=$1; shift
[ -f "projects/$id/upstream.env" ] || die "unknown project '$id' (no projects/$id/upstream.env)"
[ -f "projects/$id/Dockerfile" ] || die "project '$id' has no harness yet (no projects/$id/Dockerfile)"
[ -f "projects/$id/run.env" ] || die "project '$id' has no run specification (projects/$id/run.env)"

RUN_IMAGE=$id-test-logs
RUN_OUT_DIR=data/$id/output/run
RUN_CLASSES_FILE=
RUN_ENV=()
RUN_DOCKER_ARGS=()
RUN_VALIDATE=()
# shellcheck source=/dev/null
source "projects/$id/run.env"
# shellcheck source=/dev/null
source "projects/$id/upstream.env"

# Container variables: names and values in two parallel arrays (bash 3.2 has no associative arrays); last set wins.
env_keys=(); env_vals=()
set_env() {
  local i
  for i in ${env_keys[@]+"${!env_keys[@]}"}; do
    if [ "${env_keys[$i]}" = "$1" ]; then env_vals[$i]=$2; return; fi
  done
  env_keys+=("$1"); env_vals+=("$2")
}
has_env() {
  local k
  for k in ${env_keys[@]+"${env_keys[@]}"}; do [ "$k" = "$1" ] && return 0; done
  return 1
}

out=$RUN_OUT_DIR classes_file=$RUN_CLASSES_FILE build=auto validate=false dry_run=false
cli_env=(); extra_args=(); batch=
while [ $# -gt 0 ]; do
  case $1 in
    --out) out=${2:?--out needs a directory}; shift ;;
    --classes-file) classes_file=${2:?--classes-file needs a file}; shift ;;
    --suite) classes_file= ;;
    --build) build=always ;;
    --no-build) build=never ;;
    --validate) validate=true ;;
    --dry-run) dry_run=true ;;
    --batch) batch=${2:?--batch needs a comma-separated list of run names}; shift ;;
    --) shift; extra_args=("$@"); break ;;
    -h|--help) usage ;;
    [A-Za-z_]*=*) cli_env+=("$1") ;;
    *) die "unexpected argument '$1' (see tools/run.sh --help)" ;;
  esac
  shift
done

for kv in ${RUN_ENV[@]+"${RUN_ENV[@]}"}; do set_env "${kv%%=*}" "${kv#*=}"; done
for kv in ${cli_env[@]+"${cli_env[@]}"}; do set_env "${kv%%=*}" "${kv#*=}"; done
if ! has_env TEST_CLASSES && [ -n "$classes_file" ]; then
  [ -f "$classes_file" ] || die "classes file not found: $classes_file"
  set_env TEST_CLASSES "$(grep -v -E '^[[:space:]]*(#|$)' "$classes_file" | sed 's/^[[:space:]]*//; s/[[:space:]]*$//' | paste -sd, -)"
  selection="$(grep -c -v -E '^[[:space:]]*(#|$)' "$classes_file") classes from $classes_file"
elif has_env TEST_CLASSES; then
  selection="TEST_CLASSES from the command line or run.env"
else
  selection="whole suite"
fi

# Image: build when missing or built from another upstream commit.
image_commit=$(docker image inspect "$RUN_IMAGE" --format '{{range .Config.Env}}{{println .}}{{end}}' 2>/dev/null \
  | sed -n 's/^GIT_COMMIT=//p' || true)
image_exists=$(docker image inspect "$RUN_IMAGE" > /dev/null 2>&1 && echo true || echo false)
need_build=false
case $build in
  always) need_build=true ;;
  never) $image_exists || $dry_run || die "image $RUN_IMAGE not found (run tools/build.sh $id, or drop --no-build)" ;;
  auto) if ! $image_exists || [ "$image_commit" != "$UPSTREAM_COMMIT" ]; then need_build=true; fi ;;
esac

case $out in /*) ;; *) out=$root/$out ;; esac
out=${out%/}
batch_names=()
if [ -n "$batch" ]; then
  case $batch in *[!A-Za-z0-9._,-]*|,*|*,|*,,*) die "--batch: run names are letters, digits, . _ - separated by commas" ;; esac
  IFS=, read -r -a batch_names <<< "$batch"
fi

docker_cmd=(docker run --rm -v "$out:/output")
for i in ${env_keys[@]+"${!env_keys[@]}"}; do docker_cmd+=(-e "${env_keys[$i]}=${env_vals[$i]}"); done
docker_cmd+=(${RUN_DOCKER_ARGS[@]+"${RUN_DOCKER_ARGS[@]}"} ${extra_args[@]+"${extra_args[@]}"})

# Batch: replace the entrypoint by a loop that calls the image's entrypoint once per run (set after the build,
# since it reads the entrypoint from the image).
# shellcheck disable=SC2016 # expanded by the container's sh
batch_loop='
rc_max=0
IFS=,; set -f
for name in $BATCH_RUNS; do
  unset IFS
  echo "[batch $(date -u +%H:%M:%SZ)] $name: start -> /output/$name"
  { OUTPUT_DIR=/output/$name RUN_LABEL=$name "$@"; echo $? > "/output/$name.exit"; } 2>&1 | tee "/output/$name.console.log"
  rc=$(cat "/output/$name.exit")
  echo "[batch $(date -u +%H:%M:%SZ)] $name: exit $rc"
  [ "$rc" -le "$rc_max" ] || rc_max=$rc
done
exit $rc_max'
set_batch_cmd() {
  local ep=()
  if docker image inspect "$RUN_IMAGE" > /dev/null 2>&1; then
    while IFS= read -r line; do [ -n "$line" ] && ep+=("$line"); done \
      < <(docker image inspect "$RUN_IMAGE" --format '{{range .Config.Entrypoint}}{{println .}}{{end}}')
    [ ${#ep[@]} -gt 0 ] || die "image $RUN_IMAGE has no ENTRYPOINT"
  else
    ep=("<entrypoint of $RUN_IMAGE>")
  fi
  docker_cmd+=(-e "BATCH_RUNS=$batch" --entrypoint sh "$RUN_IMAGE" -c "$batch_loop" batch "${ep[@]}")
}
if [ -z "$batch" ]; then docker_cmd+=("$RUN_IMAGE"); fi

echo "project:   $id (upstream ${UPSTREAM_COMMIT:0:8})"
echo "image:     $RUN_IMAGE$($need_build && echo ' (will be built)')"
echo "selection: $selection"
if [ -n "$batch" ]; then
  echo "output:    $out/{$batch} (${#batch_names[@]} runs in one container)"
else
  echo "output:    $out"
fi
if $dry_run; then
  if [ -n "$batch" ]; then set_batch_cmd; fi
  printf '%q ' "${docker_cmd[@]}"; echo
  exit 0
fi

docker info > /dev/null 2>&1 || die "Docker daemon not reachable (start Docker Desktop)"
if $need_build; then
  tools/build.sh "$id"
fi
if [ -n "$batch" ]; then set_batch_cmd; fi

# Summary of one run's output directory, and its validation; prints, and sets rc_run to 4 if a run that exited 0
# fails validation.
report() {
  local dir=$1 cmd=() a
  python3 -I - "$dir" <<'EOF' || true
import json, os, sys
out = sys.argv[1]
try:
    with open(os.path.join(out, 'run.json')) as fh:
        m = json.load(fh)
    print(f"run.json:  complete={m.get('complete')} exit_code={m.get('exit_code')} counts={json.dumps(m.get('counts'))}")
except (OSError, ValueError) as e:
    print(f'run.json:  missing or unreadable ({e})')
for name in ('app-logs.jsonl', 'harness-logs.jsonl'):
    path = os.path.join(out, name)
    if os.path.exists(path):
        with open(path, 'rb') as fh:
            lines = sum(1 for _ in fh)
        print(f'{name + ":":20} {lines:>10,} records {os.path.getsize(path) / 1e6:>10.1f} MB')
    else:
        print(f'{name + ":":20} missing')
EOF
  if $validate; then
    [ ${#RUN_VALIDATE[@]} -gt 0 ] || die "projects/$id/run.env defines no RUN_VALIDATE"
    for a in "${RUN_VALIDATE[@]}"; do cmd+=("${a//\{out\}/$dir}"); done
    echo "validate:  ${cmd[*]}"
    if ! "${cmd[@]}" && [ "$rc_run" -eq 0 ]; then rc_run=4; fi
  fi
}

start=$SECONDS
if [ -n "$batch" ]; then
  for name in "${batch_names[@]}"; do mkdir -p "$out/$name"; rm -f "$out/$name.exit"; done
  echo "[$(date -u +%H:%M:%SZ)] running ${#batch_names[@]} runs in one container; consoles -> $out/<run>.console.log"
  set +e
  "${docker_cmd[@]}"
  set -e
  echo
  rc=0
  for name in "${batch_names[@]}"; do
    rc_run=$(cat "$out/$name.exit" 2>/dev/null || echo 3)
    rm -f "$out/$name.exit"
    echo "[$name] exit $rc_run (0 ok, 1 test failures, 2 bad selection, 3 harness error)"
    report "$out/$name"
    [ "$rc_run" -le "$rc" ] || rc=$rc_run
  done
  echo "[$(date -u +%H:%M:%SZ)] batch done, $((SECONDS - start)) s"
  exit "$rc"
fi

mkdir -p "$out"
console="$out.console.log"
echo "[$(date -u +%H:%M:%SZ)] running; console -> $console"
set +e
"${docker_cmd[@]}" 2>&1 | tee "$console"
rc=${PIPESTATUS[0]}
set -e
echo
echo "[$(date -u +%H:%M:%SZ)] exit $rc (0 ok, 1 test failures, 2 bad selection, 3 harness error), $((SECONDS - start)) s"
rc_run=$rc
report "$out"
exit "$rc_run"
