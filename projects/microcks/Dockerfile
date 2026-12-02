# syntax=docker/dockerfile:1
#
# Microcks test-log extraction image (LogPath log-record standard 1.0.0, extension microcks/1.0.0).
# Build (from log-extraction-projects/):
#   tools/build.sh microcks
#
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-25

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}
# Docker engine for the Docker-in-Docker mode used by Testcontainers-based tests.
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends docker.io iptables \
 && rm -rf /var/lib/apt/lists/*
ENV MAVEN_ARGS="-B -ntp -Dgit.hooks.skip=true -Dspotless.check.skip=true"
WORKDIR /workspace

# Reactor POMs (Maven reads every module POM, even with -pl).
COPY --from=upstream pom.xml eclipse-formatter.xml ./
COPY --from=upstream distro/pom.xml distro/
COPY --from=upstream distro/uber/pom.xml distro/uber/
COPY --from=upstream distro/uber-async-minion/pom.xml distro/uber-async-minion/
COPY --from=upstream minions/async/pom.xml minions/async/
COPY --from=upstream webapp/pom.xml webapp/

# Commons modules first: they change rarely and webapp depends on them.
COPY --from=upstream commons commons
RUN mvn -pl commons/util,commons/model,commons/util-el -am install -DskipTests

# Pre-fetch webapp dependencies and plugins in their own layer.
RUN mvn -pl webapp dependency:go-offline || mvn -pl webapp dependency:resolve dependency:resolve-plugins

# Application and test sources (tests read ../samples relative to webapp).
COPY --from=upstream samples samples
COPY --from=upstream webapp/src/main/java webapp/src/main/java
COPY --from=upstream webapp/src/main/resources webapp/src/main/resources
COPY --from=upstream webapp/src/test webapp/src/test
RUN mvn -pl commons/util,commons/model,commons/util-el,webapp test-compile \
 && mvn -pl commons/util,commons/model,commons/util-el,webapp dependency:build-classpath \
      -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY docker/logback-extract.xml docker/run-tests.sh /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/
RUN chmod +x /opt/logextract/run-tests.sh

# Warm-up run (online) so that Surefire's JUnit Platform provider and every plugin are in the local
# repository (containers then run Maven offline), and so that protoc-jar's binary cache
# (/tmp/protocjar.webcache, used by ProtobufImporter) is baked into the image.
# Exit code 0 or 1 (tests ran, logs complete) is accepted; 2 / 3 fail the build.
RUN MAVEN_OFFLINE=false DOCKER_MODE=none OUTPUT_DIR=/tmp/warmup TEST_SCOPE=unit \
    TEST_CLASSES=SanitizerTest,TemplateEngineTest,RandomIntELFunctionTest,URIBuilderTest,ProtobufImporterTest \
    /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -le 1 ] \
 && test -s /tmp/warmup/harness-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output", "/var/lib/docker"]
ENTRYPOINT ["/opt/logextract/run-tests.sh"]
