#!/bin/sh
# Container entrypoint: runs the tests named in TEST_CLASSES (or in the arguments), or the whole suite within
# TEST_SCOPE, with log capture. See projects/pf4j/README.md.
set -eu

WORKSPACE=/workspace
TARGET="$WORKSPACE/pf4j/target"
LIB="$WORKSPACE/lib"

# PROJECT_VERSION recorded at build time, unless overridden at run time
if [ -z "${PROJECT_VERSION:-}" ] && [ -f "$WORKSPACE/build-info.env" ]; then
    . "$WORKSPACE/build-info.env"
    export PROJECT_VERSION
fi

# Surefire's order: test classes, main classes, dependencies
CLASSPATH="$TARGET/test-classes:$TARGET/classes:$LIB/app/*:$LIB/test/*:$LIB/harness/*"

# shellcheck disable=SC2086 # RUNTIME_OPTS is a list of options
exec java ${RUNTIME_OPTS:-} \
    -Dfile.encoding=UTF-8 \
    -Dpf4j.jar="$TARGET/pf4j.jar" \
    -Dlogcapture.app.paths="$TARGET/classes:$TARGET/pf4j.jar" \
    -Dlogcapture.test.paths="$TARGET/test-classes" \
    -Dlogcapture.app.library.paths="$LIB/app" \
    -Dlogcapture.test.library.paths="$LIB/test" \
    -cp "$CLASSPATH" \
    logextract.capture.junit.TestRunner "$@"
