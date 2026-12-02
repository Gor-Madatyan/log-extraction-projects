#!/usr/bin/env bash
# Runs ai-git-bot tests inside the container and writes their logs in the LogPath log-record standard 1.0.0
# with the ai-git-bot extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/ai-git-bot/USAGE.md and SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default), unit, it. See USAGE.md for the split.
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the org.remus.giteabot loggers (default DEBUG, as in application.properties).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVM (default -Xmx1g).
# ai-git-bot-specific variables:
#   LOGEXTRACT_ROOT_LEVEL  Level of the root logger (default INFO, Spring Boot's default).
#   MAVEN_OFFLINE          true (default) runs Maven with -o; the image already holds every dependency.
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
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_PHASES=""

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }

# Output layout of the standard: existing files are replaced.
if ! mkdir -p "$OUTPUT_DIR" 2>/dev/null || ! touch "$OUTPUT_DIR/.write-test" 2>/dev/null; then
  echo "[logextract] ERROR: OUTPUT_DIR $OUTPUT_DIR is not writable by uid $(id -u). Run with --user \$(id -u):\$(id -g)" \
       "or make the mounted directory writable." >&2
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
  exec 1>&- 2>&-
  wait "$TEE_PID" 2>/dev/null
  exit $rc
}

LOG_LEVEL=$(echo "$LOG_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL '$LOG_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac

# Selection. ai-git-bot has no Failsafe configuration: `mvn verify` runs Surefire's default includes
# (Test*, *Test, *Tests, *TestCase). Two *IT classes exist but only run when named.
#   all   Surefire default includes + *IT
#   unit  Surefire default includes without *IntegrationTest / *EndToEndTest
#   it    *IT, *IntegrationTest, *EndToEndTest
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
else
  LABEL=$TEST_SCOPE
  case "$TEST_SCOPE" in
    all)  PATTERN='Test*,*Test,*Tests,*TestCase,*IT' ;;
    unit) PATTERN='Test*,*Test,*Tests,*TestCase,!*IntegrationTest,!*EndToEndTest' ;;
    it)   PATTERN='*IT,*IntegrationTest,*EndToEndTest' ;;
  esac
fi

ARGLINE="$RUNTIME_OPTS -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Dlogging.config=$LOGEXTRACT_HOME/logback-extract.xml"
ARGLINE+=" -Dlogging.level.org.remus.giteabot=$LOG_LEVEL"
ARGLINE+=" -Djunit.jupiter.extensions.autodetection.enabled=true"

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

# Stale Surefire reports would be copied into raw/ otherwise.
rm -rf "$WORKSPACE/target/surefire-reports"

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} test=$PATTERN"

cd "$WORKSPACE" || finish 3
# The test JVM inherits OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
# surefire:test is invoked directly: classes are compiled at image build time, nothing is rebuilt.
mvn "${MVN_ARGS[@]}" surefire:test \
  -Dtest="$PATTERN" \
  -Dmaven.test.failure.ignore=true \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
  -DargLine="$ARGLINE"
rc=$?
# Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$PATTERN;$rc"

if [ -d "$WORKSPACE/target/surefire-reports" ]; then
  cp -r "$WORKSPACE/target/surefire-reports" "$OUTPUT_DIR/raw/surefire-reports"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
