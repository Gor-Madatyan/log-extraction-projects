# syntax=docker/dockerfile:1
#
# hakunapi test-log extraction image (log-record standard 1.0.0, extension hakunapi/1.0.0).
# Runs the tests of the modules in scope (FINDINGS.md, section 9) and writes app-logs.jsonl / harness-logs.jsonl.
# Build (from log-extraction-projects/):
#   tools/build.sh hakunapi
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=GpkgSimpleSourceTest hakunapi-test-logs
# See USAGE.md and SCHEMA.md.
#
# JDK 25: the newest JDK of hakunapi's CI matrix (.github/workflows/build-and-test.yml: java 21 and 25). The code is
# compiled for Java 21 (maven.compiler.release), as upstream.
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-25

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY extractor/src src
RUN mvn -B -ntp -q package \
 && jar tf target/logextract.jar | grep -qx 'META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat'

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE} AS app
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
ENV MAVEN_OPTS="-Xmx1g"
WORKDIR /workspace

# Sources. Only upstream files are copied, so harness changes do not invalidate the slow layers below.
COPY --from=upstream . .

# Changes to the build (SCHEMA.md, "Decisions"). Each edit checks that it applied exactly once, so the build fails if
# the upstream lines it relies on have changed.
# 1. hakunapi-source-gpkg and hakunapi-simple-webapp-jakarta declare only JUnit 4, so Surefire would run them with its
#    JUnit 4 provider, which has no JUnit Platform listener. junit-vintage-engine (the version
#    hakunapi-simple-webapp-test-jakarta declares) is added to their test dependencies: Surefire then runs the same
#    JUnit 4 tests on the JUnit Platform, as it already does for hakunapi-simple-webapp-test-jakarta.
# 2. hakunapi-source-gpkg has no SLF4J provider on its test classpath (SLF4J falls back to its no-operation provider).
#    log4j-slf4j2-impl and log4j-core (versions managed by the root pom) are added to its test dependencies as the
#    capture backend; being test-scoped, they are not on the module's runtime classpath.
RUN set -eu; \
    VINTAGE='<dependency><groupId>org.junit.vintage</groupId><artifactId>junit-vintage-engine</artifactId><version>5.12.2</version><scope>test</scope></dependency>'; \
    LOG4J='<dependency><groupId>org.apache.logging.log4j</groupId><artifactId>log4j-slf4j2-impl</artifactId><scope>test</scope></dependency><dependency><groupId>org.apache.logging.log4j</groupId><artifactId>log4j-core</artifactId><scope>test</scope></dependency>'; \
    grep -q '<version>5.12.2</version>' webapp-jakarta/hakunapi-simple-webapp-test-jakarta/pom.xml; \
    for pom in src/hakunapi-source-gpkg/pom.xml webapp-jakarta/hakunapi-simple-webapp-jakarta/pom.xml; do \
      ! grep -q 'junit-vintage-engine' "$pom"; \
      INSERT="$VINTAGE" perl -0pi -e '$n = s#(<artifactId>junit</artifactId>\s*<scope>test</scope>\s*</dependency>)#$1$ENV{INSERT}#g; die "junit dependency of $ARGV matched $n times\n" unless $n == 1' "$pom"; \
    done; \
    ! grep -q 'log4j' src/hakunapi-source-gpkg/pom.xml; \
    INSERT="$LOG4J" perl -0pi -e '$n = s#(<artifactId>hakunapi-proj-gt</artifactId>\s*<scope>test</scope>\s*</dependency>)#$1$ENV{INSERT}#g; die "hakunapi-proj-gt dependency matched $n times\n" unless $n == 1' src/hakunapi-source-gpkg/pom.xml; \
    grep -c 'junit-vintage-engine' src/hakunapi-source-gpkg/pom.xml webapp-jakarta/hakunapi-simple-webapp-jakarta/pom.xml

# Main and test classes of the modules in scope and of the modules they depend on are compiled and installed once
# (including the webapp's -classes jar that hakunapi-simple-webapp-test-jakarta tests against); tests then run with
# `mvn surefire:test`, nothing is rebuilt. GeoTools comes from the OSGeo repository the module POMs declare.
ENV MODULES=src/hakunapi-source-gpkg,webapp-jakarta/hakunapi-simple-webapp-jakarta,webapp-jakarta/hakunapi-simple-webapp-test-jakarta
RUN mvn -B -ntp install -pl "$MODULES" -am -DskipTests

# Origin rules (SCHEMA.md, "Origin rules"): the runtime classpath of the application each module's tests run, one
# file per module. hakunapi-simple-webapp-test-jakarta tests hakunapi-simple-webapp-jakarta, so its file joins the
# runtime classpaths of both modules (the webapp's own dependencies reach the test module only through its test-scoped
# -classes jar). A jar listed there is app_library, any other jar test_library.
RUN set -eu; mkdir -p /opt/logextract; \
    mvn -B -ntp -q dependency:build-classpath -pl "$MODULES" -DincludeScope=runtime \
      -Dmdep.outputFile=target/logextract-runtime-classpath.txt; \
    cp_lines() { for m in "$@"; do tr ':' '\n' < "$m/target/logextract-runtime-classpath.txt"; done | grep -v '^$' | sort -u; }; \
    cp_lines src/hakunapi-source-gpkg > /opt/logextract/app-classpath-hakunapi-source-gpkg.txt; \
    cp_lines webapp-jakarta/hakunapi-simple-webapp-jakarta > /opt/logextract/app-classpath-hakunapi-simple-webapp-jakarta.txt; \
    cp_lines webapp-jakarta/hakunapi-simple-webapp-jakarta webapp-jakarta/hakunapi-simple-webapp-test-jakarta \
      > /opt/logextract/app-classpath-hakunapi-simple-webapp-test-jakarta.txt; \
    find . -path '*/target/logextract-runtime-classpath.txt' -delete; \
    wc -l /opt/logextract/app-classpath-*.txt; \
    grep -q '/HikariCP-' /opt/logextract/app-classpath-hakunapi-source-gpkg.txt; \
    grep -q '/log4j-core-' /opt/logextract/app-classpath-hakunapi-simple-webapp-test-jakarta.txt; \
    ! grep -q '/log4j-core-' /opt/logextract/app-classpath-hakunapi-source-gpkg.txt

# Project version for run.json (root pom.xml).
RUN mvn -B -ntp -q -N help:evaluate -Dexpression=project.version -DforceStdout > /opt/logextract/project-version.txt \
 && grep -qx '[0-9][0-9A-Za-z.-]*' /opt/logextract/project-version.txt

# ---------------------------------------------------------------- harness
FROM app
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY docker/run-tests.sh docker/jul-logging.properties docker/log4j2-*.xml /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider and every plugin are in the local repository:
# containers then run Maven offline. One class per module; every test must pass. Files the tests leave behind are
# removed, so every container starts from the state of a fresh build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=ResultSetValueProviderDateTest,HakunaContextListenerTest,SchemaMetadataTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup */*/target/surefire-reports

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
