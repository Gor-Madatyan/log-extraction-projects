# syntax=docker/dockerfile:1
#
# Sweden Connect SignService test-log extraction image (LogPath log-record standard 1.0.0, extension signservice/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t signservice-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite of the seven modules, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=DefaultSignServiceEngineTest signservice-test-logs
# See log-extraction/USAGE.md.
#
# JDK 17: the only JDK signservice's CI (.github/workflows/build-and-test.yml) builds and tests on.
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-17

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE} AS app
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
ENV MAVEN_OPTS="-Xmx768m"
WORKDIR /workspace

# Sources. The seven modules in scope (log-extraction/../MODULES.md: selected + optional) and the modules they depend
# on are compiled and installed once; tests then run with `mvn surefire:test` (nothing is recompiled). Javadoc and
# JaCoCo are skipped: they do not change the compiled classes. log-extraction/ is left out so that harness changes do
# not invalidate this (slow) layer.
COPY --exclude=log-extraction . .
ARG TEST_MODULES="core,authn/saml,protocol/dss-ext11,signhandler,keycert/base,keycert/simple,engine"
RUN mvn -B -ntp install -pl "$TEST_MODULES" -am -DskipTests -Dmaven.javadoc.skip=true -Dmaven.source.skip=true \
      -Djacoco.skip=true -Dgpg.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): signservice's own modules (se.swedenconnect.signservice) are
# production modules: the seven modules in scope and the signservice modules they depend on (signservice-authn-base,
# signservice-audit-base). Third-party jars on the compile (incl. provided) or runtime classpath of at least one of the
# seven modules are app libraries; jars found only on a test classpath are test libraries.
RUN set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -q dependency:build-classpath -pl "$TEST_MODULES" -DincludeScope=$scope \
        -Dmdep.outputFile=target/logextract-cp-$scope.txt; \
    done; \
    : > /opt/logextract/app-modules.txt; : > /tmp/cp.txt; \
    for m in ${TEST_MODULES//,/ }; do \
      awk '/<parent>/{p=1} /<\/parent>/{p=0; next} !p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$m/pom.xml" \
        >> /opt/logextract/app-modules.txt; \
      cat "$m"/target/logextract-cp-*.txt | tr ':' '\n' >> /tmp/cp.txt; \
    done; \
    grep -v '^$' /tmp/cp.txt | sort -u > /opt/logextract/app-classpath.txt; \
    grep -oE '/se/swedenconnect/signservice/signservice-[^/]+/' /opt/logextract/app-classpath.txt \
      | cut -d/ -f5 >> /opt/logextract/app-modules.txt; \
    sort -u -o /opt/logextract/app-modules.txt /opt/logextract/app-modules.txt; \
    find . -path '*/target/logextract-cp-*.txt' -delete; rm /tmp/cp.txt; \
    echo "production modules: $(paste -sd' ' /opt/logextract/app-modules.txt)," \
         "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt)"

# Logback replaces slf4j-simple on the test classpath (SCHEMA.md, "Decisions"): slf4j-simple has no appender API.
# 1.5.18 is a Logback 1.5 release for SLF4J 2.0 (signservice's test classpath has slf4j-api 2.0.17).
ARG LOGBACK_VERSION=1.5.18
ENV LOGEXTRACT_LOGBACK_VERSION=${LOGBACK_VERSION}
RUN set -eu; for a in ch.qos.logback:logback-classic:$LOGBACK_VERSION ch.qos.logback:logback-core:$LOGBACK_VERSION; do \
      mvn -B -ntp -q dependency:copy -Dartifact=$a -DoutputDirectory=/opt/logextract/lib; \
    done; ls /opt/logextract/lib

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider is in the local repository (containers then run
# Maven offline). One small test class per module; every test must pass (exit 0). The Surefire reports are removed, so
# every container starts from the state of a fresh build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=ChoiceTest,SpUrlConfigurationTest,DssProtocolHandlerFactoryTest,DefaultSignatureHandlerConfigurationTest,KeyUsageCalculatorTest,BasicCAServiceTest,EngineContextTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup \
 && for m in ${TEST_MODULES//,/ }; do rm -rf "$m/target/surefire-reports"; done

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
