#!/usr/bin/env bash
# Runs the tests of the sonar-delphi module in scope (sonar-delphi-plugin) inside the container and writes their logs in
# the log-record standard 1.0.0 with the sonar-delphi extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json,
# raw/). See projects/sonar-delphi/USAGE.md and projects/sonar-delphi/SCHEMA.md.
#
# Standard variables (log-record-standard/docs/harness-interface.md):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both = Surefire's default includes, as upstream's
#                    `mvn install`; it: the module has no Failsafe / *IT tests (exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of sonar-delphi's own loggers, au.com.integradev.delphi (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default empty).
# sonar-delphi-specific variables:
#   LOGEXTRACT_ROOT_LEVEL Level of the Log4j 2 root logger (sonar-analyzer-commons, the plugin API, test libraries;
#                         default INFO, the default level of upstream's slf4j-simple).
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
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export PROJECT_VERSION=${PROJECT_VERSION:-$(cat "$LOGEXTRACT_HOME/project-version.txt" 2>/dev/null)}
export LOGEXTRACT_PHASES=""

# The module in scope (FINDINGS.md, section 9): artifactId and directory.
MODULE=sonar-delphi-plugin
MODULE_DIR=sonar-delphi-plugin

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
case "$MAVEN_OFFLINE" in true|false) ;; *) log "MAVEN_OFFLINE must be true or false"; finish 2 ;; esac

# Surefire -Dtest value. Empty selection = Surefire's default includes, exactly upstream's selection
# (no -Dtest at all).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
elif [ "$TEST_SCOPE" = "it" ]; then
  log "TEST_SCOPE=it: the module in scope has no Failsafe / *IT tests; no test runs"
  finish 2
else
  LABEL=$TEST_SCOPE
  PATTERN=""
fi

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} module=$MODULE"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
rm -rf "$WORKSPACE/$MODULE_DIR/target/surefire-reports"

# One Maven invocation, and so one test JVM (upstream: one Surefire fork, reuseForks=true). The test JVM inherits
# OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above), and gets its module, the
# application classpath (origin rules) and its Log4j 2 file from the variables and options set here. Jupiter's
# extension auto-detection loads logextract.PhaseExtension (test_body / after_each boundaries). The upstream argLine,
# JaCoCo's agent, is not set: JaCoCo is skipped (Dockerfile). Classes are compiled at image build time: only
# surefire:test runs.
ARGLINE="$RUNTIME_OPTS"
ARGLINE+=" -Djunit.jupiter.extensions.autodetection.enabled=true"
ARGLINE+=" -Dlog4j2.configurationFile=$LOGEXTRACT_HOME/log4j2-$MODULE.xml"
TEST_ARGS=()
[ -n "$PATTERN" ] && TEST_ARGS+=("-Dtest=$PATTERN")
log "surefire: module=$MODULE test=${PATTERN:-<default includes>}"
LOGEXTRACT_MODULE=$MODULE LOGEXTRACT_APP_CLASSPATH_FILE=$LOGEXTRACT_HOME/app-classpath-$MODULE.txt \
  mvn "${MVN_ARGS[@]}" -f "$MODULE_DIR/pom.xml" surefire:test \
    "${TEST_ARGS[@]}" \
    -Dmaven.test.failure.ignore=true \
    -DfailIfNoTests=false \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
    -DargLine="$ARGLINE"
rc=$?
# Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$MODULE;$PATTERN;$rc"
if [ -d "$WORKSPACE/$MODULE_DIR/target/surefire-reports" ]; then
  mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$MODULE"
  cp -r "$WORKSPACE/$MODULE_DIR/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$MODULE/"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
