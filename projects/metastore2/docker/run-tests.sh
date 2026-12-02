#!/usr/bin/env bash
# Runs MetaStore2's tests inside the container and writes their logs in the LogPath log-record standard 1.0.0 with the
# metastore2 extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/metastore2/USAGE.md and projects/metastore2/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Gradle test filter patterns (*). Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit (both = every test of `gradle test`; metastore2
#                    has no separate integration tests), it (no such tests: exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the edu.kit.datamanager loggers (default DEBUG; upstream's test configuration: TRACE).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVM (default empty; -Xmx... replaces upstream's maxHeapSize 8192m).
# metastore2-specific variables:
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger. Unset (default): as upstream, DEBUG until the first Spring Boot
#                         context starts, then OFF (logging.level.root in application-test.properties). Set: this level
#                         before and after (passed as -Dlogging.level.root as well).
#   PHASE_AGENT           true (default): JUnit 4 test_body / after_each boundaries from the logextract Java agent.
#                         false: no agent; each JUnit 4 test is recorded entirely in test_body.
#   GRADLE_OFFLINE        true (default) runs Gradle with --offline; the image already holds every dependency.
#
# Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran,
# 3 harness error (output incomplete, run.json "complete": false).
set -uo pipefail

LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
export LOGEXTRACT_HOME
export WORKSPACE=${WORKSPACE:-/metastore2}
export OUTPUT_DIR=${OUTPUT_DIR:-/output}
export RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
export RUN_LABEL=${RUN_LABEL:-}
export TEST_CLASSES=${TEST_CLASSES:-}
export TEST_SCOPE=${TEST_SCOPE:-all}
export LOG_LEVEL=${LOG_LEVEL:-DEBUG}
export CAPTURE_CONSOLE=${CAPTURE_CONSOLE:-true}
export MAX_STACK_DEPTH=${MAX_STACK_DEPTH:-0}
export RUNTIME_OPTS=${RUNTIME_OPTS:-}
export PHASE_AGENT=${PHASE_AGENT:-true}
export GRADLE_OFFLINE=${GRADLE_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export PROJECT_VERSION=${PROJECT_VERSION:-$(cat "$LOGEXTRACT_HOME/project-version.txt" 2>/dev/null)}
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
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
ROOT_LEVEL_SET=${LOGEXTRACT_ROOT_LEVEL:+true}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-DEBUG}
LOGEXTRACT_ROOT_LEVEL=$(echo "$LOGEXTRACT_ROOT_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR|OFF) ;; *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac
case "$PHASE_AGENT" in true|false) ;; *) log "PHASE_AGENT must be true or false"; finish 2 ;; esac
case "$GRADLE_OFFLINE" in true|false) ;; *) log "GRADLE_OFFLINE must be true or false"; finish 2 ;; esac

# Gradle test filter. Empty selection = the whole `gradle test` suite, exactly upstream's selection (no filter).
# metastore2 has no integration tests (no *IT class, no separate task): TEST_SCOPE=it selects nothing (exit 2).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  FILTER=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//' | tr '#' '.')
elif [ "$TEST_SCOPE" = "it" ]; then
  log "TEST_SCOPE=it: metastore2 has no integration tests"
  finish 2
else
  LABEL=$TEST_SCOPE
  FILTER=""
fi
export LOGEXTRACT_TESTS_FILTER=$FILTER

# JVM options of the test JVM, added to upstream's (Mockito agent, --add-opens, maxHeapSize 8192m). logging.config makes
# Spring Boot load the harness Logback file; the system property for edu.kit.datamanager wins over the
# logging.level.edu.kit.datamanager=TRACE of application-test.properties (SCHEMA.md, "Decisions").
JVM_OPTS="$RUNTIME_OPTS -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
JVM_OPTS+=" -Dlogging.config=$LOGEXTRACT_HOME/logback-extract.xml -Dlogging.level.edu.kit.datamanager=$LOG_LEVEL"
[ "$ROOT_LEVEL_SET" = "true" ] && JVM_OPTS+=" -Dlogging.level.root=$LOGEXTRACT_ROOT_LEVEL"
export LOGEXTRACT_JVM_OPTS=$JVM_OPTS

# Classes and resources are compiled at image build time: the compile tasks are excluded, only `test` runs.
# generateGitProperties needs .git (not in the image); jacocoTestReport (finalizedBy of test) is not needed.
GRADLE_ARGS=(--no-daemon --console=plain -I "$LOGEXTRACT_HOME/logextract.init.gradle"
  -x compileJava -x processResources -x classes -x compileTestJava -x processTestResources -x testClasses
  -x generateGitProperties -x bootBuildInfo -x jacocoTestReport)
[ "$GRADLE_OFFLINE" = "true" ] && GRADLE_ARGS+=(--offline)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} filter=${FILTER:-<none>} phase_agent=$PHASE_AGENT"

cd "$WORKSPACE" || finish 3
# Stale reports would be copied into raw/ otherwise. /tmp/metastore2 holds the schema / metadata files the tests
# store (application-test.properties); it is empty in a fresh container, as on a fresh CI runner.
rm -rf "$WORKSPACE/build/test-results/test" "$WORKSPACE/build/reports/tests/test"

# The test JVM inherits OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
./gradlew "${GRADLE_ARGS[@]}" test
rc=$?
# Test failures are ignored by the init script, so a non-zero code is a build / test-JVM error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$FILTER;$rc"

if [ -d "$WORKSPACE/build/test-results/test" ]; then
  mkdir -p "$OUTPUT_DIR/raw/test-results"
  cp -r "$WORKSPACE/build/test-results/test/." "$OUTPUT_DIR/raw/test-results/"
  rm -rf "$OUTPUT_DIR/raw/test-results/binary"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
