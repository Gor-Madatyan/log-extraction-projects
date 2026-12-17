#!/usr/bin/env bash
# Runs the tests of modules/swagger-core and modules/swagger-jaxrs2 inside the container, one Surefire JVM per module,
# one after the other, and writes their logs in the log-record standard 1.0.0 with the swagger-core extension 1.0.0
# (app-logs.jsonl, harness-logs.jsonl, run.json, raw/). See projects/swagger-core/USAGE.md and SCHEMA.md.
#
# Standard variables (log-record-standard/docs/harness-interface.md):
#   TEST_CLASSES     Tests to run, comma- or space-separated: simple or fully-qualified class names, Class#method,
#                    with Surefire's * and ? wildcards in the class part. Empty = whole suite within TEST_SCOPE.
#                    A name that matches no test class of the modules, or only excluded tests: exit 2.
#   TEST_SCOPE       With empty TEST_CLASSES: all (default) or unit, both = Surefire's default includes of each module,
#                    as `mvn test`; it = integration tests, which the harness does not run (exit 2).
#   OUTPUT_DIR       Output directory (default /output).
#   RUN_ID           run_id of every record (default: random UUID).  RUN_LABEL: run_label in run.json.
#   LOG_LEVEL        Level of the io.swagger loggers (default DEBUG).
#   CAPTURE_CONSOLE  Capture System.out / System.err lines (default true).
#   MAX_STACK_DEPTH  Frames kept per throwable, 0 = no limit (default 0).
#   RUNTIME_OPTS     Extra JVM options for the test JVMs (default empty).
# swagger-core-specific variables:
#   MAVEN_OFFLINE    true (default) runs Maven with -o; the image already holds every dependency.
#
# Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran,
# 3 harness error (output incomplete, run.json "complete": false).
set -uo pipefail

export LOGEXTRACT_HOME=${LOGEXTRACT_HOME:-/opt/logextract}
WORKSPACE=${WORKSPACE:-/workspace}
export OUTPUT_DIR=${OUTPUT_DIR:-/output}
export RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
export RUN_LABEL=${RUN_LABEL:-}
export TEST_CLASSES=${TEST_CLASSES:-}
export TEST_SCOPE=${TEST_SCOPE:-all}
export LOG_LEVEL=${LOG_LEVEL:-DEBUG}
export CAPTURE_CONSOLE=${CAPTURE_CONSOLE:-true}
export MAX_STACK_DEPTH=${MAX_STACK_DEPTH:-0}
export RUNTIME_OPTS=${RUNTIME_OPTS:-}
export MAVEN_OFFLINE=${MAVEN_OFFLINE:-true}
export GIT_COMMIT=${GIT_COMMIT:-}
export PROJECT_VERSION
PROJECT_VERSION=$(cat "$LOGEXTRACT_HOME/project-version.txt" 2>/dev/null || echo "")
export LOGEXTRACT_PHASES='' LOGEXTRACT_UNMATCHED=''
export LOGEXTRACT_EXCLUSIONS="$LOGEXTRACT_HOME/excluded-tests.txt"
# Modules in run order (directory name = artifactId = process.module) and the root level of each module's own
# logback-test.xml, which the harness configuration keeps.
MODULES=(swagger-core swagger-jaxrs2)
declare -A ROOT_LEVEL=([swagger-core]=ERROR [swagger-jaxrs2]=INFO)

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }
join_comma() { local IFS=,; printf '%s' "$*"; }

# Output layout of the standard: existing files are replaced.
if ! mkdir -p "$OUTPUT_DIR" 2>/dev/null || ! touch "$OUTPUT_DIR/.write-test" 2>/dev/null; then
  echo "[logextract] ERROR: OUTPUT_DIR $OUTPUT_DIR is not writable" >&2
  exit 3
fi
rm -f "$OUTPUT_DIR/.write-test"
OUTPUT_DIR=$(cd "$OUTPUT_DIR" && pwd -P) || exit 3
rm -rf "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" "$OUTPUT_DIR/raw" || exit 3
mkdir -p "$OUTPUT_DIR/raw" || exit 3
: > "$OUTPUT_DIR/app-logs.jsonl" && : > "$OUTPUT_DIR/harness-logs.jsonl" || exit 3
exec > >(tee -a "$OUTPUT_DIR/raw/console.log") 2>&1
TEE_PID=$!

