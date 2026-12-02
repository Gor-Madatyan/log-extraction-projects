#!/usr/bin/env bash
# Runs BChemXtract tests inside the container and writes their logs in the LogPath log-record standard 1.0.0 with the
# bchemxtract extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/bchemxtract/USAGE.md and projects/bchemxtract/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both exactly Surefire's default includes as in
#                    upstream's `mvn verify` (BChemXtract has no Failsafe tests); it (*IT classes: there are none, so
#                    exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the org.beilstein.chemxtract loggers (default DEBUG; upstream has no Log4j configuration,
#                    so it logs at Log4j's default ERROR).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVM (default -Xmx1g).
# bchemxtract-specific variables:
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger, i.e. of third-party libraries (default ERROR, upstream's level).
#   MAVEN_OFFLINE         true (default) runs Maven with -o; the image already holds every dependency.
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
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-ERROR}
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
export LOGEXTRACT_LOG4J_VERSION=${LOGEXTRACT_LOG4J_VERSION:-2.26.1}
export LOGEXTRACT_PHASES=""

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
  LOGEXTRACT_FORCE_EXIT=${1:-} java -cp "$LOGEXTRACT_HOME/logextract.jar" logpath.logextract.RunManifest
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
case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR|OFF) ;;
  *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac

# Surefire -Dtest value. Upstream runs `mvn verify` with Surefire's default includes and no Failsafe, so the whole
# suite (TEST_SCOPE all or unit) runs with no -Dtest at all. There are no *IT classes; TEST_SCOPE=it selects Failsafe's
# default includes and therefore ends with "no test ran" (exit 2).
TEST_ARGS=()
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
  TEST_ARGS=(-Dtest="$PATTERN")
else
  LABEL=$TEST_SCOPE
  PATTERN=""
  if [ "$TEST_SCOPE" = "it" ]; then PATTERN='IT*,*IT,*ITCase'; TEST_ARGS=(-Dtest="$PATTERN"); fi
fi

# JVM options of the test JVM. The pom's Surefire <argLine> is "@{jacocoArgLine} --add-opens ... -Dnet.bytebuddy...":
# a plugin-configured argLine ignores -DargLine, and JaCoCo's prepare-agent (which fills jacocoArgLine) does not run
# with surefire:test. The harness options therefore go into jacocoArgLine; upstream's own options stay in place.
# log4j2.configurationFile replaces Log4j's DefaultConfiguration (upstream has no log4j2 configuration file).
JVM_OPTS="-XX:+IgnoreUnrecognizedVMOptions $RUNTIME_OPTS"
JVM_OPTS+=" -Dlog4j2.configurationFile=$LOGEXTRACT_HOME/log4j2-extract.xml"
JVM_OPTS+=" -Djunit.jupiter.extensions.autodetection.enabled=true"

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} log_level=$LOG_LEVEL root_level=$LOGEXTRACT_ROOT_LEVEL"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
rm -rf "$WORKSPACE/target/surefire-reports"

# One Maven invocation, one Surefire JVM (forkCount=1, reuseForks=true: upstream's defaults). The test JVM inherits
# OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above). Classes are compiled at image
# build time: only surefire:test runs.
log "test=${PATTERN:-<surefire default includes>}"
mvn "${MVN_ARGS[@]}" surefire:test \
  "${TEST_ARGS[@]}" \
  -Dmaven.test.failure.ignore=true \
  -DfailIfNoTests=false \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
  -DjacocoArgLine="$JVM_OPTS"
rc=$?
# Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$PATTERN;$rc"

if [ -d "$WORKSPACE/target/surefire-reports" ]; then
  mkdir -p "$OUTPUT_DIR/raw/surefire-reports"
  cp -r "$WORKSPACE/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
