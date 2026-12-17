# syntax=docker/dockerfile:1
#
# sonar-delphi test-log extraction image (log-record standard 1.0.0, extension sonar-delphi/1.0.0).
# Runs the tests of the module in scope, sonar-delphi-plugin (FINDINGS.md, section 9), and writes app-logs.jsonl /
# harness-logs.jsonl.
# Build (from log-extraction-projects/):
#   tools/build.sh sonar-delphi
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=DelphiSensorTest sonar-delphi-test-logs
# See USAGE.md and SCHEMA.md.
#
# JDK 17: the only JDK of sonar-delphi's CI (.github/workflows/build.yml, java-version 17). Maven is pinned by the image
# tag (FINDINGS.md, pitfall P2).
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-17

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

# Sources: the whole reactor. sonar-delphi-plugin is built with the modules it depends on (delphi-frontend,
# delphi-checks) and the project's own Maven plug-ins that build them (FINDINGS.md, section 3); the root pom.xml lists
# every module, so every module's pom.xml must be present. Only upstream files are copied, so harness changes do not
# invalidate the slow layers below.
COPY --from=upstream . .

# Changes to the build (SCHEMA.md, "Decisions"). Each edit checks that it applied exactly once, so the build fails if
# the upstream lines it relies on have changed.
# 1. slf4j-simple, the only SLF4J binding on the test classpath of sonar-delphi-plugin (pitfall P3), is replaced by
#    log4j-slf4j-impl (the binding for SLF4J 1.7, slf4j.version) and log4j-core, test-scoped like slf4j-simple: the
#    capture backend is then the only binding.
# 2. The root pom.xml sets Surefire's runOrder to "random", which changes the class order on every run (pitfalls P2,
#    P9); a -DrunOrder on the command line would not override it. It is set to "alphabetical", so the class order is
#    fixed. redirectTestOutputToFile is removed, so the tests' console output stays on the console that the harness
#    captures (raw/console.log), as in every harness.
RUN set -eu; \
    POM=sonar-delphi-plugin/pom.xml; ROOT=pom.xml; \
    LOG4J='<dependency><groupId>org.apache.logging.log4j</groupId><artifactId>log4j-slf4j-impl</artifactId><version>2.26.1</version><scope>test</scope></dependency><dependency><groupId>org.apache.logging.log4j</groupId><artifactId>log4j-core</artifactId><version>2.26.1</version><scope>test</scope></dependency>'; \
    if grep -q 'log4j' "$POM"; then echo "upstream POM changed" >&2; exit 1; fi; \
    INSERT="$LOG4J" perl -0pi -e '$n = s#<dependency>\s*<groupId>org\.slf4j</groupId>\s*<artifactId>slf4j-simple</artifactId>\s*<version>\$\{slf4j\.version\}</version>\s*<scope>test</scope>\s*</dependency>#$ENV{INSERT}#g; die "slf4j-simple dependency matched $n times\n" unless $n == 1' "$POM"; \
    if grep -q 'slf4j-simple' "$POM"; then echo "slf4j-simple still declared" >&2; exit 1; fi; \
    perl -0pi -e '$n = s#<redirectTestOutputToFile>true</redirectTestOutputToFile>\s*<runOrder>random</runOrder>#<runOrder>alphabetical</runOrder>#g; die "Surefire configuration matched $n times\n" unless $n == 1' "$ROOT"; \
    grep -c 'log4j-slf4j-impl' "$POM"; grep -c '<runOrder>alphabetical' "$ROOT"

# Main and test classes are compiled once, with every dependency in the local repository (Maven Central only); tests
# then run with `mvn surefire:test` in the module, nothing is rebuilt. `install` puts delphi-frontend, delphi-checks
# and the project's Maven plug-ins into the local repository, where the module's build finds them. Skipped: the tests
# (-DskipTests still compiles them), Spotless, which reformats the sources at process-sources, and JaCoCo, whose agent
# would be the tests' argLine (FINDINGS.md, section 3). The ci profile, which runs the its module, is not activated.
RUN mvn -B -ntp install -pl sonar-delphi-plugin -am -DskipTests -Dspotless.skip=true -Djacoco.skip=true \
 && test -d sonar-delphi-plugin/target/test-classes/au/com/integradev/delphi

