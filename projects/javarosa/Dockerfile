# syntax=docker/dockerfile:1
#
# JavaRosa test-log extraction image (LogPath log-record standard 1.0.0, extension javarosa/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t javarosa-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=ScenarioTest javarosa-test-logs
# See log-extraction/USAGE.md.
#
# JDK 17: javarosa's Gradle toolchain (languageVersion 17) and its CI (setup-java 17).

# ---------------------------------------------------------------- extractor jar
FROM maven:3.9.11-eclipse-temurin-17 AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM eclipse-temurin:17-jdk-jammy
SHELL ["/bin/bash", "-o", "pipefail", "-c"]

# git: build.gradle runs `git describe` / `git rev-parse` to compute the version (without a repository it falls back
# to "-SNAPSHOT"; without the git binary the build fails).
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git \
 && rm -rf /var/lib/apt/lists/*

ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Xmx1g"
# The directory name is the Gradle root project name (javarosa has no settings.gradle).
WORKDIR /javarosa

# Sources. log-extraction/ is left out so that harness changes do not invalidate this (slow) layer. Main and test
# classes are compiled once, with every dependency (and the Gradle distribution) downloaded here.
COPY --exclude=log-extraction . .
RUN ./gradlew --no-daemon --console=plain testClasses

# Origin rules (SCHEMA.md, "Which file a record goes to"): classpaths recorded into /opt/logextract.
COPY log-extraction/docker/classpaths.init.gradle /opt/logextract/
RUN ./gradlew --no-daemon --console=plain -q -I /opt/logextract/classpaths.init.gradle logextractClasspaths \
 && test -s /opt/logextract/app-classpath.txt && grep -qx javarosa /opt/logextract/app-modules.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/logextract.init.gradle \
     log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online), so that the JUnit Vintage engine and Platform launcher the harness adds are in Gradle's cache
# (containers then run Gradle offline). Small classes covering plain, parameterised and set-up / tear-down tests; every
# test must pass (exit 0). Its output and the test reports are removed.
RUN GRADLE_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=DateUtilsParseDateTests,ReadOnlyCalculateTest,IntegerDataTests \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl -o -s /tmp/warmup/harness-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup build/test-results build/reports build/tmp/test

# Commit of the system under test, recorded in run.json (git_commit, project_version). .git is not in the context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
