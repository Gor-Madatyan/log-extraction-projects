#!/usr/bin/env bash
# Runs Microcks tests inside the container and extracts their logs as JSONL.
#
# Environment:
#   TEST_CLASSES   Comma-separated test classes / patterns (Surefire -Dtest syntax, e.g.
#                  "URIBuilderTest,OpenAPIImporterTest#testSimpleOpenAPIImportYAML").
#                  Empty = whole test suite (see TEST_SCOPE).
#   TEST_SCOPE     Used when TEST_CLASSES is empty: all (default, *Test + *IT), unit (*Test), it (*IT).
#   TEST_MODULES   Comma-separated Maven modules (default: commons/util,commons/model,commons/util-el,webapp).
#   OUTPUT_DIR     Where app-logs.jsonl / harness-logs.jsonl are written (default /output).
#   RUN_ID         Run identifier (default: random UUID).  RUN_LABEL: optional free-form label.
#   REUSE_FORKS    auto (default): unit tests share one JVM per module (Maven default) and every *IT class gets
#                  a fresh JVM (as the project's "it" profile does: ITs share a static MongoDB container and
#                  leak state otherwise). true / false force one behaviour for every selected test.
#   TEST_JVM_OPTS  Extra JVM options for the test forks (default -Xmx1g).
#   LOGEXTRACT_APP_LEVEL / LOGEXTRACT_HARNESS_LEVEL / LOGEXTRACT_ROOT_LEVEL   Logger levels.
#   MAVEN_OFFLINE  true (default) runs Maven with -o; the image already holds every dependency.
#   DOCKER_MODE    auto (default) | dind | socket | none - Docker daemon used by Testcontainers (see below).
set -uo pipefail

LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
WORKSPACE=${WORKSPACE:-/workspace}
OUTPUT_DIR=${OUTPUT_DIR:-/output}
RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
RUN_LABEL=${RUN_LABEL:-}
TEST_CLASSES=${TEST_CLASSES:-}
TEST_SCOPE=${TEST_SCOPE:-all}
TEST_MODULES=${TEST_MODULES:-commons/util,commons/model,commons/util-el,webapp}
REUSE_FORKS=${REUSE_FORKS:-auto}
TEST_JVM_OPTS=${TEST_JVM_OPTS:--Xmx1g}
MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}

log() { echo "[logextract] $*"; }

mkdir -p "$OUTPUT_DIR"
rm -f "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run-info.json"
rm -rf "$OUTPUT_DIR/surefire-reports"

# Testcontainers-based tests (every *IT class and a few *Test classes) need a Docker daemon.
#   dind   (recommended) start a Docker daemon inside this container (needs --privileged). Containers started
#          by Testcontainers publish their ports on this container's localhost, exactly as on a developer
#          machine, which tests such as TestControllerIT rely on (they hard-code http://localhost:<port>).
#          Mount a volume on /var/lib/docker to keep pulled images between runs.
#   socket use the host daemon through a mounted /var/run/docker.sock. Mapped ports are then reached via
#          host.docker.internal; tests hard-coding localhost:<mapped port> fail.
#   none   no Docker: Testcontainers-based tests fail (their logs are still captured).
#   auto   (default) socket if /var/run/docker.sock is mounted, else dind if privileged, else none.
DOCKER_MODE=${DOCKER_MODE:-auto}
DOCKERD_PID=

is_privileged() {
  local cap
  cap=$(awk '/^CapEff/ {print $2}' /proc/self/status)
  (( (0x$cap >> 21) & 1 ))   # CAP_SYS_ADMIN
}

start_dind() {
  # cgroup v2 nesting (same trick as the official docker:dind image).
  if [ -f /sys/fs/cgroup/cgroup.controllers ]; then
    mkdir -p /sys/fs/cgroup/init
    xargs -rn1 < /sys/fs/cgroup/cgroup.procs > /sys/fs/cgroup/init/cgroup.procs 2>/dev/null || :
    sed -e 's/ / +/g' -e 's/^/+/' < /sys/fs/cgroup/cgroup.controllers \
      > /sys/fs/cgroup/cgroup.subtree_control 2>/dev/null || :
  fi
  dockerd --host=unix:///var/run/docker.sock --storage-driver="${DIND_STORAGE_DRIVER:-overlay2}" \
    > /var/log/dockerd.log 2>&1 &
  DOCKERD_PID=$!
  for _ in $(seq 1 60); do
    docker info >/dev/null 2>&1 && break
    sleep 1
  done
  if ! docker info >/dev/null 2>&1; then
    log "ERROR: Docker-in-Docker daemon did not start"; tail -20 /var/log/dockerd.log; exit 3
  fi
  # Leftovers from a previous run sharing the /var/lib/docker volume.
  docker rm -f $(docker ps -aq) >/dev/null 2>&1 || :
  docker network prune -f >/dev/null 2>&1 || :
}

stop_dind() {
  if [ -n "$DOCKERD_PID" ]; then
    docker rm -f $(docker ps -aq) >/dev/null 2>&1 || :
    kill -TERM "$DOCKERD_PID" 2>/dev/null; wait "$DOCKERD_PID" 2>/dev/null || :
  fi
}

if [ "$DOCKER_MODE" = "auto" ]; then
  if [ -S /var/run/docker.sock ]; then DOCKER_MODE=socket
  elif is_privileged && command -v dockerd >/dev/null; then DOCKER_MODE=dind
  else DOCKER_MODE=none; fi
