# syntax=docker/dockerfile:1
#
# Apache ZooKeeper (zookeeper-server) test-log extraction image (LogPath log-record standard 1.0.0, extension
# zookeeper/1.0.0).
# Build (from log-extraction-projects/):
#   tools/build.sh zookeeper
# Run (TEST_CLASSES=... for a selection; empty = the whole zookeeper-server suite, several hours):
#   docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES=PathUtilsTest zookeeper-test-logs
# See USAGE.md.
#
# JDK 11, as ZooKeeper's CI runs the Java tests (.github/workflows/ci.yaml, job full-build-java-tests).
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-11

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY extractor/src src
# Package, then run the self-check of the ZooKeeper identifier patterns (ext.zk_ids). It exercises only the harness's
# own regular expressions, no ZooKeeper code.
RUN mvn -B -ntp -q package \
 && java -cp target/logextract.jar logpath.logextract.ZkIdsCheck

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}

# Tests run as an ordinary user (uid 1000): some ZooKeeper tests check file permissions, which root bypasses. The base
# image's "ubuntu" user holds uid 1000 and is removed first.
RUN (userdel -r ubuntu 2>/dev/null || true) \
 && useradd -m -u 1000 -s /bin/bash zookeeper \
 && mkdir -p /workspace /output /opt/logextract \
 && chown zookeeper:zookeeper /workspace /output /opt/logextract
USER zookeeper
ENV MAVEN_OPTS="-Xmx2g" \
    MAVEN_CONFIG=/home/zookeeper/.m2
WORKDIR /workspace

# Upstream sources. Only upstream files are copied here, so harness changes do not invalidate this (slow) layer.
# The whole tree is needed: the root reactor reads every module's pom.xml. The C client, the docs and the contrib
# modules are not built (zookeeper-server and the modules it depends on only).
COPY --from=upstream --chown=zookeeper:zookeeper . .

# zookeeper-server and the modules it depends on (-am: the parent and zookeeper-jute), main and test classes, installed
# into the local repository. Static checks are skipped (they are separate CI jobs and do not affect the tests).
ARG MODULE=zookeeper-server
RUN mvn -B -ntp install -pl "$MODULE" -am -DskipTests \
      -Dmaven.javadoc.skip=true -Drat.skip=true -Dcheckstyle.skip=true -Dspotbugs.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): the compile + runtime classpath of zookeeper-server is the
# application classpath (compile scope includes the "provided" Jetty, Jackson, jline, metrics and snappy jars that the
# admin server and other optional features use); test-classpath.txt records the full test classpath for reference.
# jmockit-agent.txt holds the path of the JMockit jar that upstream's argLine loads as -javaagent.
RUN set -eu; \
    for scope in compile runtime test; do \
      mvn -B -ntp -q dependency:build-classpath -pl "$MODULE" -DincludeScope=$scope \
        -Dmdep.outputFile=/tmp/cp-$scope.txt; \
    done; \
    cat /tmp/cp-compile.txt /tmp/cp-runtime.txt | tr ':' '\n' | grep -v '^$' | sort -u > /opt/logextract/app-classpath.txt; \
    tr ':' '\n' < /tmp/cp-test.txt | grep -v '^$' > /opt/logextract/test-classpath.txt; \
    echo "zookeeper-server" > /opt/logextract/app-modules.txt; \
    grep '/jmockit-1\.48\.jar$' /opt/logextract/test-classpath.txt > /opt/logextract/jmockit-agent.txt; \
    rm /tmp/cp-*.txt; \
    grep -q '/logback-classic-1\.3\.15\.jar$' /opt/logextract/app-classpath.txt; \
    grep -q '/slf4j-api-2\.0\.13\.jar$' /opt/logextract/app-classpath.txt; \
    grep -q '/zookeeper-jute-3\.9\.7\.jar$' /opt/logextract/app-classpath.txt; \
    if grep -q -e '/junit-jupiter-engine-' -e '/jmockit-' -e '/mockito-core-' /opt/logextract/app-classpath.txt; then \
      echo "test library on the application classpath" >&2; exit 1; \
    fi; \
    if grep -q '/junit-vintage-engine-' /opt/logextract/test-classpath.txt; then \
      echo "junit-vintage-engine is now on the test classpath: JUnit 4 classes would run (SCHEMA.md, Known gaps)" >&2; exit 1; \
    fi; \
    echo "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt), test classpath entries: $(wc -l < /opt/logextract/test-classpath.txt)"

