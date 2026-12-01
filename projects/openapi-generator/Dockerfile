# syntax=docker/dockerfile:1
#
# openapi-generator test-log extraction image (LogPath log-record standard 1.0.0, extension openapi-generator/1.0.0).
# Runs the tests of modules/openapi-generator (the core library) and writes app-logs.jsonl / harness-logs.jsonl.
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t openapi-generator-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=DefaultCodegenTest openapi-generator-test-logs
# See log-extraction/USAGE.md and log-extraction/SCHEMA.md.
#
# JDK 17: the newest JDK of openapi-generator's main CI build (linux.yaml builds and tests on 11 and 17).
ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-17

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
ENV MAVEN_OPTS="-Xmx1g"
WORKDIR /workspace

# Sources (samples/, docs/ and website/ are excluded by Dockerfile.dockerignore: the module's tests do not read them).
# log-extraction/ is left out so that harness changes do not invalidate the slow layers below.
COPY --exclude=log-extraction . .

# Changes to the build, so that tests run exactly once and take the harness JVM options (SCHEMA.md, "Decisions"):
# 1. .mvn/extensions.xml loads the Gradle Develocity Maven extension (build scans and build cache of upstream CI). It is
#    removed: its build cache could restore test results instead of running the tests, and it talks to the network.
# 2. The root pom configures <rerunFailingTestsCount>2</rerunFailingTestsCount>, which re-runs failing tests in a second
#    test plan of the same JVM (duplicate sessions, two plan_finished records). Explicit plugin configuration wins over
#    -D, so the line is removed and Surefire's default (0, no re-run) applies.
# 3. The root pom's <argLine>@{argLine} -XX:+StartAttachListener</argLine> expects jacoco:prepare-agent to set the
#    argLine project property; Surefire's late @{...} replacement only reads project properties, so -DargLine cannot
#    reach it. @{argLine} becomes ${argLine}, which run-tests.sh sets with -DargLine (JaCoCo is not attached).
RUN set -eu; rm .mvn/extensions.xml; \
    grep -q '<rerunFailingTestsCount>2</rerunFailingTestsCount>' pom.xml; \
    sed -i '/<rerunFailingTestsCount>2<\/rerunFailingTestsCount>/d' pom.xml; \
    ! grep -q '<rerunFailingTestsCount>' pom.xml; \
    grep -q '<argLine>@{argLine} -XX:+StartAttachListener</argLine>' pom.xml; \
    sed -i 's#<argLine>@{argLine} -XX:+StartAttachListener</argLine>#<argLine>${argLine} -XX:+StartAttachListener</argLine>#' pom.xml; \
    grep -n '<argLine>' pom.xml

# Main and test classes of openapi-generator (and of openapi-generator-core, which it depends on) are compiled once;
# tests then run with `mvn surefire:test`, nothing is rebuilt. `install` also runs generate-test-resources, which copies
# the microprofile-rest-client-api jar some Java client tests compile against into target/test-libs.
RUN mvn -B -ntp install -pl modules/openapi-generator -am -DskipTests \
      -Djacoco.skip=true -Dspotbugs.skip=true -Dcheckstyle.skip=true -Dmaven.javadoc.skip=true \
      -Dmaven.source.skip=true -Dgpg.skip=true -Denforcer.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): openapi-generator and openapi-generator-core are the
# production modules; third-party jars on the compile or runtime classpath of either are app libraries, every other jar
# on the test classpath (TestNG, JUnit, Mockito, Logback, javaparser's test helpers...) is a test library.
RUN set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -q dependency:build-classpath -pl modules/openapi-generator-core,modules/openapi-generator \
        -DincludeScope=$scope -Dmdep.outputFile=target/logextract-cp-$scope.txt; \
    done; \
    printf '%s\n' openapi-generator openapi-generator-core > /opt/logextract/app-modules.txt; \
    cat modules/openapi-generator-core/target/logextract-cp-*.txt modules/openapi-generator/target/logextract-cp-*.txt \
      | tr ':' '\n' | grep -v '^$' | sort -u > /opt/logextract/app-classpath.txt; \
    mvn -B -ntp -q dependency:build-classpath -pl modules/openapi-generator -DincludeScope=test \
      -Dmdep.outputFile=/opt/logextract/test-classpath.txt; \
    find . -path '*/target/logextract-cp-*.txt' -delete; \
    echo "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt)," \
         "test classpath entries: $(tr ':' '\n' < /opt/logextract/test-classpath.txt | wc -l)"

# ---------------------------------------------------------------- harness
FROM app
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/logback-extract.xml log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider and the junit-jupiter-engine it adds at run time
# (the module declares only junit-jupiter-api) are in the local repository: containers then run Maven offline. Four
# small classes (TestNG, TestNG with @BeforeClass / @BeforeMethod, TestNG data provider with application logs, JUnit
# Jupiter); every test must pass. Files the tests leave behind are removed, so every container starts from the state
# of a fresh build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=StringUtilsTest,OnceLoggerTest,KotlinReservedWordsTest,DependentRequiredParserRetentionTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup modules/openapi-generator/target/surefire-reports

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
