#!/usr/bin/env bash
# Runs Apache Hadoop HDFS tests (module hadoop-hdfs-project/hadoop-hdfs) inside the container and writes their logs in
# the LogPath log-record standard 1.0.0 with the hadoop extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json,
# raw/). See projects/hadoop/USAGE.md and projects/hadoop/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both = hadoop-hdfs's Surefire includes
#                    (**/Test*.java), exactly as `mvn test`. it: hadoop-hdfs has no integration tests -> exit 2.
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the org.apache.hadoop loggers (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs, after Hadoop's own (-Xmx4096m -Xss4m ...) (default empty).
# Hadoop-specific variables:
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger (default INFO, as hadoop-hdfs's test log4j.properties).
#   MESSAGE_TEMPLATES     true (default): load the template agent so SLF4J calls keep message_template and
#                         message_arguments. false: no agent; every template is the rendered message.
#   FORK_TIMEOUT          Seconds after which Surefire kills a test JVM (default 900, as Hadoop's surefire.fork.timeout).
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
export RUNTIME_OPTS=${RUNTIME_OPTS:-}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export MESSAGE_TEMPLATES=${MESSAGE_TEMPLATES:-true}
export FORK_TIMEOUT=${FORK_TIMEOUT:-900}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
export LOGEXTRACT_PHASES=""

MODULE=hadoop-hdfs-project/hadoop-hdfs
export TEST_MODULES=$MODULE

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }

# Output layout of the standard: existing files are replaced.
if ! mkdir -p "$OUTPUT_DIR" 2>/dev/null || ! touch "$OUTPUT_DIR/.write-test" 2>/dev/null; then
  echo "[logextract] ERROR: OUTPUT_DIR $OUTPUT_DIR is not writable by uid $(id -u) (see USAGE.md, Troubleshooting)" >&2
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
LOGEXTRACT_ROOT_LEVEL=$(echo "$LOGEXTRACT_ROOT_LEVEL" | tr '[:lower:]' '[:upper:]')
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL '$LOG_LEVEL'"; finish 2 ;; esac
case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$FORK_TIMEOUT" in ''|*[!0-9]*) log "FORK_TIMEOUT must be a number of seconds"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac
case "$MESSAGE_TEMPLATES" in true|false) ;; *) log "MESSAGE_TEMPLATES must be true or false"; finish 2 ;; esac
case "$MAVEN_OFFLINE" in true|false) ;; *) log "MAVEN_OFFLINE must be true or false"; finish 2 ;; esac

# Surefire selection. Empty TEST_CLASSES = hadoop-hdfs's own includes / excludes (no -Dtest at all).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
elif [ "$TEST_SCOPE" = "it" ]; then
  log "TEST_SCOPE=it: hadoop-hdfs has no integration tests (Surefire runs **/Test*.java only)"
  finish 2
else
  LABEL=$TEST_SCOPE
  PATTERN=""
fi

# JVM options of the test JVMs. Hadoop fixes <argLine>${maven-surefire-plugin.argLine}</argLine> in
# hadoop-project/pom.xml, so -DargLine would be ignored. The harness overrides that property with its upstream value
# (recorded at image build time in upstream-argline.txt) followed by its own options.
UPSTREAM_ARGLINE=$(cat "$LOGEXTRACT_HOME/upstream-argline.txt")
JVM_OPTS="$UPSTREAM_ARGLINE"
[ "$MESSAGE_TEMPLATES" = "true" ] && JVM_OPTS+=" -javaagent:$LOGEXTRACT_HOME/logextract.jar"
JVM_OPTS+=" -Dlog4j.configuration=file:$LOGEXTRACT_HOME/log4j-extract.properties"
JVM_OPTS+=" -Dlogextract.root.level=$LOGEXTRACT_ROOT_LEVEL -Dlogextract.hadoop.level=$LOG_LEVEL"
JVM_OPTS+=" -Djunit.jupiter.extensions.autodetection.enabled=true"
[ -n "$RUNTIME_OPTS" ] && JVM_OPTS+=" $RUNTIME_OPTS"

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)
SEL_ARGS=()
[ -n "$PATTERN" ] && SEL_ARGS+=("-Dtest=$PATTERN")

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} log_level=$LOG_LEVEL templates=$MESSAGE_TEMPLATES"

cd "$WORKSPACE" || finish 3
# Leftovers of an earlier run in this container (none in a fresh one): stale reports would be copied into raw/.
rm -rf "$WORKSPACE/$MODULE/target/surefire-reports"

log "phase $LABEL: module=$MODULE test=${PATTERN:-<default includes>}"
# The test JVMs inherit OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
# surefire:test is invoked directly: classes are compiled at image build time, nothing is rebuilt. Hadoop's own
# Surefire settings stay: one JVM per test class (reuseForks=false), forkCount 1, its includes / excludes.
mvn "${MVN_ARGS[@]}" -pl "$MODULE" surefire:test \
  "${SEL_ARGS[@]}" \
  -Dmaven.test.failure.ignore=true \
  -DfailIfNoTests=false \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dsurefire.fork.timeout="$FORK_TIMEOUT" \
  -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
  -Dmaven-surefire-plugin.argLine="$JVM_OPTS"
rc=$?
# Maven ignores test failures here, so a non-zero code is a build / fork error (e.g. a fork killed by the timeout):
# exit code 3.
LOGEXTRACT_PHASES="$LABEL;$PATTERN;$rc"

if [ -d "$WORKSPACE/$MODULE/target/surefire-reports" ]; then
  mkdir -p "$OUTPUT_DIR/raw/surefire-reports"
  cp -r "$WORKSPACE/$MODULE/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/"
fi

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
