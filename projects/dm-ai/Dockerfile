# syntax=docker/dockerfile:1
#
# dm.ai (dmtools-core) test-log extraction image (LogPath log-record standard 1.0.0, extension dm-ai/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t dm-ai-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole dmtools-core suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=JSONUtilsTest dm-ai-test-logs
# See log-extraction/USAGE.md.
#
# JDK 17: the only JDK of dm.ai's unit-test CI (.github/workflows/unit-tests.yml: setup-java 17, temurin). The code is
# compiled for Java 17 (sourceCompatibility), as upstream.

# ---------------------------------------------------------------- extractor jar
FROM maven:3.9.11-eclipse-temurin-17 AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package \
 && jar tf target/logextract.jar | grep -qx 'META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat'

# ---------------------------------------------------------------- application + dependencies
FROM eclipse-temurin:17-jdk-noble
SHELL ["/bin/bash", "-o", "pipefail", "-c"]

# git: some tests run git (PreCommitHookTest...); upstream's CI configures a git identity before the tests.
RUN apt-get update && apt-get install -y --no-install-recommends git \
 && rm -rf /var/lib/apt/lists/* \
 && git config --global user.name "dm.ai" && git config --global user.email "dm.ai@example.invalid"

ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Xmx1536m"
# The directory name does not matter (settings.gradle sets rootProject.name = 'dmtools-cli').
WORKDIR /dm.ai

# Sources. log-extraction/ is left out so that harness changes do not invalidate this (slow) layer. Main and test
# classes of dmtools-core (and the projects it needs) are compiled once, with every dependency (and the Gradle
# distribution) downloaded here. Same task selection as upstream's CI (-x integrationTest).
COPY --exclude=log-extraction . .
RUN grep -q "excludeTestsMatching '\*CliJarSmokeTest'" dmtools-core/build.gradle \
 && grep -q "jvmArgs '-Djava.awt.headless=true', '-Dnet.bytebuddy.experimental=true', '-Xmx1536m'" dmtools-core/build.gradle \
 && ./gradlew --no-daemon --console=plain :dmtools-core:testClasses

# Origin rules (SCHEMA.md, "Which file a record goes to"): classpaths recorded into /opt/logextract.
COPY log-extraction/docker/classpaths.init.gradle /opt/logextract/
RUN ./gradlew --no-daemon --console=plain -q -I /opt/logextract/classpaths.init.gradle :dmtools-core:logextractClasspaths \
 && test -s /opt/logextract/app-classpath.txt && grep -qx dmtools-core /opt/logextract/app-modules.txt

# Project version for run.json (gradle.properties: version=...).
RUN sed -n 's/^version=//p' gradle.properties | tr -d '[:space:]' > /opt/logextract/project-version.txt \
 && test -s /opt/logextract/project-version.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/log4j2-extract.xml log-extraction/docker/logextract.init.gradle \
     log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/
# Same Log4j 2 file under a path containing "debug", for LOGEXTRACT_PRESERVE_LOG_LEVELS=true (run-tests.sh).
RUN mkdir /opt/logextract/debug-mode && ln -s ../log4j2-extract.xml /opt/logextract/debug-mode/log4j2-extract.xml

# Warm-up run (online), so that anything Gradle resolves only for a test run is in its cache (containers then run
# Gradle offline). Small classes covering a JUnit 4 test, a Jupiter test and a test that logs through the
# application; every test must pass (exit 0). Its output, the test reports and the files the tests leave behind are
# removed.
RUN GRADLE_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=ChangelogTest,AIPromptConfigTest,ConversationObserverTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup dmtools-core/build/test-results dmtools-core/build/reports dmtools-core/build/tmp/test \
           dmtools-core/build/jacoco

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
