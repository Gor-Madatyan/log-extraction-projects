#!/bin/sh
# Container entrypoint: runs the tests named in TEST_CLASSES (or in the arguments), or all of them, with
# log capture. See log-extraction/README.md.
set -eu

WORKSPACE=/workspace
TARGET="$WORKSPACE/pf4j/target"

# PROJECT_VERSION recorded at build time, unless overridden at run time
if [ -z "${PROJECT_VERSION:-}" ] && [ -f "$WORKSPACE/build-info.env" ]; then
    . "$WORKSPACE/build-info.env"
    export PROJECT_VERSION
fi

# Surefire's order: test classes, main classes, dependencies
CLASSPATH="$TARGET/test-classes:$TARGET/classes:$WORKSPACE/lib/*"

# shellcheck disable=SC2086 # JAVA_OPTS is a list of options
exec java ${JAVA_OPTS:-} \
    -Dfile.encoding=UTF-8 \
    -Dpf4j.jar="$TARGET/pf4j.jar" \
    -Dlogcapture.app.paths="$TARGET/classes:$TARGET/pf4j.jar" \
    -Dlogcapture.test.paths="$TARGET/test-classes" \
    -cp "$CLASSPATH" \
    logpath.capture.junit.TestRunner "$@"
