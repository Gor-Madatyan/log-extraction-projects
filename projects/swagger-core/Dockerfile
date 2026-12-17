# syntax=docker/dockerfile:1
#
# swagger-core test-log extraction image (log-record standard 1.0.0, extension swagger-core/1.0.0).
# Runs the tests of modules/swagger-core and modules/swagger-jaxrs2 and writes app-logs.jsonl / harness-logs.jsonl.
# Build (from log-extraction-projects/):
#   tools/build.sh swagger-core
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=AnnotationsUtilsTest swagger-core-test-logs
# See USAGE.md and SCHEMA.md.
#
# JDK 17: the newest JDK of swagger-core's CI matrix (.github/workflows/maven.yml: java 11 and 17). Maven itself is the
# project's wrapper (./mvnw, the version in .mvn/wrapper/maven-wrapper.properties), so the Surefire version that
# swagger-core gets by default is the one upstream gets.
ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-17

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE} AS app
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
ENV MAVEN_OPTS="-Xmx1g"
# The maven image sets MAVEN_CONFIG=/root/.m2 for its own mvn launcher; the project's wrapper (./mvnw) would pass it to
# Maven as a command-line argument.
ENV MAVEN_CONFIG=
WORKDIR /workspace

# Sources (modules/swagger-gradle-plugin is a separate Gradle build outside the Maven reactor). Only upstream files are
# copied, so harness changes do not invalidate the slow layers below.
COPY --from=upstream --exclude=modules/swagger-gradle-plugin . .

# Changes to the build of modules/swagger-jaxrs2, so that its tests run in a forked JVM with the harness JVM options
# (FINDINGS.md, section 7, P2 and P9; SCHEMA.md, "Decisions"):
# 1. <forkCount>0</forkCount> runs the tests inside the Maven process, where the harness cannot give them their own
#    process, logging configuration and class path. It is removed: Surefire's default (forkCount 1, reuseForks true)
#    applies, as in modules/swagger-core.
# 2. The Surefire <argLine> starts a JDWP debug agent on port 5005 (which Surefire does not apply without a fork, so it
#    never ran upstream) and opens java.lang. Explicit plugin configuration wins over -DargLine, so the line is
#    rewritten: the JDWP agent is dropped, --add-opens kept, and ${argLine} added, which run-tests.sh sets.
#    Failsafe's own <argLine> (only --add-opens) is not touched: the harness never runs Failsafe.
RUN set -eu; f=modules/swagger-jaxrs2/pom.xml; \
    grep -q '<forkCount>0</forkCount>' "$f"; \
    sed -i '/<forkCount>0<\/forkCount>/d' "$f"; \
    ! grep -q '<forkCount>' "$f"; \
    old='<argLine>-Xdebug -Xrunjdwp:transport=dt_socket,server=y,suspend=n,address=5005 --add-opens java.base/java.lang=ALL-UNNAMED</argLine>'; \
    grep -qF "$old" "$f"; \
    sed -i "s#$old#<argLine>--add-opens java.base/java.lang=ALL-UNNAMED \${argLine}</argLine>#" "$f"; \
    ! grep -q 'jdwp' "$f"; \
    grep -n '<argLine>' "$f"

# Main and test classes of the two modules, and of the reactor modules they depend on (swagger-annotations,
# swagger-models, swagger-integration), are compiled and installed once; tests then run with `mvnw surefire:test`,
# nothing is rebuilt. Tests are skipped here; Jetty (started around integration-test for OpenApiResourceIT), the
# enforcer, javadoc and source jars are not needed for the tests.
RUN ./mvnw -B -ntp install -pl modules/swagger-core,modules/swagger-jaxrs2 -am -DskipTests \
      -Djetty.skip=true -Denforcer.skip=true -Dmaven.javadoc.skip=true -Dmaven.source.skip=true -Dgpg.skip=true

# Origin rules (SCHEMA.md, "Origin rules"): the reactor modules are the production code; third-party jars on the
# runtime classpath of the module whose tests run are app libraries, every other jar on its test classpath (TestNG,
# Mockito, Logback, which the modules declare `provided`, Jersey, Weld...) is a test library. The test catalog lists
# the top-level classes of each module's target/test-classes that use TestNG's @Test, for the TEST_CLASSES check.
# The dependency trees are printed for the check that Logback is the only SLF4J provider (FINDINGS.md, P3).
RUN set -eu; mkdir -p /opt/logextract; \
    printf '%s\n' swagger-annotations swagger-models swagger-core swagger-integration swagger-jaxrs2 \
      > /opt/logextract/app-modules.txt; \
    sed -n 's#^    <version>\(.*\)</version>$#\1#p' pom.xml | head -1 > /opt/logextract/project-version.txt; \
    test -s /opt/logextract/project-version.txt; \
    for m in swagger-core swagger-jaxrs2; do \
      ./mvnw -B -ntp -q -pl modules/$m dependency:build-classpath -DincludeScope=runtime \
        -Dmdep.outputFile=/tmp/runtime-$m.txt; \
      tr ':' '\n' < /tmp/runtime-$m.txt | grep -v '^$' | sort -u > /opt/logextract/app-classpath-$m.txt; \
      ./mvnw -B -ntp -q -pl modules/$m dependency:build-classpath -DincludeScope=test \
        -Dmdep.outputFile=/opt/logextract/test-classpath-$m.txt; \
      ./mvnw -B -ntp -pl modules/$m dependency:tree -Dscope=test | grep -iE 'slf4j|logback|log4j|jboss-logging|jul' || true; \
      (cd modules/$m/target/test-classes && grep -rl --include='*.class' 'Lorg/testng/annotations/Test;' . \
        | grep -v '\$' | sed -e 's#^\./##' -e 's#\.class$##' -e 's#/#.#g' | sort) \
        > /opt/logextract/test-catalog-$m.txt; \
      echo "$m: app classpath $(wc -l < /opt/logextract/app-classpath-$m.txt)," \
           "test classpath $(tr ':' '\n' < /opt/logextract/test-classpath-$m.txt | wc -l)," \
           "test classes $(wc -l < /opt/logextract/test-catalog-$m.txt)"; \
    done

# ---------------------------------------------------------------- harness
FROM app
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY docker/run-tests.sh docker/logback-extract.xml docker/jul-logging.properties docker/excluded-tests.txt \
     /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's TestNG provider of each module's Surefire version is in the local
# repository: containers then run Maven offline. One class per module (a data provider; a @BeforeMethod); every test
# must pass. Files the tests leave behind are removed, so every container starts from the state of a fresh build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_CLASSES=AnnotationsUtilsTest,DecoratorExtensionTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/harness-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup modules/*/target/surefire-reports

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
