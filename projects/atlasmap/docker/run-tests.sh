#!/usr/bin/env bash
# Runs AtlasMap tests inside the container and writes their logs in the LogPath log-record standard 1.0.0 with the
# atlasmap extension 1.0.0 (app-logs.jsonl, harness-logs.jsonl, run.json, raw/). See projects/atlasmap/USAGE.md and
# projects/atlasmap/SCHEMA.md.
#
# Standard variables (LogPath README, section 11):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    Surefire -Dtest patterns. Empty = whole suite within TEST_SCOPE. Unknown class names: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default), unit (every module but lib/itests/*), it (lib/itests/*).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the io.atlasmap loggers (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default -Xmx1g).
# AtlasMap-specific variables:
#   TEST_MODULES          Comma-separated module directories to run (default: every module whose tests run).
#   SLF4J_BINDING_FIX     true (default): give the test JVMs a working SLF4J binding (see SCHEMA.md, "Decisions").
#                         false: keep AtlasMap's test classpath as it is; SLF4J then discards every log statement.
#   LOGEXTRACT_ROOT_LEVEL Level of the root logger (default INFO, as in AtlasMap's test logging configurations).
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
export SLF4J_BINDING_FIX=${SLF4J_BINDING_FIX:-true}
export LOGEXTRACT_ROOT_LEVEL=${LOGEXTRACT_ROOT_LEVEL:-INFO}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export LOGEXTRACT_APP_CLASSPATH_FILE=${LOGEXTRACT_APP_CLASSPATH_FILE:-$LOGEXTRACT_HOME/app-classpath.txt}
export LOGEXTRACT_PHASES=""

# Modules whose tests run, in reactor order. Left out because their tests never run in AtlasMap's own build either
# (no JUnit engine on their test classpath, so Surefire falls back to its JUnit 3 provider and finds no test):
# lib/expression, lib/modules/csv/core, lib/modules/java/core-test, and the examples/* modules.
ALL_MODULES="lib/model,lib/core,lib/service,\
lib/modules/java/model,lib/modules/java/core,lib/modules/java/module,lib/modules/java/service,\
lib/modules/json/model,lib/modules/json/core,lib/modules/json/module,lib/modules/json/service,\
lib/modules/xml/model,lib/modules/xml/core,lib/modules/xml/module,lib/modules/xml/service,\
lib/modules/csv/module,lib/modules/csv/service,\
lib/modules/dfdl/module,lib/modules/dfdl/service,\
lib/itests/core,lib/itests/reference-mappings,lib/itests/validation-mappings,\
atlasmap-maven-plugin/tests,camel,kafka-smt,standalone,mock-embedded"
# Spring Boot modules log through Logback; every other module through Log4j 2.
LOGBACK_MODULES=" standalone mock-embedded "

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
case "$SLF4J_BINDING_FIX" in true|false) ;; *) log "SLF4J_BINDING_FIX must be true or false"; finish 2 ;; esac