export LOGEXTRACT_STARTED_AT
LOGEXTRACT_STARTED_AT=$(now)

# Writes run.json and exits with the harness exit code (forced when an argument is given).
finish() {
  export LOGEXTRACT_FINISHED_AT
  LOGEXTRACT_FINISHED_AT=$(now)
  LOGEXTRACT_FORCE_EXIT=${1:-} java -cp "$LOGEXTRACT_HOME/logextract.jar" logextract.RunManifest
  local rc=$? owner
  log "exit code $rc"
  # Files written as root in a bind-mounted directory: hand them to the directory's owner.
  owner=$(stat -c %u:%g "$OUTPUT_DIR" 2>/dev/null || echo "")
  if [ "$(id -u)" = 0 ] && [ -n "$owner" ] && [ "$owner" != '0:0' ]; then
    chown -R "$owner" "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" \
      "$OUTPUT_DIR/raw" 2>/dev/null || :
  fi
  exec 1>&- 2>&-
  wait "$TEE_PID" 2>/dev/null
  exit "$rc"
}

LOG_LEVEL=${LOG_LEVEL^^}
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL '$LOG_LEVEL'"; finish 2 ;; esac
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE '$TEST_SCOPE' (expected all|unit|it)"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log 'CAPTURE_CONSOLE must be true or false'; finish 2 ;; esac
case "$MAVEN_OFFLINE" in true|false) ;; *) log 'MAVEN_OFFLINE must be true or false'; finish 2 ;; esac
if ! [[ $MAX_STACK_DEPTH =~ ^[0-9]{1,9}$ ]]; then
  log 'MAX_STACK_DEPTH must be an integer from 0 to 999999999'
  finish 2
fi
if [ -z "$TEST_CLASSES" ] && [ "$TEST_SCOPE" = it ]; then
  log 'The modules in scope have no integration tests the harness runs (OpenApiResourceIT is excluded)'
  finish 2
fi

