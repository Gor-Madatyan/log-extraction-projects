#!/usr/bin/env bash
set -uo pipefail

LOGEXTRACT_HOME=/opt/logextract
MODULE_DIR=/workspace/plugin-modernizer-core
export OUTPUT_DIR=${OUTPUT_DIR:-/output}
export RUN_ID=${RUN_ID:-$(cat /proc/sys/kernel/random/uuid)}
export RUN_LABEL=${RUN_LABEL:-}
export TEST_CLASSES=${TEST_CLASSES:-}
export TEST_SCOPE=${TEST_SCOPE:-all}
export LOG_LEVEL=${LOG_LEVEL:-DEBUG}
export CAPTURE_CONSOLE=${CAPTURE_CONSOLE:-true}
export MAX_STACK_DEPTH=${MAX_STACK_DEPTH:-0}
export RUNTIME_OPTS=${RUNTIME_OPTS:-}
export LOGEXTRACT_PHASES='' LOGEXTRACT_UNMATCHED=''
export LOGEXTRACT_EXCLUSIONS="$LOGEXTRACT_HOME/offline-exclusions.txt"

log() { echo "[logextract] $*"; }
now() { date -u +%Y-%m-%dT%H:%M:%S.%NZ; }
join_comma() { local IFS=,; printf '%s' "$*"; }

mkdir -p "$OUTPUT_DIR" || exit 3
OUTPUT_DIR=$(cd "$OUTPUT_DIR" && pwd -P) || exit 3
rm -rf "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" "$OUTPUT_DIR/run.json" "$OUTPUT_DIR/raw" || exit 3
mkdir -p "$OUTPUT_DIR/raw" || exit 3
: > "$OUTPUT_DIR/app-logs.jsonl" && : > "$OUTPUT_DIR/harness-logs.jsonl" || exit 3
exec > >(tee -a "$OUTPUT_DIR/raw/console.log") 2>&1
tee_pid=$!
export LOGEXTRACT_STARTED_AT
LOGEXTRACT_STARTED_AT=$(now)

finish() {
  export LOGEXTRACT_FINISHED_AT
  LOGEXTRACT_FINISHED_AT=$(now)
  LOGEXTRACT_FORCE_EXIT=${1:-} java -cp "$LOGEXTRACT_HOME/logextract.jar" logextract.RunManifest
  local rc=$? owner
  owner=$(stat -c %u:%g "$OUTPUT_DIR" 2>/dev/null)
  if [ "$(id -u)" = 0 ] && [ -n "$owner" ] && [ "$owner" != '0:0' ]; then
    chown -R "$owner" "$OUTPUT_DIR/app-logs.jsonl" "$OUTPUT_DIR/harness-logs.jsonl" \
      "$OUTPUT_DIR/run.json" "$OUTPUT_DIR/raw" 2>/dev/null || :
  fi
  exec 1>&- 2>&-
  wait "$tee_pid"
  exit "$rc"
}

LOG_LEVEL=${LOG_LEVEL^^}
case "$LOG_LEVEL" in TRACE|DEBUG|INFO|WARN|ERROR) ;; *) log "Unknown LOG_LEVEL: $LOG_LEVEL"; finish 2 ;; esac
case "$CAPTURE_CONSOLE" in true|false) ;; *) log 'CAPTURE_CONSOLE must be true or false'; finish 2 ;; esac
if ! [[ $MAX_STACK_DEPTH =~ ^[0-9]+$ ]] || [ "$MAX_STACK_DEPTH" -gt 2147483647 ] 2>/dev/null || [ ${#MAX_STACK_DEPTH} -gt 10 ]; then
  log 'MAX_STACK_DEPTH must be an integer from 0 to 2147483647'
  finish 2
fi
case "$TEST_SCOPE" in all|unit|it) ;; *) log "Unknown TEST_SCOPE: $TEST_SCOPE"; finish 2 ;; esac
if [ "$TEST_SCOPE" = it ] && [ -z "$TEST_CLASSES" ]; then
  log 'The core module has no integration-test execution'
  finish 2
fi

cd "$MODULE_DIR" || finish 3
rm -rf target/surefire-reports || finish 3
exclusions=$(sed -e '/^[[:space:]]*#/d' -e '/^[[:space:]]*$/d' "$LOGEXTRACT_EXCLUSIONS") || finish 3
mapfile -t excluded_tests <<< "$exclusions"
negative_filters=()
for excluded in "${excluded_tests[@]}"; do
  [ -z "$excluded" ] || negative_filters+=("!$excluded")
done