# Build adjustment (SCHEMA.md, "Decisions"): zookeeper-server fixes <argLine> in its pom.xml, so -DargLine would be
# ignored. The harness appends ${logextract.argLine} to it, which run-tests.sh always sets. Fails if the line changed.
RUN set -eu; \
    line='<argLine>-Xmx512m -Dtest.junit.threads=${surefire-forkcount} -Dzookeeper.junit.threadid=${surefire.forkNumber} -javaagent:${org.jmockit:jmockit:jar}</argLine>'; \
    grep -qF -- "$line" "$MODULE/pom.xml"; \
    sed -i 's|-javaagent:${org.jmockit:jmockit:jar}</argLine>|-javaagent:${org.jmockit:jmockit:jar} ${logextract.argLine}</argLine>|' "$MODULE/pom.xml"; \
    grep -qF -- '-javaagent:${org.jmockit:jmockit:jar} ${logextract.argLine}</argLine>' "$MODULE/pom.xml"; \
    grep -qF '<surefire.version>2.22.1</surefire.version>' pom.xml; \
    grep -qF '<surefire-forkcount>8</surefire-forkcount>' pom.xml; \
    grep -qF '<reuseForks>false</reuseForks>' "$MODULE/pom.xml"; \
    if grep -q 'rerunFailingTestsCount' pom.xml "$MODULE/pom.xml"; then echo "upstream now re-runs failing tests" >&2; exit 1; fi; \
    agent=$(cat /opt/logextract/jmockit-agent.txt); \
    mvn -B -ntp -q help:effective-pom -pl "$MODULE" -Doutput=/tmp/effective-pom.xml \
      "-Dorg.jmockit:jmockit:jar=$agent" -Dlogextract.argLine=-Dlogextract.probe=1; \
    grep -o '<argLine>[^<]*</argLine>' /tmp/effective-pom.xml; \
    grep -qF -- "-javaagent:$agent -Dlogextract.probe=1</argLine>" /tmp/effective-pom.xml; \
    rm /tmp/effective-pom.xml

# Extraction tooling: test-time Logback configuration (generated from zookeeper-server's own), extractor, entrypoint,
# schema.
COPY --chown=zookeeper:zookeeper docker/make-logback-config.sh docker/run-tests.sh /opt/logextract/
RUN bash /opt/logextract/make-logback-config.sh \
      "$MODULE/src/test/resources/logback.xml" /opt/logextract/logback-extract.xml
COPY --from=extractor --chown=zookeeper:zookeeper /src/target/logextract.jar /opt/logextract/logextract.jar
COPY --chown=zookeeper:zookeeper schema/log-record.schema.json /opt/logextract/

# Surefire resolves its JUnit Platform provider only when tests run. Fetch it now (with its dependencies) so that
# containers run Maven offline even when the warm-up below is skipped.
RUN mvn -B -ntp -q dependency:get -Dartifact=org.apache.maven.surefire:surefire-junit-platform:2.22.1 \
 && mvn -B -ntp -q dependency:get -Dartifact=org.junit.platform:junit-platform-launcher:1.3.1

# Warm-up run (online): one plain unit test and one test with an embedded server. Downloads whatever else Surefire
# resolves at run time; the build fails unless both pass and the output is written. Its output and the files the tests
# left behind are removed afterwards. --build-arg WARMUP=false skips it (the image is then not checked).
ARG WARMUP=true
RUN if [ "$WARMUP" != "true" ]; then echo "warm-up skipped (WARMUP=$WARMUP)"; exit 0; fi; \
    MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_CLASSES=PathUtilsTest,SessionTest \
    bash /opt/logextract/run-tests.sh \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && grep -q '"complete": true' /tmp/warmup/run.json \
 && rm -rf /tmp/warmup "$MODULE/target/surefire-reports" "$MODULE/target/surefire" \
 && test -d "$MODULE/target/test-classes/org"

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