# Excluded tests, as Surefire patterns (path/Class.java[#method]) and as Class[#method] with a fully-qualified name.
mapfile -t EXCLUDED < <(sed -e '/^[[:space:]]*#/d' -e '/^[[:space:]]*$/d' "$LOGEXTRACT_EXCLUSIONS")
EXCLUDED_NAMES=()
for e in "${EXCLUDED[@]}"; do
  cls=${e%%#*}; cls=${cls%.java}; cls=${cls//\//.}
  [ "$e" = "${e%%#*}" ] && EXCLUDED_NAMES+=("$cls") || EXCLUDED_NAMES+=("$cls#${e#*#}")
done

# Explicit selection: each request is resolved against the test classes of each module (catalog written at image
# build: top-level classes of target/test-classes that use TestNG's @Test). A request runs in every module that has a
# matching class; Surefire gets fully-qualified names, so a simple name cannot pick up a class of another package
# twice. Excluded tests are never selected.
declare -A FILTER=()
if [ -n "$TEST_CLASSES" ]; then
  read -r -a REQUESTED <<< "$(printf '%s' "$TEST_CLASSES" | tr ',\t\n\r' '    ')"
  if [ ${#REQUESTED[@]} = 0 ]; then log 'Empty explicit test selection'; finish 2; fi
  unmatched=()
  # In single quotes: inside [[ =~ ]], bash would expand $* itself.
  class_re='^[[:alnum:]_.$*?]+$'
  method_re='^(#[[:alnum:]_$*?+]+)?$'
  for request in "${REQUESTED[@]}"; do
    cls=${request%%#*}
    method=''
    [ "$request" != "$cls" ] && method="#${request#*#}"
    if ! [[ $cls =~ $class_re ]] || ! [[ $method =~ $method_re ]]; then
      unmatched+=("$request"); continue
    fi
    found=false
    for module in "${MODULES[@]}"; do
      while IFS= read -r fqn; do
        [ -z "$fqn" ] && continue
        simple=${fqn##*.}
        # shellcheck disable=SC2053 # glob match on purpose (Surefire wildcards)
        if [[ $fqn == $cls ]] || [[ $simple == $cls ]]; then
          excluded=false
          for x in "${EXCLUDED_NAMES[@]}"; do
            [ "$x" = "$fqn" ] && excluded=true
            [ -n "$method" ] && [ "$x" = "$fqn$method" ] && excluded=true
          done
          $excluded && continue
          FILTER[$module]+="$fqn$method,"
          found=true
        fi
      done < "$LOGEXTRACT_HOME/test-catalog-$module.txt"
    done
    $found || unmatched+=("$request")
  done
  if [ ${#unmatched[@]} -gt 0 ]; then
    LOGEXTRACT_UNMATCHED=$(join_comma "${unmatched[@]}")
    log "Unknown or excluded test selection: $LOGEXTRACT_UNMATCHED"
    finish 2
  fi
fi

# JVM options of the test JVMs. swagger-core configures no argLine; the image rewrites swagger-jaxrs2's argLine to
# "--add-opens java.base/java.lang=ALL-UNNAMED ${argLine}" (Dockerfile), so -DargLine reaches both modules.
jvm_opts() {
  local opts="$RUNTIME_OPTS -Dfile.encoding=UTF-8"
  opts+=" -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml -DLOGEXTRACT_ROOT_LEVEL=${ROOT_LEVEL[$1]}"
  opts+=" -Djava.util.logging.config.file=$LOGEXTRACT_HOME/jul-logging.properties"
  printf '%s' "${opts# }"
}

MVN_ARGS=(-B -ntp)
[ "$MAVEN_OFFLINE" = true ] && MVN_ARGS+=(-o)

LABEL=$TEST_SCOPE
[ -n "$TEST_CLASSES" ] && LABEL=selected
log "run_id=$RUN_ID selection=${TEST_CLASSES:-<suite:$TEST_SCOPE>}"
cd "$WORKSPACE" || finish 3

for module in "${MODULES[@]}"; do
  test_args=()
  filter=''
  if [ -n "$TEST_CLASSES" ]; then
    filter=${FILTER[$module]:-}
    [ -z "$filter" ] && continue
    filter=${filter%,}
    for e in "${EXCLUDED_NAMES[@]}"; do
      # A selected class with an excluded method: run the class without it.
      [[ $e == *#* ]] && [[ ",$filter," == *",${e%%#*},"* ]] && filter+=",!$e"
    done
    test_args=(-Dtest="$filter")
  else
    # Surefire's default includes of the module, as `mvn test`, minus the excluded tests.
    test_args=(-Dsurefire.excludesFile="$LOGEXTRACT_EXCLUSIONS")
  fi
  # Stale Surefire reports would be copied into raw/ otherwise.
  rm -rf "modules/$module/target/surefire-reports"
  log "surefire: module=$module test=${filter:-<default includes>}"
  # The test JVM inherits OUTPUT_DIR, RUN_ID, LOG_LEVEL, CAPTURE_CONSOLE, MAX_STACK_DEPTH, LOGEXTRACT_HOME,
  # LOGEXTRACT_MODULE and LOGEXTRACT_TEST_FILTER (the -Dtest value, empty in suite mode: the listener reports the
  # disabled test methods the selection covers) from this environment. Classes are compiled at image build: only
  # surefire:test runs.
  LOGEXTRACT_MODULE=$module LOGEXTRACT_TEST_FILTER=$filter ./mvnw "${MVN_ARGS[@]}" -pl "modules/$module" surefire:test \
    "${test_args[@]}" \
    -Dmaven.test.failure.ignore=true \
    -DfailIfNoTests=false \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
    -DargLine="$(jvm_opts "$module")"
  rc=$?
  # Maven ignores test failures here, so a non-zero code is a build or fork error: run.json says incomplete (exit 3).
  LOGEXTRACT_PHASES+="$LABEL;$module;$filter;$rc|"
  if [ -d "modules/$module/target/surefire-reports" ]; then
    mkdir -p "$OUTPUT_DIR/raw/surefire-reports/$module"
    cp -r "modules/$module/target/surefire-reports/." "$OUTPUT_DIR/raw/surefire-reports/$module/"
  fi
  [ "$rc" -ne 0 ] && break
done

log "app-logs.jsonl: $(wc -l < "$OUTPUT_DIR/app-logs.jsonl") records, harness-logs.jsonl: $(wc -l < "$OUTPUT_DIR/harness-logs.jsonl") records"
finish
