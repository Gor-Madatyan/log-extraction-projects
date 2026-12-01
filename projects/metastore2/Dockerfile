# syntax=docker/dockerfile:1
#
# MetaStore2 test-log extraction image (LogPath log-record standard 1.0.0, extension metastore2/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t metastore2-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=JsonUtilsTest metastore2-test-logs
# See log-extraction/USAGE.md.
#
# JDK 23: the newest JDK of metastore2's CI matrix (.github/workflows/gradle.yml: jdk [21, 23]). The code is compiled
# for Java 17 (sourceCompatibility), as upstream.

# ---------------------------------------------------------------- extractor jar
FROM maven:3.9.11-eclipse-temurin-17 AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM eclipse-temurin:23-jdk-noble
SHELL ["/bin/bash", "-o", "pipefail", "-c"]

ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Xmx1536m"
# The directory name does not matter (settings.gradle sets rootProject.name = 'metastore2').
WORKDIR /metastore2

# Sources. log-extraction/ is left out so that harness changes do not invalidate this (slow) layer. Main and test
# classes are compiled once, with every dependency (and the Gradle distribution) downloaded here.
# Build adjustment: generateGitProperties (plugin com.gorylenko.gradle-git-properties) needs the .git directory,
# which is not in the build context; it is excluded here and in every run. It only writes git.properties for the
# actuator info endpoint, which no test reads.
COPY --exclude=log-extraction . .
RUN grep -q "id 'com.gorylenko.gradle-git-properties'" build.gradle \
 && ./gradlew --no-daemon --console=plain -x generateGitProperties testClasses

# Origin rules (SCHEMA.md, "Which file a record goes to"): classpaths recorded into /opt/logextract.
COPY log-extraction/docker/classpaths.init.gradle /opt/logextract/
RUN ./gradlew --no-daemon --console=plain -q -I /opt/logextract/classpaths.init.gradle logextractClasspaths \
 && test -s /opt/logextract/app-classpath.txt && grep -qx metastore2 /opt/logextract/app-modules.txt \
 && ! grep -qE "/(junit-4[^/]*|hamcrest[^/]*)\.jar$" /opt/logextract/app-classpath.txt

# Project version for run.json (gradle.properties: version=...).
RUN sed -n 's/^version=//p' gradle.properties | tr -d '[:space:]' > /opt/logextract/project-version.txt \
 && test -s /opt/logextract/project-version.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/logextract.init.gradle \
     log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online), so that the JUnit Vintage engine and Platform launcher the harness adds are in Gradle's cache
# (containers then run Gradle offline). Small classes covering a plain unit test, a test that logs through the
# service code, and a Spring Boot test context; every test must pass (exit 0). Its output, the test reports and the
# files the tests leave in /tmp/metastore2 are removed.
RUN GRADLE_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=AclEntryTest,JsonUtilsTest,ActuatorTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup /tmp/metastore2 build/test-results build/reports build/tmp/test build/jacoco \
           build/generated-snippets

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
