# syntax=docker/dockerfile:1
#
# Apache Hadoop (HDFS) test-log extraction image (LogPath log-record standard 1.0.0, extension hadoop/1.0.0).
# Build (from log-extraction-projects/):
#   tools/build.sh hadoop
# Run (TEST_CLASSES=... for a selection; empty = the whole hadoop-hdfs suite, several hours):
#   docker run --rm -v "$PWD/data/hadoop/out:/output" -e TEST_CLASSES=TestDFSUtil hadoop-test-logs
# See USAGE.md.
#
# JDK 17, as Hadoop's CI (dev-support/jenkins.sh, BUILDING.txt); Maven 3.9.11 as BUILDING.txt requires.
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-17

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}

# Tests run as an ordinary user (uid 1000): several HDFS permission tests behave differently as root. The base image's
# "ubuntu" user holds uid 1000 and is removed first.
RUN (userdel -r ubuntu 2>/dev/null || true) \
 && useradd -m -u 1000 -s /bin/bash hadoop \
 && mkdir -p /workspace /output /opt/logextract \
 && chown hadoop:hadoop /workspace /output /opt/logextract
USER hadoop
ENV MAVEN_OPTS="-Xmx2g" \
    MAVEN_CONFIG=/home/hadoop/.m2
WORKDIR /workspace

# Upstream sources. Only upstream files are copied here, so harness changes do not invalidate this (slow) layer.
# The whole tree is needed: the root reactor reads every module's pom.xml.
COPY --from=upstream --chown=hadoop:hadoop . .

# hadoop-hdfs and the modules it depends on (-am), main and test classes, installed into the local repository
# (test jars such as hadoop-common-tests included). No native code (no -Pnative), as Hadoop's default build.
ARG MODULE=hadoop-hdfs-project/hadoop-hdfs
RUN mvn -B -ntp install -pl "$MODULE" -am -DskipTests \
      -Dmaven.javadoc.skip=true -Drat.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): the compile + runtime classpath of hadoop-hdfs is the
# application classpath (hadoop-common and its dependencies are "provided" for hadoop-hdfs, hence compile scope);
# test-classpath.txt records the full test classpath for reference. upstream-argline.txt holds the resolved value of
# ${maven-surefire-plugin.argLine}, which run-tests.sh extends with the harness options.
RUN set -eu; \
    for scope in compile runtime test; do \
      mvn -B -ntp -q dependency:build-classpath -pl "$MODULE" -DincludeScope=$scope \
        -Dmdep.outputFile=/tmp/cp-$scope.txt; \
    done; \
    cat /tmp/cp-compile.txt /tmp/cp-runtime.txt | tr ':' '\n' | grep -v '^$' | sort -u > /opt/logextract/app-classpath.txt; \
    tr ':' '\n' < /tmp/cp-test.txt | grep -v '^$' > /opt/logextract/test-classpath.txt; \
    echo "hadoop-hdfs" > /opt/logextract/app-modules.txt; \
    mvn -B -ntp -q help:evaluate -pl "$MODULE" -Dexpression=maven-surefire-plugin.argLine -DforceStdout \
      | tr -s ' \t\n' ' ' | sed -e 's/^ //' -e 's/ $//' > /opt/logextract/upstream-argline.txt; \
    grep -q -- '-Xmx4096m' /opt/logextract/upstream-argline.txt; \
    grep -q -- '--add-opens=java.base/java.lang=ALL-UNNAMED' /opt/logextract/upstream-argline.txt; \
    rm /tmp/cp-*.txt; \
    grep -q '/reload4j-1.2.22.jar$' /opt/logextract/app-classpath.txt; \
    grep -q '/slf4j-reload4j-1.7.36.jar$' /opt/logextract/test-classpath.txt; \
    echo "app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt), test classpath entries: $(wc -l < /opt/logextract/test-classpath.txt)"; \
    echo "upstream argLine: $(cat /opt/logextract/upstream-argline.txt)"

# Extraction tooling: test-time log4j configuration (generated from hadoop-hdfs's own), extractor, entrypoint, schema.
COPY --chown=hadoop:hadoop docker/make-log4j-config.sh docker/run-tests.sh /opt/logextract/
RUN bash /opt/logextract/make-log4j-config.sh \
      "$MODULE/src/test/resources/log4j.properties" /opt/logextract/log4j-extract.properties
COPY --from=extractor --chown=hadoop:hadoop /src/target/logextract.jar /opt/logextract/logextract.jar
COPY --chown=hadoop:hadoop schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider is in the local repository; containers then run
# Maven offline. Two small classes: one plain unit test, one MiniDFSCluster test. The build fails unless both pass and
# the output is written. Its output and the files the tests left behind are removed afterwards.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup TEST_CLASSES=TestDFSUtil,TestHdfsAdmin \
    bash /opt/logextract/run-tests.sh \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && grep -q '"complete": true' /tmp/warmup/run.json \
 && rm -rf /tmp/warmup "$MODULE/target/surefire-reports" \
 && for d in test test-dir log tmp; do \
      if [ -d "$MODULE/target/$d" ]; then find "$MODULE/target/$d" -mindepth 1 -maxdepth 1 -exec rm -rf {} +; fi; \
    done \
 && test -d "$MODULE/target/test-classes/org"

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
