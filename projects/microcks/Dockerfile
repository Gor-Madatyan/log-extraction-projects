# syntax=docker/dockerfile:1
#
# Microcks test-log extraction image (log-record standard 1.0.0, extension microcks/1.0.0).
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
ENV MAVEN_ARGS="-B -ntp -Dgit.hooks.skip=true -Dspotless.check.skip=true"
WORKDIR /workspace

# Reactor POMs (Maven reads every module POM, even with -pl).
COPY --from=upstream pom.xml eclipse-formatter.xml ./
COPY --from=upstream distro/pom.xml distro/
COPY --from=upstream distro/uber/pom.xml distro/uber/
COPY --from=upstream distro/uber-async-minion/pom.xml distro/uber-async-minion/
COPY --from=upstream minions/async/pom.xml minions/async/
COPY --from=upstream webapp/pom.xml webapp/

# Modules in scope (projects/microcks/FINDINGS.md, section 9): compiled (main and test classes) and installed,
# so that a module's tests see the jars of the modules it depends on; runtime classpath of each module.
COPY --from=upstream commons commons
RUN mvn -pl commons/util,commons/model,commons/util-el -am install -DskipTests \
 && mvn -pl commons/util,commons/model,commons/util-el dependency:build-classpath \
      -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY docker/logback-extract.xml docker/run-tests.sh /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/
RUN chmod +x /opt/logextract/run-tests.sh

# Warm-up run (online) so that Surefire's JUnit Platform provider and every plugin are in the local
# repository (containers then run Maven offline).
# Exit code 0 or 1 (tests ran, logs complete) is accepted; 2 / 3 fail the build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_SCOPE=unit \
    TEST_CLASSES=SanitizerTest,TemplateEngineTest,RandomIntELFunctionTest,AvroUtilTest \
    /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -le 1 ] \
 && test -s /tmp/warmup/harness-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["/opt/logextract/run-tests.sh"]