fi
case "$DOCKER_MODE" in
  dind)
    start_dind
    trap stop_dind EXIT ;;
  socket)
    if [ -z "${TESTCONTAINERS_HOST_OVERRIDE:-}" ] && getent hosts host.docker.internal >/dev/null 2>&1; then
      # Testcontainers' containers are siblings of this one: reach their mapped ports through the host.
      export TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal
    fi
    log "WARNING: socket mode: tests that hard-code localhost:<mapped port> (TestControllerIT) fail; prefer --privileged (dind)." ;;
  none)
    log "WARNING: no Docker daemon; Testcontainers-based tests will fail (their logs are still captured)." ;;
  *) log "Unknown DOCKER_MODE '$DOCKER_MODE' (expected auto|dind|socket|none)"; exit 2 ;;
esac

# Execution phases: "label;surefire -Dtest value (empty = pom includes);reuseForks".
reuse() { if [ "$REUSE_FORKS" = "auto" ]; then echo "$1"; else echo "$REUSE_FORKS"; fi; }
PHASES=()
if [ -n "$TEST_CLASSES" ]; then
  PHASES+=("selected;$TEST_CLASSES;$(reuse true)")
  SELECTION="classes:$TEST_CLASSES"
else
  case "$TEST_SCOPE" in
    unit) PHASES+=("unit;;$(reuse true)") ;;                       # pom includes: **/*Test.java
    it)   PHASES+=("it;*IT;$(reuse false)") ;;
    all)  PHASES+=("unit;;$(reuse true)" "it;*IT;$(reuse false)") ;;
    *)    log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; exit 2 ;;
  esac
  SELECTION="suite:$TEST_SCOPE"
fi

ARGLINE="$TEST_JVM_OPTS -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Dlogging.config=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Djunit.jupiter.extensions.autodetection.enabled=true"

MVN_ARGS=(-B -ntp -fae -Dgit.hooks.skip=true -Dspotless.check.skip=true)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

# Read by the extractor inside every forked test JVM.
export LOGEXTRACT_OUTPUT_DIR="$OUTPUT_DIR" RUN_ID RUN_LABEL

# Remove stale Surefire reports so the copied ones belong to this run only.
IFS=',' read -r -a MODULE_LIST <<< "$TEST_MODULES"
for m in "${MODULE_LIST[@]}"; do rm -rf "$WORKSPACE/$m/target/surefire-reports"; done

STARTED_AT=$(date -u +%Y-%m-%dT%H:%M:%SZ)
log "run_id=$RUN_ID selection=$SELECTION modules=$TEST_MODULES docker=$DOCKER_MODE phases=${PHASES[*]}"

cd "$WORKSPACE" || exit 1
MVN_EXIT=0
PHASE_SUMMARY=""
for phase in "${PHASES[@]}"; do
  IFS=';' read -r label pattern reuse_forks <<< "$phase"
  TEST_ARGS=()
  [ -n "$pattern" ] && TEST_ARGS+=("-Dtest=$pattern")
  log "phase $label: test=${pattern:-<pom includes>} reuseForks=$reuse_forks"
  mvn "${MVN_ARGS[@]}" -pl "$TEST_MODULES" surefire:test \
    -Dmaven.test.failure.ignore=true \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -DreuseForks="$reuse_forks" \
    -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
    -DargLine="$ARGLINE" \
    "${TEST_ARGS[@]}"
  rc=$?
  [ $rc -ne 0 ] && MVN_EXIT=$rc
  PHASE_SUMMARY+="${PHASE_SUMMARY:+, }{\"label\": \"$label\", \"test\": \"$pattern\", \"reuse_forks\": $reuse_forks, \"maven_exit_code\": $rc}"
done
FINISHED_AT=$(date -u +%Y-%m-%dT%H:%M:%SZ)

for m in "${MODULE_LIST[@]}"; do
  if [ -d "$WORKSPACE/$m/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/surefire-reports/$m"
    cp -r "$WORKSPACE/$m/target/surefire-reports/." "$OUTPUT_DIR/surefire-reports/$m/"
  fi
done

count() { [ -f "$1" ] && wc -l < "$1" | tr -d ' ' || echo 0; }
APP_LINES=$(count "$OUTPUT_DIR/app-logs.jsonl")
HARNESS_LINES=$(count "$OUTPUT_DIR/harness-logs.jsonl")
status_count() { grep -c "\"event\":\"test_finished\",\"status\":\"$1\"" "$OUTPUT_DIR/harness-logs.jsonl" 2>/dev/null || true; }

cat > "$OUTPUT_DIR/run-info.json" <<EOF
{
  "run_id": "$RUN_ID",
  "run_label": "$RUN_LABEL",
  "selection": "$SELECTION",
  "modules": "$TEST_MODULES",
  "phases": [$PHASE_SUMMARY],
  "docker_mode": "$DOCKER_MODE",
  "started_at": "$STARTED_AT",
  "finished_at": "$FINISHED_AT",
  "maven_exit_code": $MVN_EXIT,
  "app_log_records": $APP_LINES,
  "harness_log_records": $HARNESS_LINES,
  "tests": {
    "successful": $(status_count SUCCESSFUL),
    "failed": $(status_count FAILED),
    "aborted": $(status_count ABORTED),
    "skipped": $(grep -c '"event":"skipped","status":"SKIPPED"' "$OUTPUT_DIR/harness-logs.jsonl" 2>/dev/null || true)
  }
}
EOF

log "app-logs.jsonl: $APP_LINES records, harness-logs.jsonl: $HARNESS_LINES records"
cat "$OUTPUT_DIR/run-info.json"
exit $MVN_EXIT
