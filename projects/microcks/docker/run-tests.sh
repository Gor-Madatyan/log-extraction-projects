#!/usr/bin/env bash
# Runs Microcks tests inside the container and writes their logs in the log-record standard 1.0.0
# (app-logs.jsonl, harness-logs.jsonl, run.json, raw/). See projects/microcks/README.md and SCHEMA.md.
#
# Standard variables (README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) and unit run every *Test class; it (*IT) runs nothing,
#                    since the modules in scope have no *IT class, and exits with code 2.
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the io.github.microcks loggers (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test forks (default -Xmx1g).
# microcks-specific variables:
#   TEST_MODULES     Comma-separated Maven modules (default: the modules in scope, FINDINGS.md section 9).
#   LOGEXTRACT_HARNESS_LEVEL / LOGEXTRACT_ROOT_LEVEL   Levels of the test-tooling loggers and of the root logger.
#   MAVEN_OFFLINE    true (default) runs Maven with -o; the image already holds every dependency.
#
# Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran,
# 3 harness error (output incomplete, run.json "complete": false).
set -uo pipefail

LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
export WORKSPACE=${WORKSPACE:-/workspace}
export OUTPUT_DIR=${OUTPUT_DIR:-/output}
export RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
export RUN_LABEL=${RUN_LABEL:-}
export TEST_CLASSES=${TEST_CLASSES:-}
export TEST_SCOPE=${TEST_SCOPE:-all}
export LOG_LEVEL=${LOG_LEVEL:-DEBUG}
export CAPTURE_CONSOLE=${CAPTURE_CONSOLE:-true}
export MAX_STACK_DEPTH=${MAX_STACK_DEPTH:-0}
export RUNTIME_OPTS=${RUNTIME_OPTS:--Xmx1g}
export TEST_MODULES=${TEST_MODULES:-commons/util,commons/model,commons/util-el}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export LOGEXTRACT_HARNESS_LEVEL=${LOGEXTRACT_HARNESS_LEVEL:-INFO}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_PHASES=""

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }

# Output layout of the standard: existing files are replaced.
mkdir -p "$OUTPUT_DIR"
rm -rf "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" "$OUTPUT_DIR/raw" \
       "$OUTPUT_DIR/run-info.json" "$OUTPUT_DIR/surefire-reports" "$OUTPUT_DIR/console.log"   # pre-standard names
mkdir -p "$OUTPUT_DIR/raw"
: > "$OUTPUT_DIR/app-logs.jsonl"
: > "$OUTPUT_DIR/harness-logs.jsonl"
exec > >(tee -a "$OUTPUT_DIR/raw/console.log") 2>&1
TEE_PID=$!

export LOGEXTRACT_STARTED_AT
LOGEXTRACT_STARTED_AT=$(now)

# Writes run.json and exits with the harness exit code (forced when an argument is given).
finish() {
  export LOGEXTRACT_FINISHED_AT
  LOGEXTRACT_FINISHED_AT=$(now)
  LOGEXTRACT_FORCE_EXIT=${1:-} java -cp "$LOGEXTRACT_HOME/logextract.jar" io.github.microcks.logextract.RunManifest
  local rc=$?
  log "exit code $rc"
  exec 1>&- 2>&-
  wait "$TEE_PID" 2>/dev/null
  exit $rc
}

for old in LOGEXTRACT_APP_LEVEL:LOG_LEVEL LOGEXTRACT_CAPTURE_CONSOLE:CAPTURE_CONSOLE \
           LOGEXTRACT_MAX_STACK_DEPTH:MAX_STACK_DEPTH TEST_JVM_OPTS:RUNTIME_OPTS; do
  name=${old%%:*}
  [ -n "${!name:-}" ] && log "WARNING: $name is no longer read; use ${old#*:}"
done

LOG_LEVEL=$(echo "$LOG_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL '$LOG_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac

# Execution phases: "label;surefire -Dtest value (empty = pom includes)". One JVM per module (Maven default).
PHASES=()
if [ -n "$TEST_CLASSES" ]; then
  TEST_PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
  PHASES+=("selected;$TEST_PATTERN")
else
  case "$TEST_SCOPE" in
    all|unit) PHASES+=("unit;") ;;                                  # pom includes: **/*Test.java
    it) log "TEST_SCOPE=it: the modules in scope have no *IT class, no test runs"; finish 2 ;;
  esac
fi

ARGLINE="$RUNTIME_OPTS -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Dlogging.config=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Djunit.jupiter.extensions.autodetection.enabled=true"

MVN_ARGS=(-B -ntp -fae -Dgit.hooks.skip=true -Dspotless.check.skip=true)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

# Remove stale Surefire reports so the copied ones belong to this run only.
IFS=',' read -r -a MODULE_LIST <<< "$TEST_MODULES"
for m in "${MODULE_LIST[@]}"; do rm -rf "$WORKSPACE/$m/target/surefire-reports"; done

log "run_id=$RUN_ID classes=${TEST_CLASSES:-<suite:$TEST_SCOPE>} modules=$TEST_MODULES phases=${PHASES[*]}"

cd "$WORKSPACE" || finish 3
# The forked test JVMs inherit OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
for phase in "${PHASES[@]}"; do
  IFS=';' read -r label pattern <<< "$phase"
  TEST_ARGS=()
  [ -n "$pattern" ] && TEST_ARGS+=("-Dtest=$pattern")
  log "phase $label: test=${pattern:-<pom includes>}"
  mvn "${MVN_ARGS[@]}" -pl "$TEST_MODULES" surefire:test \
    -Dmaven.test.failure.ignore=true \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
    -DargLine="$ARGLINE" \
    "${TEST_ARGS[@]}"
  rc=$?
  # Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
  LOGEXTRACT_PHASES+="${LOGEXTRACT_PHASES:+|}$label;$pattern;$rc"
done

for m in "${MODULE_LIST[@]}"; do
  if [ -d "$WORKSPACE/$m/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$m"
    cp -r "$WORKSPACE/$m/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$m/"
  fi
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