# Origin rules (SCHEMA.md, "Origin rules"): the classpath of the plugin as SonarQube loads it, i.e. the compile and
# provided dependencies (includeScope=compile covers compile, provided and system): sonar-plugin-api and slf4j-api are
# provided by the scanner, sonar-analyzer-commons, Guava, jdom2 and what delphi-frontend and delphi-checks bring are
# packaged into the plugin. A third-party jar listed there is app_library, any other jar test_library.
RUN set -eu; mkdir -p /opt/logextract; \
    mvn -B -ntp -q -f sonar-delphi-plugin/pom.xml dependency:build-classpath -DincludeScope=compile \
      -Dmdep.outputFile=target/logextract-app-classpath.txt; \
    tr ':' '\n' < sonar-delphi-plugin/target/logextract-app-classpath.txt | grep -v '^$' | sort -u \
      > /opt/logextract/app-classpath-sonar-delphi-plugin.txt; \
    rm sonar-delphi-plugin/target/logextract-app-classpath.txt; \
    wc -l /opt/logextract/app-classpath-sonar-delphi-plugin.txt; \
    grep -q '/sonar-plugin-api-' /opt/logextract/app-classpath-sonar-delphi-plugin.txt; \
    grep -q '/sonar-analyzer-commons-' /opt/logextract/app-classpath-sonar-delphi-plugin.txt; \
    grep -q '/slf4j-api-' /opt/logextract/app-classpath-sonar-delphi-plugin.txt; \
    if grep -q '/log4j-core-\|/sonar-plugin-api-impl-\|/junit-\|/mockito-\|/slf4j-simple-\|/logback-' \
         /opt/logextract/app-classpath-sonar-delphi-plugin.txt; then \
      echo "test-only jar on the application classpath" >&2; exit 1; fi

# The capture backend must be the only SLF4J binding on the test classpath (pitfall P3): the build fails if another
# binding (slf4j-simple, logback-classic, slf4j-reload4j, slf4j-jdk14, slf4j-nop) arrives transitively.
RUN set -eu; \
    mvn -B -ntp -q -f sonar-delphi-plugin/pom.xml dependency:build-classpath -DincludeScope=test \
      -Dmdep.outputFile=target/logextract-test-classpath.txt; \
    tr ':' '\n' < sonar-delphi-plugin/target/logextract-test-classpath.txt > /tmp/test-cp.txt; \
    rm sonar-delphi-plugin/target/logextract-test-classpath.txt; \
    grep -q '/log4j-slf4j-impl-' /tmp/test-cp.txt; \
    if grep -E '/(slf4j-simple|logback-classic|slf4j-reload4j|slf4j-log4j12|slf4j-jdk14|slf4j-nop|log4j-slf4j2-impl)-' /tmp/test-cp.txt; then \
      echo "competing SLF4J binding on the test classpath" >&2; exit 1; fi; \
    rm /tmp/test-cp.txt

# Project version for run.json (root pom.xml).
RUN mvn -B -ntp -q help:evaluate -N -Dexpression=project.version -DforceStdout \
      > /opt/logextract/project-version.txt \
 && grep -qx '[0-9][0-9A-Za-z.-]*' /opt/logextract/project-version.txt

# ---------------------------------------------------------------- harness
FROM app
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY docker/run-tests.sh docker/log4j2-sonar-delphi-plugin.xml /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider and every plugin are in the local repository:
# containers then run Maven offline. DelphiSensorTest (temporary directory, symbol table, progress threads) and
# DelphiPluginTest; every test must pass. Surefire's reports are removed, so every container starts from the state of a
# fresh build. The build fails if anything is left in /tmp, apart from the JVM's own performance-data directory
# (hsperfdata_*).
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_CLASSES=DelphiPluginTest,DelphiSensorTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -eq 0 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup sonar-delphi-plugin/target/surefire-reports \
 && if ls /tmp | grep -qv '^hsperfdata_'; then echo "warm-up left files in /tmp: $(ls /tmp)" >&2; exit 1; fi

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
