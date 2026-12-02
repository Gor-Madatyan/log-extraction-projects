#!/usr/bin/env bash
# Runs OWASP dependency-check tests inside the container and writes their logs in the LogPath log-record standard
# 1.0.0 with the dependency-check extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/).
# See projects/dependency-check/USAGE.md and projects/dependency-check/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default; unit + integration tests), unit (Surefire's default
#                    includes, as `mvn test`), it (the *IT classes Failsafe runs in `mvn verify`).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the org.owasp.dependencycheck loggers (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default -Xmx1g).
# dependency-check-specific variables:
#   TEST_MODULES          Comma-separated module directories to run (default: utils,core,cli,ant,maven).
#   SLF4J_PROVIDER_FIX    true (default): the ant and maven test JVMs log through Logback like the other modules
#                         (see SCHEMA.md, "Decisions"). false: keep their classpath as it is; ant then routes SLF4J
#                         into its Ant-task logger and maven has no SLF4J backend, so their application logs are lost.
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger (default INFO, as in dependency-check's logback-test.xml).
#   MAVEN_OFFLINE         true (default) runs Maven with -o; the image already holds every dependency.
#   NVD_API_KEY           Passed to the tests as nvd.api.key when set (only some integration tests use it).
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
export SLF4J_PROVIDER_FIX=${SLF4J_PROVIDER_FIX:-true}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
export LOGEXTRACT_PHASES=""

# Modules with tests, in reactor order (archetype has none).
ALL_MODULES="utils,core,cli,ant,maven"
# Modules whose test classpath has no Logback (SLF4J_PROVIDER_FIX).
NO_LOGBACK_MODULES=" ant maven "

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
case "$SLF4J_PROVIDER_FIX" in true|false) ;; *) log "SLF4J_PROVIDER_FIX must be true or false"; finish 2 ;; esac

if [ -n "${TEST_MODULES:-}" ]; then
  MODULES=$(echo "$TEST_MODULES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//' -e 's#/,#,#g' -e 's#/$##')
  for m in ${MODULES//,/ }; do
    if [[ ",$ALL_MODULES," != *",$m,"* ]]; then log "Unknown module '$m' in TEST_MODULES (expected $ALL_MODULES)"; finish 2; fi
  done
else
  MODULES=$ALL_MODULES
fi
export TEST_MODULES=$MODULES

# Surefire -Dtest value. dependency-check runs unit tests with Surefire's default includes (`mvn test`) and the *IT
# classes with Failsafe (`mvn verify`, default Failsafe includes, *MySqlIT excluded: it needs a MySQL server).
UNIT_PATTERN='Test*,*Test,*Tests,*TestCase'
IT_PATTERN='IT*,*IT,*ITCase,!*MySqlIT'
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
else
  LABEL=$TEST_SCOPE
  case "$TEST_SCOPE" in
    all)  PATTERN="$UNIT_PATTERN,$IT_PATTERN" ;;
    unit) PATTERN="$UNIT_PATTERN" ;;
    it)   PATTERN="$IT_PATTERN" ;;
  esac
fi

# JVM options of the test JVMs. The modules' <argLine> is fixed in the root pom
# (@{surefireArgLine} -javaagent:<mockito> ${runtime.extra.jvm.args} -Dfile.encoding=UTF-8), so -DargLine would be
# ignored; the harness options go through runtime.extra.jvm.args, keeping its default value in front.
JVM_OPTS="--enable-native-access=ALL-UNNAMED -XX:+IgnoreUnrecognizedVMOptions $RUNTIME_OPTS"
JVM_OPTS+=" -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
JVM_OPTS+=" -Djunit.jupiter.extensions.autodetection.enabled=true"
[ -n "${NVD_API_KEY:-}" ] && JVM_OPTS+=" -Dnvd.api.key=$NVD_API_KEY"

# -fae: a Maven / fork error in one module does not skip the following modules (the run still ends with exit 3).
MVN_ARGS=(-B -ntp -fae)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} modules=$MODULES slf4j_provider_fix=$SLF4J_PROVIDER_FIX"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
for m in ${MODULES//,/ }; do rm -rf "$WORKSPACE/$m/target/surefire-reports"; done

# run_phase <label> <modules> <jvmOpts> <additionalClasspath>
run_phase() {
  local label=$1 modules=$2 jvmopts=$3 cp=$4
  [ -z "$modules" ] && return 0
  log "phase $label: modules=$modules test=$PATTERN"
  # The test JVMs inherit OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
  # Classes are compiled at image build time: only dependency:properties (which resolves the Mockito agent path used
  # in <argLine>) and surefire:test run, nothing is rebuilt.
  mvn "${MVN_ARGS[@]}" -pl "$modules" dependency:properties surefire:test \
    -Dtest="$PATTERN" \
    -Dmaven.test.failure.ignore=true \
    -DfailIfNoTests=false \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.additionalClasspath="$cp" \
    -Druntime.extra.jvm.args="$jvmopts"
  local rc=$?
  # Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
  LOGEXTRACT_PHASES+="${LOGEXTRACT_PHASES:+|}$label;$PATTERN;$rc"
}

# One Maven invocation for the modules that have Logback on their test classpath, one for those that get it from the
# harness (SLF4J_PROVIDER_FIX). Modules keep their reactor order inside each invocation.
STD_LIST=""; FIX_LIST=""
for m in ${MODULES//,/ }; do
  if [ "$SLF4J_PROVIDER_FIX" = "true" ] && [[ "$NO_LOGBACK_MODULES" == *" $m "* ]]; then FIX_LIST+="${FIX_LIST:+,}$m"
  else STD_LIST+="${STD_LIST:+,}$m"; fi
done

run_phase "$LABEL" "$STD_LIST" "$JVM_OPTS" "$LOGEXTRACT_HOME/logextract.jar"
LIB=$LOGEXTRACT_HOME/lib
run_phase "$LABEL-logback" "$FIX_LIST" \
  "$JVM_OPTS -Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider" \
  "$LOGEXTRACT_HOME/logextract.jar,$LIB/logback-classic-1.5.34.jar,$LIB/logback-core-1.5.34.jar"

for m in ${MODULES//,/ }; do
  if [ -d "$WORKSPACE/$m/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$m"
    cp -r "$WORKSPACE/$m/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$m/"
  fi
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