# Module selection: TEST_MODULES, else every module (TEST_CLASSES given) or the modules of TEST_SCOPE.
if [ -n "${TEST_MODULES:-}" ]; then
  MODULES=$(echo "$TEST_MODULES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//' -e 's#/,#,#g' -e 's#/$##')
  for m in ${MODULES//,/ }; do
    if [ ! -f "$WORKSPACE/$m/pom.xml" ]; then log "Unknown module '$m' in TEST_MODULES"; finish 2; fi
  done
elif [ -n "$TEST_CLASSES" ] || [ "$TEST_SCOPE" = "all" ]; then
  MODULES=$ALL_MODULES
elif [ "$TEST_SCOPE" = "it" ]; then
  MODULES=$(echo "$ALL_MODULES" | tr ',' '\n' | grep '^lib/itests/' | paste -sd, -)
else
  MODULES=$(echo "$ALL_MODULES" | tr ',' '\n' | grep -v '^lib/itests/' | paste -sd, -)
fi
export TEST_MODULES=$MODULES

# Surefire -Dtest value: the selection, or AtlasMap's default includes (no pom defines others).
if [ -n "$TEST_CLASSES" ]; then
  LABEL=selected
  PATTERN=$(echo "$TEST_CLASSES" | tr -s ', \t\n' ',' | sed -e 's/^,//' -e 's/,$//')
else
  LABEL=$TEST_SCOPE
  PATTERN=""
fi

# Split the modules by logging backend: one Maven invocation per backend, Log4j 2 modules first.
LOG4J2_LIST=""; LOGBACK_LIST=""
for m in ${MODULES//,/ }; do
  if [[ "$LOGBACK_MODULES" == *" $m "* ]]; then LOGBACK_LIST+="${LOGBACK_LIST:+,}$m"
  else LOG4J2_LIST+="${LOG4J2_LIST:+,}$m"; fi
done

LIB=$LOGEXTRACT_HOME/lib
COMMON_ARGLINE="$RUNTIME_OPTS -Djunit.jupiter.extensions.autodetection.enabled=true"

# -fae: a Maven / fork error in one module does not skip the following modules (the run still ends with exit 3).
MVN_ARGS=(-B -ntp -fae)
[ "$MAVEN_OFFLINE" = "true" ] && MVN_ARGS+=(-o)

log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>} slf4j_binding_fix=$SLF4J_BINDING_FIX"
log "modules: log4j2=[${LOG4J2_LIST}] logback=[${LOGBACK_LIST}]"

cd "$WORKSPACE" || finish 3
# Stale Surefire reports would be copied into raw/ otherwise.
for m in ${MODULES//,/ }; do rm -rf "$WORKSPACE/$m/target/surefire-reports"; done

# run_phase <label> <modules> <argLine> <additionalClasspath> <classpathDependencyExcludes>
run_phase() {
  local label=$1 modules=$2 argline=$3 cp=$4 excludes=$5
  [ -z "$modules" ] && return 0
  local args=()
  [ -n "$PATTERN" ] && args+=("-Dtest=$PATTERN")
  [ -n "$excludes" ] && args+=("-Dmaven.test.dependency.excludes=$excludes")
  log "phase $label: modules=$modules test=${PATTERN:-<default includes>}"
  # The test JVMs inherit OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE and MAX_STACK_DEPTH (exported above).
  # surefire:test is invoked directly: classes are compiled at image build time, nothing is rebuilt.
  mvn "${MVN_ARGS[@]}" -pl "$modules" surefire:test \
    -Dmaven.test.failure.ignore=true \
    -DfailIfNoTests=false \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.additionalClasspath="$cp" \
    -DargLine="$argline" \
    "${args[@]}"
  local rc=$?
  # Maven ignores test failures here, so a non-zero code is a build / fork error: exit code 3.
  LOGEXTRACT_PHASES+="${LOGEXTRACT_PHASES:+|}$label;$PATTERN;$rc"
}

# Log4j 2 modules. Their test classpath pairs slf4j-api 2.0.6 with log4j-slf4j-impl (an SLF4J 1.x binding that
# SLF4J 2 ignores); the fix swaps in log4j-slf4j2-impl of the same Log4j version, and adds Log4j itself to modules
# that have no logging backend at all.
L4J_CP="$LOGEXTRACT_HOME/logextract.jar"
L4J_EXCLUDES=""
if [ "$SLF4J_BINDING_FIX" = "true" ]; then
  L4J_CP+=",$LIB/log4j-api-2.19.0.jar,$LIB/log4j-core-2.19.0.jar,$LIB/log4j-slf4j2-impl-2.19.0.jar"
  L4J_EXCLUDES="org.apache.logging.log4j:log4j-slf4j-impl"
fi
run_phase "$LABEL-log4j2" "$LOG4J2_LIST" \
  "$COMMON_ARGLINE -Dlog4j2.configurationFile=$LOGEXTRACT_HOME/log4j2-extract.xml" "$L4J_CP" "$L4J_EXCLUDES"

# Logback (Spring Boot 2.7) modules. Logback 1.2 is an SLF4J 1.x binding; the fix puts back the slf4j-api version
# Spring Boot 2.7 is built for (1.7.36) in place of the 2.0.6 that AtlasMap's dependency management imposes.
LB_CP="$LOGEXTRACT_HOME/logextract.jar"
LB_EXCLUDES=""
if [ "$SLF4J_BINDING_FIX" = "true" ]; then
  LB_CP+=",$LIB/slf4j-api-1.7.36.jar,$LIB/jul-to-slf4j-1.7.36.jar"
  LB_EXCLUDES="org.slf4j:slf4j-api,org.slf4j:jul-to-slf4j"
fi
run_phase "$LABEL-logback" "$LOGBACK_LIST" \
  "$COMMON_ARGLINE -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml -Dlogging.config=$LOGEXTRACT_HOME/logback-extract.xml" \
  "$LB_CP" "$LB_EXCLUDES"

for m in ${MODULES//,/ }; do
  if [ -d "$WORKSPACE/$m/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$m"
    cp -r "$WORKSPACE/$m/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$m/"
  fi
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
