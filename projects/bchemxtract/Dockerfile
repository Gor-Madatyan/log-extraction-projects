# syntax=docker/dockerfile:1
#
# BChemXtract test-log extraction image (LogPath log-record standard 1.0.0, extension bchemxtract/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t bchemxtract-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=CDXReaderTest bchemxtract-test-logs
# See log-extraction/USAGE.md.
#
# JDK 25: the only JDK BChemXtract's CI (.github/workflows/test.yml) tests on, and the pom's java.version.
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-25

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

# Sources. Main and test classes are compiled once; tests then run with `mvn surefire:test` (nothing is recompiled).
# JaCoCo is skipped: it does not change the compiled classes. log-extraction/ is left out so that harness changes do
# not invalidate this (slow) layer.
# Note: process-resources runs upstream's maven-antrun-plugin step that downloads the current abbreviations.smi from
# github.com/Beilstein-Institut/BChemLookup and prepends it to the checked-in copy (SCHEMA.md, "Decisions"). It runs
# here, online, once: the list in the image is the one of the build date, and containers never fetch it again.
COPY --exclude=log-extraction . .
# Build adjustment (lesson L3): Surefire's <argLine> starts with @{jacocoArgLine}, which Surefire resolves late from
# the project's own properties (empty default), so a -DjacocoArgLine given on the command line is ignored, and a
# plugin-configured argLine also ignores -DargLine. ${jacocoArgLine} is resolved when the pom is read, where a
# command-line property wins: run-tests.sh passes the harness JVM options as -DjacocoArgLine. Without it the value is
# the pom's empty default, as upstream with JaCoCo skipped. The build fails if the upstream line changed.
RUN grep -q '<argLine>@{jacocoArgLine} ' pom.xml \
 && sed -i 's/<argLine>@{jacocoArgLine} /<argLine>${jacocoArgLine} /' pom.xml \
 && grep -q '<argLine>${jacocoArgLine} ' pom.xml
RUN mvn -B -ntp test-compile -Djacoco.skip=true \
 && echo "abbreviations.smi: $(wc -l < target/classes/org/beilstein/chemxtract/lookups/abbreviations.smi) lines" \
      "(upstream download: $(wc -l < target/bchemlookup/abbreviations.smi 2>/dev/null || echo 'failed, checked-in copy only'))"

# Origin rules (SCHEMA.md, "Which file a record goes to"): bchemxtract (target/classes) is the production module.
# Third-party jars on its compile or runtime classpath are app libraries; jars found only on the test classpath are
# test libraries.
RUN set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -q dependency:build-classpath -DincludeScope=$scope -Dmdep.outputFile=target/logextract-cp-$scope.txt; \
    done; \
    echo bchemxtract > /opt/logextract/app-modules.txt; \
    cat target/logextract-cp-*.txt | tr ':' '\n' | grep -v '^$' | sort -u > /opt/logextract/app-classpath.txt; \
    rm target/logextract-cp-*.txt; \
    echo "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt)"

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/log4j2-extract.xml log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire and its JUnit Platform provider are in the local repository (containers then
# run Maven offline). A few small classes; every test must pass (exit 0) and write application records. The Surefire
# reports are removed, so every container starts from the state of a fresh build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=LoggingBindingTest,CDXReaderTest,SubstanceXtractorTest,ExtractionTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup target/surefire-reports

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
