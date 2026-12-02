#!/usr/bin/env bash
# Runs the tests of dm.ai's dmtools-core module inside the container and writes their logs in the LogPath log-record
# standard 1.0.0 with the dm-ai extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/dm-ai/USAGE.md and projects/dm-ai/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Gradle test filter patterns (*). Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit (both = every test of `gradle :dmtools-core:test`,
#                    upstream's CI command); it: the integrationTest source set needs live services and credentials and
#                    is not run by the harness (exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the com.github.istin loggers (default DEBUG, as upstream's log4j2.xml).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVM (default empty; added after upstream's -Xmx1536m, so -Xmx wins).
# dm.ai-specific variables:
#   LOGEXTRACT_ROOT_LEVEL Level of the Log4j 2 root logger (libraries; default DEBUG, as upstream's log4j2.xml).
#   LOGEXTRACT_PRESERVE_LOG_LEVELS
#                         false (default): as upstream; the first McpCliHandler a test creates sets every Log4j 2 level
#                         to OFF for the rest of the JVM (McpCliHandler#configureCLILogging). true: the harness Log4j 2
#                         file is passed under a path containing "debug" (debug-mode/log4j2-extract.xml), which
#                         configureCLILogging treats like the CLI's --debug flag: levels stay as configured.
#   PHASE_AGENT           true (default): JUnit 4 test_body / after_each boundaries from the logextract Java agent.
#                         false: no agent; each JUnit 4 test is recorded entirely in test_body.
#   GRADLE_OFFLINE        true (default) runs Gradle with --offline; the image already holds every dependency.
#
# Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran,
# 3 harness error (output incomplete, run.json "complete": false).
set -uo pipefail

LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
export LOGEXTRACT_HOME
export WORKSPACE=${WORKSPACE:-/dm.ai}
export MODULE_DIR=$WORKSPACE/dmtools-core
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
export LOGEXTRACT_PRESERVE_LOG_LEVELS=${LOGEXTRACT_PRESERVE_LOG_LEVELS:-false}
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
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-DEBUG}
LOGEXTRACT_ROOT_LEVEL=$(echo "$LOGEXTRACT_ROOT_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR|OFF) ;; *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac
case "$LOGEXTRACT_PRESERVE_LOG_LEVELS" in true|false) ;; *) log "LOGEXTRACT_PRESERVE_LOG_LEVELS must be true or false"; finish 2 ;; esac
case "$PHASE_AGENT" in true|false) ;; *) log "PHASE_AGENT must be true or false"; finish 2 ;; esac
case "$GRADLE_OFFLINE" in true|false) ;; *) log "GRADLE_OFFLINE must be true or false"; finish 2 ;; esac

# Gradle test filter. Empty selection = the whole `:dmtools-core:test` suite, exactly upstream's selection (no filter;
# build.gradle's own exclusion of *CliJarSmokeTest stays).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  FILTER=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//' | tr '#' '.')
elif [ "$TEST_SCOPE" = "it" ]; then
  log "TEST_SCOPE=it: dmtools-core's integrationTest source set needs live services and credentials; not run"
  finish 2
else
  LABEL=$TEST_SCOPE
  FILTER=""
fi
export LOGEXTRACT_TESTS_FILTER=$FILTER

# JVM options of the test JVM, added after upstream's (-Djava.awt.headless=true -Dnet.bytebuddy.experimental=true
# -Xmx1536m). The harness Log4j 2 file replaces dmtools-core's log4j2.xml (SCHEMA.md, "Decisions"). The debug-mode
# copy is the same file; only its path differs (see LOGEXTRACT_PRESERVE_LOG_LEVELS).
LOG4J2_FILE=$LOGEXTRACT_HOME/log4j2-extract.xml
[ "$LOGEXTRACT_PRESERVE_LOG_LEVELS" = "true" ] && LOG4J2_FILE=$LOGEXTRACT_HOME/debug-mode/log4j2-extract.xml
export LOGEXTRACT_JVM_OPTS="-Dlog4j2.configurationFile=$LOG4J2_FILE $RUNTIME_OPTS"

# Classes and resources are compiled at image build time: the compile tasks are excluded, only `test` runs.
# jacocoTestReport (finalizedBy of test) is not needed.
GRADLE_ARGS=(--no-daemon --console=plain -I "$LOGEXTRACT_HOME/logextract.init.gradle"
  -x compileJava -x processResources -x classes -x compileTestJava -x processTestResources -x testClasses
  -x jacocoTestReport)
[ "$GRADLE_OFFLINE" = "true" ] && GRADLE_ARGS+=(--offline)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} filter=${FILTER:-<none>} phase_agent=$PHASE_AGENT preserve_log_levels=$LOGEXTRACT_PRESERVE_LOG_LEVELS"

cd "$WORKSPACE" || finish 3
# Stale reports would be copied into raw/ otherwise.
rm -rf "$MODULE_DIR/build/test-results/test" "$MODULE_DIR/build/reports/tests/test"

# The test JVM inherits OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
./gradlew "${GRADLE_ARGS[@]}" :dmtools-core:test
rc=$?
# Test failures are ignored by the init script, so a non-zero code is a build / test-JVM error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$FILTER;$rc"

if [ -d "$MODULE_DIR/build/test-results/test" ]; then
  mkdir -p "$OUTPUT_DIR/raw/test-results"
  cp -r "$MODULE_DIR/build/test-results/test/." "$OUTPUT_DIR/raw/test-results/"
  rm -rf "$OUTPUT_DIR/raw/test-results/binary"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
