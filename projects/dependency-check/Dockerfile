# syntax=docker/dockerfile:1
#
# OWASP dependency-check test-log extraction image (LogPath log-record standard 1.0.0, extension dependency-check/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t dependency-check-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=EngineTest dependency-check-test-logs
# See log-extraction/USAGE.md.
#
# JDK 25: dependency-check CI's default JDK (it compiles for Java 11 and tests on 11 / 17 / 21 / 25).
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-25

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
ENV MAVEN_OPTS="-Xmx768m"
WORKDIR /workspace

# Tools some analyzers shell out to: go for GolangModAnalyzer (GitHub's CI runners have it preinstalled). Tests of
# analyzers whose tool is missing skip themselves or fail (dotnet for AssemblyAnalyzer, bundle-audit, mix_audit...);
# see USAGE.md, "What the image contains". GOTOOLCHAIN=local: never download another Go toolchain.
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git golang-go \
 && rm -rf /var/lib/apt/lists/* \
 && go version
ENV GOTOOLCHAIN=local

# Sources. Main and test classes are compiled and installed once (archetype is left out: it has no tests); tests then
# run with `mvn dependency:properties surefire:test`. `install` also passes pre-integration-test, which copies the
# fixtures of ant's integration test into ant/target/test-classes. Quality / release plugins are skipped.
# log-extraction/ is left out so that harness changes do not invalidate this (slow) layer.
COPY --exclude=log-extraction . .
ARG TEST_MODULES="utils,core,cli,ant,maven"
RUN mvn -B -ntp install -pl "$TEST_MODULES" -am -DskipTests -DskipITs=true -Dinvoker.skip=true \
      -Dspotbugs.skip=true -Dcheckstyle.skip=true -Dmaven.javadoc.skip=true -Dmaven.source.skip=true \
      -Djacoco.skip=true -Dgpg.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): the five dependency-check modules are production modules;
# third-party jars on the compile (incl. provided) or runtime classpath of at least one of them are app libraries.
RUN set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -q dependency:build-classpath -pl "$TEST_MODULES" -DincludeScope=$scope \
        -Dmdep.outputFile=target/logextract-cp-$scope.txt; \
    done; \
    : > /opt/logextract/app-modules.txt; : > /tmp/cp.txt; \
    for m in ${TEST_MODULES//,/ }; do \
      awk '/<\/parent>/{p=1} p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$m/pom.xml" \
        >> /opt/logextract/app-modules.txt; \
      cat "$m"/target/logextract-cp-*.txt | tr ':' '\n' >> /tmp/cp.txt; \
    done; \
    grep -v '^$' /tmp/cp.txt | sort -u > /opt/logextract/app-classpath.txt; \
    sort -u -o /opt/logextract/app-modules.txt /opt/logextract/app-modules.txt; \
    find . -path '*/target/logextract-cp-*.txt' -delete; rm /tmp/cp.txt; \
    echo "production modules: $(paste -sd' ' /opt/logextract/app-modules.txt)," \
         "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt)"

# Logback for the modules whose test classpath has no SLF4J backend that writes anywhere (ant: its own Ant-task
# provider; maven: none). Same version as dependency-check's. Used by SLF4J_PROVIDER_FIX (SCHEMA.md, "Decisions").
RUN set -eu; for a in ch.qos.logback:logback-classic:1.5.34 ch.qos.logback:logback-core:1.5.34; do \
      mvn -B -ntp -q dependency:copy -Dartifact=$a -DoutputDirectory=/opt/logextract/lib; \
    done; ls /opt/logextract/lib

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider and the dependency plugin's properties goal are in
# the local repository (containers then run Maven offline), and so that GolangModAnalyzerTest fills Go's module cache
# (/root/go/pkg/mod) with the modules its go.mod fixture needs: `go list -m all` downloads them from the Go proxy.
# One small test class per module plus the Go test; every test must pass (exit 0). Files the tests leave behind
# (extracted H2 database, temp directories, reports) are removed, so every container starts from the state of a fresh
# build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=ChecksumTest,DependencyVersionTest,GolangModAnalyzerTest,CliParserTest,AntSlf4jServiceProviderTest,ArtifactScopeExcludedTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && test -d /root/go/pkg/mod/cache/download \
 && rm -rf /tmp/warmup \
 && for m in ${TEST_MODULES//,/ }; do rm -rf "$m/target/surefire-reports" "$m/target/data" "$m/target/temp"; done

# Containers use the Go module cache only: no request to the Go proxy, so Go analyzer output does not depend on the
# network or on what the proxy serves on a given day.
ENV GOPROXY=off

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
