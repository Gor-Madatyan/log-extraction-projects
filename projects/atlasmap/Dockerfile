# syntax=docker/dockerfile:1
#
# AtlasMap test-log extraction image (LogPath log-record standard 1.0.0, extension atlasmap/1.0.0).
# Build from the repository root:
#   docker build -f log-extraction/Dockerfile -t atlasmap-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
# Run (whole suite, or TEST_CLASSES=... for a selection):
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=DefaultAtlasContextTest atlasmap-test-logs
# See log-extraction/USAGE.md.
#
# JDK 17, as AtlasMap's CI (AtlasMap compiles for Java 8).
ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-17

# ---------------------------------------------------------------- extractor jar
FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY log-extraction/extractor/pom.xml .
RUN mvn -B -ntp -q dependency:go-offline || true
COPY log-extraction/extractor/src src
RUN mvn -B -ntp -q package

# ---------------------------------------------------------------- application + dependencies
FROM ${MAVEN_IMAGE}
ENV MAVEN_OPTS="-Xmx768m"
WORKDIR /workspace

# The web UI (ui/, TypeScript) is not built: it needs Node/Yarn and only provides static files that standalone and
# mock-embedded copy into their jars. Empty stand-ins of its two zip artifacts are installed instead.
RUN mkdir -p /tmp/uistub && echo '<html><body>AtlasMap UI not built (log extraction image)</body></html>' \
      > /tmp/uistub/index.html \
 && cd /tmp/uistub && jar cf /tmp/ui-stub.zip index.html \
 && for c in standalone mock-embedded; do \
      mvn -B -ntp -q install:install-file -Dfile=/tmp/ui-stub.zip -DgroupId=io.atlasmap -DartifactId=atlasmap-ui \
        -Dversion=2.6.0-SNAPSHOT -Dpackaging=zip -Dclassifier=$c -DgeneratePom=true; \
    done \
 && rm -rf /tmp/uistub /tmp/ui-stub.zip

# Sources, with the two build-configuration changes of patch-build.sh (forkCount 1; JUnit 4 tests of camel on the
# JUnit Platform). Main and test classes are compiled and installed once; tests then run with `mvn surefire:test`.
# log-extraction/ is left out so that harness changes do not invalidate this (slow) layer.
COPY --exclude=log-extraction . .
COPY log-extraction/docker/patch-build.sh /opt/logextract/patch-build.sh
ARG TEST_MODULES="lib/model,lib/expression,lib/core,lib/service,lib/modules/java/model,lib/modules/java/core,lib/modules/java/core-test,lib/modules/java/module,lib/modules/java/service,lib/modules/json/model,lib/modules/json/core,lib/modules/json/module,lib/modules/json/service,lib/modules/xml/model,lib/modules/xml/core,lib/modules/xml/module,lib/modules/xml/service,lib/modules/csv/core,lib/modules/csv/module,lib/modules/csv/service,lib/modules/dfdl/module,lib/modules/dfdl/service,lib/itests/core,lib/itests/reference-mappings,lib/itests/validation-mappings,atlasmap-maven-plugin/tests,camel,kafka-smt,standalone,mock-embedded"
RUN bash /opt/logextract/patch-build.sh /workspace \
 && mvn -B -ntp install -pl "$TEST_MODULES" -am -DskipTests \
      -Dlicense.skip=true -Dcheckstyle.skip=true -Dmaven.javadoc.skip=true -Dmaven.source.skip=true

# Origin rules (SCHEMA.md, "Which file a record goes to"): the AtlasMap production modules, and the union of their
# compile + runtime (incl. provided) classpaths. Test fixtures (test models, itests, plugin tests) are not production.
RUN set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -q dependency:build-classpath -pl "$TEST_MODULES" -am -DincludeScope=$scope \
        -Dmdep.outputFile=target/logextract-cp-$scope.txt; \
    done; \
    : > /opt/logextract/app-modules.txt; : > /tmp/cp.txt; \
    for f in $(find . -path '*/target/logextract-cp-compile.txt' -not -path './log-extraction/*'); do \
      dir=${f%/target/*}; \
      aid=$(awk '/<\/parent>/{p=1} p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$dir/pom.xml"); \
      case "$aid" in *-test-model|*-core-test|*itests*|*-tests) continue ;; esac; \
      echo "$aid" >> /opt/logextract/app-modules.txt; \
      cat "$dir"/target/logextract-cp-*.txt | tr ':' '\n' >> /tmp/cp.txt; \
    done; \
    grep -v '^$' /tmp/cp.txt | sort -u > /opt/logextract/app-classpath.txt; \
    sort -u -o /opt/logextract/app-modules.txt /opt/logextract/app-modules.txt; \
    find . -path '*/target/logextract-cp-*.txt' -delete; rm /tmp/cp.txt; \
    echo "production modules: $(wc -l < /opt/logextract/app-modules.txt), app classpath entries: $(wc -l < /opt/logextract/app-classpath.txt)"

# SLF4J bindings used by SLF4J_BINDING_FIX (same Log4j version as AtlasMap; slf4j 1.7.36 = Spring Boot 2.7's).
RUN set -eu; for a in org.apache.logging.log4j:log4j-api:2.19.0 org.apache.logging.log4j:log4j-core:2.19.0 \
      org.apache.logging.log4j:log4j-slf4j2-impl:2.19.0 org.slf4j:slf4j-api:1.7.36 org.slf4j:jul-to-slf4j:1.7.36; do \
      mvn -B -ntp -q dependency:copy -Dartifact=$a -DoutputDirectory=/opt/logextract/lib; \
    done; ls /opt/logextract/lib

# Extraction tooling.
COPY --from=extractor /src/target/logextract.jar /opt/logextract/logextract.jar
COPY log-extraction/docker/log4j2-extract.xml log-extraction/docker/logback-extract.xml \
     log-extraction/docker/run-tests.sh /opt/logextract/
COPY log-extraction/schema/log-record.schema.json /opt/logextract/

# Warm-up run (online) so that Surefire's JUnit Platform provider and launcher versions (1.9.2 for most modules,
# 1.8.2 for the Spring Boot ones) are in the local repository; containers then run Maven offline. The two
# atlasmap-maven-plugin tests start a nested Maven build (maven-verifier) that resolves the plugin's own dependencies:
# running them here puts those in the image too. Exit code 0 or 1 (tests ran, logs complete) is accepted; 2 / 3 fail
# the build.
RUN MAVEN_OFFLINE=false OUTPUT_DIR=/tmp/warmup \
    TEST_CLASSES=AtlasPathTest,RestTest,AtlasMapComponentTest,GenerateInspectionsMojoTest,GenerateFieldActionsMojoTest \
    bash /opt/logextract/run-tests.sh; rc=$?; [ "$rc" -le 1 ] \
 && test -s /tmp/warmup/app-logs.jsonl && test -s /tmp/warmup/run.json \
 && rm -rf /tmp/warmup && find /workspace -type d -name surefire-reports -prune -exec rm -rf {} + \
 && mvn -B -ntp -o -q test-compile -pl atlasmap-maven-plugin/tests -Dlicense.skip=true -Dcheckstyle.skip=true \
 && test -d /workspace/atlasmap-maven-plugin/tests/target/test-classes/io
# (The plugin tests' nested build runs "mvn clean" on their own module; test-compile restores its classes.)

# Commit of the system under test, recorded in run.json (git_commit). .git is not in the build context.
ARG GIT_COMMIT=
ENV GIT_COMMIT=${GIT_COMMIT}

VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
