# syntax=docker/dockerfile:1
#
# ai-git-bot test-log extraction image (LogPath log-record standard 1.0.0, extension ai-git-bot/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t ai-git-bot-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=SshEndpointTest ai-git-bot-test-logs
#
# Same JDK major (21) as the project's own image and CI.
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-21

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}

# Tools the tests shell out to (git, ssh, python3 for execute-code, universal-ctags for the ctags tool).
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      git openssh-client python3 universal-ctags \
 && rm -rf /var/lib/apt/lists/*

# Tests run as an unprivileged user, as the application does in production (appuser, uid 1000) and as CI does.
# Some tests only check their sandbox/permission assertions when not running as root.
RUN set -eux; \
    if getent passwd 1000 >/dev/null; then userdel -r "$(getent passwd 1000 | cut -d: -f1)" 2>/dev/null || true; fi; \
    if getent group 1000 >/dev/null; then groupdel "$(getent group 1000 | cut -d: -f1)" || true; fi; \
    groupadd -g 1000 appgroup; \
    useradd -m -u 1000 -g appgroup -s /bin/bash appuser; \
    mkdir -p /workspace /output /opt/logextract; \
    chown appuser:appgroup /workspace /output
ENV HOME=/home/appuser \
    MAVEN_CONFIG=/home/appuser/.m2
USER appuser
WORKDIR /workspace

# Dependencies first (source changes do not invalidate this layer).
COPY --chown=appuser:appgroup pom.xml ./
RUN mvn -B -ntp dependency:go-offline || mvn -B -ntp dependency:resolve dependency:resolve-plugins

# Sources, compiled once (main + test classes, build-info). Tests then run with `mvn surefire:test` only.
COPY --chown=appuser:appgroup src src
COPY --chown=appuser:appgroup prompts prompts
RUN mvn -B -ntp test-compile \
 && mvn -B -ntp dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider is in the local repository (containers then run
# Maven offline). Exit code 0 or 1 (tests ran, logs complete) is accepted; 2 / 3 fail the build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_CLASSES=SshEndpointTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -le 1 ] \
 && test -s /tmp/warmup/harness-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup /workspace/target/surefire-reports

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
