#!/usr/bin/env bash
# Runs Sweden Connect SignService tests inside the container and writes their logs in the LogPath log-record standard
# 1.0.0 with the signservice extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/signservice/USAGE.md and projects/signservice/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both exactly Surefire's default includes as in
#                    `mvn verify` (signservice has only unit tests); it (*IT classes: there are none, so exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the se.swedenconnect.signservice loggers (default DEBUG; upstream's test configuration
#                    uses TRACE).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default -Xmx1g).
# signservice-specific variables:
#   TEST_MODULES          Comma-separated module directories to run (default: all seven modules in scope,
#                         core,authn/saml,protocol/dss-ext11,signhandler,keycert/base,keycert/simple,engine).
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger. Default: each module's own root level from its
#                         simplelogger.properties (INFO; DEBUG in keycert/base and keycert/simple).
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
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
export LOGEXTRACT_LOGBACK_VERSION=${LOGEXTRACT_LOGBACK_VERSION:-1.5.18}
export LOGEXTRACT_PHASES=""
# Only exported when set: the Logback configuration then falls back on the module's simplelogger.properties.
[ -n "${LOGEXTRACT_ROOT_LEVEL:-}" ] && export LOGEXTRACT_ROOT_LEVEL

# The modules in scope (MODULES.md: selected + optional), in reactor order.
ALL_MODULES="core,authn/saml,protocol/dss-ext11,signhandler,keycert/base,keycert/simple,engine"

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
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$MAX_STACK_DEPTH" in ''|*[!0-9]*) log "MAX_STACK_DEPTH must be a number >= 0"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log "CAPTURE_CONSOLE must be true or false"; finish 2 ;; esac
if [ -n "${LOGEXTRACT_ROOT_LEVEL:-}" ]; then
  LOGEXTRACT_ROOT_LEVEL=$(echo "$LOGEXTRACT_ROOT_LEVEL" | tr '[:lower:]' '[:upper:]')
  case "$LOGEXTRACT_ROOT_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR|OFF) ;;
    *) log "Unknown LOGEXTRACT_ROOT_LEVEL '$LOGEXTRACT_ROOT_LEVEL'"; finish 2 ;; esac
fi

if [ -n "${TEST_MODULES:-}" ]; then
  MODULES=$(echo "$TEST_MODULES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//' -e 's#/,#,#g' -e 's#/$##')
  for m in ${MODULES//,/ }; do
    if [[ ",$ALL_MODULES," != *",$m,"* ]]; then log "Unknown module '$m' in TEST_MODULES (expected $ALL_MODULES)"; finish 2; fi
  done
else
  MODULES=$ALL_MODULES
fi
export TEST_MODULES=$MODULES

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

# JVM options of the test JVMs. No module sets <argLine> and JaCoCo's prepare-agent does not run with surefire:test,
# so -DargLine is the whole argLine. slf4j.provider makes SLF4J pick Logback without classpath scanning; slf4j-simple is
# also removed from the test classpath (maven.test.dependency.excludes) so it cannot win (lesson L4).
JVM_OPTS="-XX:+IgnoreUnrecognizedVMOptions $RUNTIME_OPTS"
JVM_OPTS+=" -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
JVM_OPTS+=" -Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider"
JVM_OPTS+=" -Djunit.jupiter.extensions.autodetection.enabled=true"
# SLF4J would announce the explicitly chosen provider on stderr ("SLF4J(I): Attempting to load provider..."), a line
# upstream does not print; its warnings and errors are kept.
JVM_OPTS+=" -Dslf4j.internal.verbosity=WARN"
LIB=$LOGEXTRACT_HOME/lib
CP="$LOGEXTRACT_HOME/logextract.jar,$LIB/logback-classic-$LOGEXTRACT_LOGBACK_VERSION.jar,$LIB/logback-core-$LOGEXTRACT_LOGBACK_VERSION.jar"

# -fae: a Maven / fork error in one module does not skip the following modules (the run still ends with exit 3).
MVN_ARGS=(-B -ntp -fae)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} modules=$MODULES log_level=$LOG_LEVEL root_level=${LOGEXTRACT_ROOT_LEVEL:-<module default>}"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
for m in ${MODULES//,/ }; do rm -rf "$WORKSPACE/$m/target/surefire-reports"; done

# One Maven invocation; Surefire runs one JVM per module (forkCount=1, reuseForks=true: upstream's defaults), one
# module after another in reactor order. The test JVMs inherit OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and
# MAX_STACK_DEPTH (exported above). Classes are compiled at image build time: only surefire:test runs.
log "modules=$MODULES test=${PATTERN:-<surefire default includes>}"
mvn "${MVN_ARGS[@]}" -pl "$MODULES" surefire:test \
  "${TEST_ARGS[@]}" \
  -Dmaven.test.failure.ignore=true \
  -DfailIfNoTests=false \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dmaven.test.dependency.excludes=org.slf4j:slf4j-simple \
  -Dmaven.test.additionalClasspath="$CP" \
  -DargLine="$JVM_OPTS"
rc=$?
# Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
LOGEXTRACT_PHASES="$LABEL;$PATTERN;$rc"

for m in ${MODULES//,/ }; do
  if [ -d "$WORKSPACE/$m/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$m"
    cp -r "$WORKSPACE/$m/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$m/"
  fi
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