executions=(default-test settings-env settings-home-cache-dir settings-user-cache-dir)
declare -A selectors=()
if [ -n "$TEST_CLASSES" ]; then
  # Discovery runs in another process and loads no test lifecycle hooks or Settings state into Surefire.
  classpath="$LOGEXTRACT_HOME/logextract.jar:target/classes:target/test-classes:$(cat "$LOGEXTRACT_HOME/test-classpath.txt")"
  catalog=$(env -u OUTPUT_DIR java -cp "$classpath" logextract.SelectionCatalog "$PWD/target/test-classes") || finish 3
  available=$(grep -Fvx -f <(printf '%s\n' "${excluded_tests[@]}") <<< "$catalog")
  read -r -a requested <<< "$(printf '%s' "$TEST_CLASSES" | tr ',\t\n\r' '    ')"
  if [ ${#requested[@]} = 0 ]; then log 'Empty explicit test selection'; finish 2; fi
  unmatched=()
  for request in "${requested[@]}"; do
    class=${request%%#*}
    if ! [[ $request =~ ^[[:alnum:]_.$]+(#[[:alnum:]_$]+)?$ ]]; then
      unmatched+=("$request")
      continue
    fi
    class_name=$(awk -F'#' -v request="$request" -v class="$class" '
      { n = split($1, parts, /\./); if (($1 == class || parts[n] == class) && (request == class || request == class "#" $2)) print $1 }
    ' <<< "$available" | sort -u)
    if [ -z "$class_name" ] || [[ $class_name == *$'\n'* ]]; then
      unmatched+=("$request")
      continue
    fi
    case "$class_name" in
      io.jenkins.tools.pluginmodernizer.core.config.SettingsEnvTest) execution=settings-env ;;
      io.jenkins.tools.pluginmodernizer.core.config.SettingsHomeDirTest) execution=settings-home-cache-dir ;;
      io.jenkins.tools.pluginmodernizer.core.config.SettingsUserDirTest) execution=settings-user-cache-dir ;;
      *) execution=default-test ;;
    esac
    selectors[$execution]+="$class_name${request#"$class"},"
    if [ "$request" = "$class" ]; then
      selectors[$execution]+="$class_name\$*,"
    fi
  done
  if [ ${#unmatched[@]} -gt 0 ]; then
    LOGEXTRACT_UNMATCHED=$(join_comma "${unmatched[@]}")
    log "Unknown, ambiguous or excluded test selection: $LOGEXTRACT_UNMATCHED"
    finish 2
  fi
fi

JVM_OPTS="$RUNTIME_OPTS -Dfile.encoding=UTF-8 -Djunit.jupiter.execution.parallel.enabled=false"
JVM_OPTS+=" -Djunit.jupiter.extensions.autodetection.enabled=true"
JVM_OPTS+=" -Dlogback.configurationFile=$LOGEXTRACT_HOME/logback-extract.xml"
JVM_OPTS+=" -Djava.util.logging.config.file=$LOGEXTRACT_HOME/jul-logging.properties"
JVM_OPTS+=" -Djdk.attach.allowAttachSelf=true -XX:+EnableDynamicAgentLoading"

for execution in "${executions[@]}"; do
  test_args=()
  filter=${selectors[$execution]:-}
  if [ -n "$TEST_CLASSES" ]; then
    if [ -z "$filter" ]; then continue; fi
    filter=${filter%,}
    if [ ${#negative_filters[@]} -gt 0 ]; then filter+=",$(join_comma "${negative_filters[@]}")"; fi
    test_args=(-Dtest="$filter")
  elif [ "$execution" = default-test ]; then
    test_args=(-Dsurefire.excludesFile="$LOGEXTRACT_EXCLUSIONS")
  fi

  log "surefire execution=$execution selection=${selectors[$execution]:-<upstream includes>}"
  reports="$OUTPUT_DIR/raw/surefire-reports/$execution"
  mkdir -p "$reports" || finish 3
  LOGEXTRACT_EXECUTION="$execution" mvn -B -ntp -o "surefire:test@$execution" \
    "${test_args[@]}" -Dmaven.test.failure.ignore=true -DfailIfNoTests=true \
    -Dmaven.test.additionalClasspath="$LOGEXTRACT_HOME/logextract.jar" \
    -DargLine="$JVM_OPTS"
  rc=$?
  if [ -d target/surefire-reports ]; then
    cp -a target/surefire-reports/. "$reports"/ || finish 3
    rm -rf target/surefire-reports || finish 3
  fi
  LOGEXTRACT_PHASES+="$execution;plugin-modernizer-core;${selectors[$execution]:-};$rc|"
  if [ "$rc" -ne 0 ]; then break; fi
done
finish
