#!/usr/bin/env bash
# Runs the tests of the hakunapi modules in scope inside the container and writes their logs in the log-record
# standard 1.0.0 with the hakunapi extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/hakunapi/USAGE.md and projects/hakunapi/SCHEMA.md.
#
# Standard variables (log-record-standard/docs/harness-interface.md):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both = Surefire's default includes in every module
#                    in scope, as upstream's `mvn verify`; it: the modules have no Failsafe / *IT tests (exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of hakunapi's own loggers, fi.nls.hakunapi (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default empty).
# hakunapi-specific variables:
#   TEST_MODULES          Modules whose tests run, comma-separated artifactIds, in this order (default: every module
#                         in scope, in reactor order). Only modules in scope are accepted.
#   LOGEXTRACT_ROOT_LEVEL Level of the Log4j 2 root logger (libraries; default INFO, as upstream's configurations).
#   PHASE_AGENT           true (default): JUnit 4 test_body / after_each boundaries from the logextract Java agent.
#                         false: no agent; each test is recorded entirely in test_body.
#   MAVEN_OFFLINE         true (default) runs Maven with -o; the image already holds every dependency.
#
# Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran,
# 3 harness error (output incomplete, run.json "complete": false).
set -uo pipefail

LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
export LOGEXTRACT_HOME
export WORKSPACE=${WORKSPACE:-/workspace}
export OUTPUT_DIR=${OUTPUT_DIR:-/output}
export RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
export RUN_LABEL=${RUN_LABEL:-}
export TEST_CLASSES=${TEST_CLASSES:-}
export TEST_SCOPE=${TEST_SCOPE:-all}
export LOG_LEVEL=${LOG_LEVEL:-DEBUG}
export CAPTURE_CONSOLE=${CAPTURE_CONSOLE:-true}
export MAX_STACK_DEPTH=${MAX_STACK_DEPTH:-0}
export RUNTIME_OPTS=${RUNTIME_OPTS:-}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export PHASE_AGENT=${PHASE_AGENT:-true}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export PROJECT_VERSION=${PROJECT_VERSION:-$(cat "$LOGEXTRACT_HOME/project-version.txt" 2>/dev/null)}
export LOGEXTRACT_PHASES=""

# Modules in scope (FINDINGS.md, section 9), in reactor order: artifactId -> directory.
declare -A MODULE_DIRS=(
  [hakunapi-source-gpkg]=src/hakunapi-source-gpkg
  [hakunapi-simple-webapp-jakarta]=webapp-jakarta/hakunapi-simple-webapp-jakarta
  [hakunapi-simple-webapp-test-jakarta]=webapp-jakarta/hakunapi-simple-webapp-test-jakarta
)
ALL_MODULES=hakunapi-source-gpkg,hakunapi-simple-webapp-jakarta,hakunapi-simple-webapp-test-jakarta
export TEST_MODULES=${TEST_MODULES:-$ALL_MODULES}

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }

# Output layout of the standard: existing files are replaced.
if ! mkdir -p "$OUTPUT_DIR" 2>/dev/null || ! touch "$OUTPUT_DIR/.write-test" 2>/dev/null; then
  echo "[logextract] ERROR: OUTPUT_DIR $OUTPUT_DIR is not writable" >&2
  exit 3
fi
rm -f "$OUTPUT_DIR/.write-test"
rm -rf "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" "$OUTPUT_DIR/raw"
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
  LOGEXTRACT_FORCE_EXIT=${1:-} java -cp "$LOGEXTRACT_HOME/logextract.jar" logextract.RunManifest
  local rc=$?
  log "exit code $rc"
  # Files written as root in a bind-mounted directory: hand them to the directory's owner.
  local owner
  owner=$(stat -c %u:%g "$OUTPUT_DIR" 2>/dev/null || echo "")
  if [ "$(id -u)" = "0" ] && [ -n "$owner" ] && [ "$owner" != "0:0" ]; then
    chown -R "$owner" "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" \
      "$OUTPUT_DIR/raw" 2>/dev/null || :
  fi
  exec 1>&- 2>&-
  wait "$TEE_PID" 2>/dev/null
  exit $rc
}

LOG_LEVEL=$(echo "$LOG_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL '$LOG_LEVEL'"; finish 2 ;; esac
LOGEXTRACT_ROOT_LEVEL=$(echo "$LOGEXTRACT_ROOT_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR|OFF) ;; *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac
case "$PHASE_AGENT" in true|false) ;; *) log "PHASE_AGENT must be true or false"; finish 2 ;; esac
case "$MAVEN_OFFLINE" in true|false) ;; *) log "MAVEN_OFFLINE must be true or false"; finish 2 ;; esac
IFS=',' read -r -a MODULE_LIST <<< "$(echo "$TEST_MODULES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')"
[ "${#MODULE_LIST[@]}" -gt 0 ] || { log "TEST_MODULES is empty"; finish 2; }
for m in "${MODULE_LIST[@]}"; do
  [ -n "${MODULE_DIRS[$m]:-}" ] || { log "Unknown module '$m' in TEST_MODULES (expected some of $ALL_MODULES)"; finish 2; }
done

# Surefire -Dtest value. Empty selection = Surefire's default includes in every module, exactly upstream's selection
# (no -Dtest at all).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
elif [ "$TEST_SCOPE" = "it" ]; then
  log "TEST_SCOPE=it: the modules in scope have no Failsafe / *IT tests; no test runs"
  finish 2
else
  LABEL=$TEST_SCOPE
  PATTERN=""
fi

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} modules=$TEST_MODULES phase_agent=$PHASE_AGENT"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
for m in "${MODULE_LIST[@]}"; do rm -rf "$WORKSPACE/${MODULE_DIRS[$m]}/target/surefire-reports"; done

# One Maven invocation, and so one test JVM, per module (upstream: one Surefire fork per module, reuseForks=true). The
# test JVM inherits OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above), and gets its
# module, its runtime classpath (origin rules) and its Log4j 2 file from the variables set here. Classes are compiled
# at image build time: only surefire:test runs.
for m in "${MODULE_LIST[@]}"; do
  ARGLINE="$RUNTIME_OPTS"
  [ "$PHASE_AGENT" = "true" ] && ARGLINE+=" -javaagent:$LOGEXTRACT_HOME/logextract.jar"
  ARGLINE+=" -Dlog4j2.configurationFile=$LOGEXTRACT_HOME/log4j2-$m.xml"
  ARGLINE+=" -Djava.util.logging.config.file=$LOGEXTRACT_HOME/jul-logging.properties"
  TEST_ARGS=()
  [ -n "$PATTERN" ] && TEST_ARGS+=("-Dtest=$PATTERN")
  log "surefire: module=$m test=${PATTERN:-<default includes>}"
  LOGEXTRACT_MODULE=$m LOGEXTRACT_APP_CLASSPATH_FILE=$LOGEXTRACT_HOME/app-classpath-$m.txt \
    mvn "${MVN_ARGS[@]}" -pl "${MODULE_DIRS[$m]}" surefire:test \
      "${TEST_ARGS[@]}" \
      -Dmaven.test.failure.ignore=true \
      -DfailIfNoTests=false \
      -Dsurefire.failIfNoSpecifiedTests=false \
      -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
      -DargLine="$ARGLINE"
  rc=$?
  # Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
  LOGEXTRACT_PHASES+="${LOGEXTRACT_PHASES:+|}$LABEL;$m;$PATTERN;$rc"
  if [ -d "$WORKSPACE/${MODULE_DIRS[$m]}/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$m"
    cp -r "$WORKSPACE/${MODULE_DIRS[$m]}/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$m/"
  fi
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
