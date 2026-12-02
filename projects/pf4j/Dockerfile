# syntax=docker/dockerfile:1.7
#
# pf4j test runner with structured log capture (LogPath log-record standard 1.0.0, extension pf4j/1.0.0).
#
# Build (from the repository root):
#   docker build -f log-extraction/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse HEAD) -t pf4j-test-logs .
# Run the whole suite / selected classes:
#   docker run --rm -v "$PWD/out:/output" pf4j-test-logs
#   docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
#
# Output: /output/app-logs.jsonl, /output/harness-logs.jsonl and /output/run.json
# (extension schema: /workspace/schema/log-record.schema.json)

# ---------------------------------------------------------------------------------------------------------------
FROM maven:3.9.9-eclipse-temurin-17 AS build

WORKDIR /src
COPY . .

# 1. pf4j: main classes, test classes and the packaged jar (MultiReleaseJarIT inspects the jar)
# 2. dependencies, split by where they are on pf4j's classpath, which decides origin.category:
#    lib/app  = pf4j's runtime dependencies (app_library, logged to app-logs.jsonl)
#    lib/test = test-only dependencies, without slf4j-simple: the capture provider takes its place (test_library)
# 3. the capture layer (lib/harness) and the JUnit Platform launcher it needs (lib/test)
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl pf4j -am package \
        -DskipTests -Djacoco.skip=true -Djavadoc.disabled=true -Dsource.disabled=true \
 && mvn -B -q -pl pf4j org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
        -DincludeScope=runtime -DoutputDirectory=/dist/lib/app \
 && mvn -B -q -pl pf4j org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
        -DincludeScope=test -DexcludeArtifactIds=slf4j-simple -DoutputDirectory=/dist/lib/test \
 && for jar in /dist/lib/app/*.jar; do rm -f "/dist/lib/test/$(basename "$jar")"; done \
 && mvn -B -q -f log-extraction/capture/pom.xml package \
        org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
        -DincludeScope=runtime -DoutputDirectory=/dist/lib/test \
 && mkdir -p /dist/lib/harness \
 && cp log-extraction/capture/target/log-capture.jar /dist/lib/harness/ \
 && mkdir -p /dist/pf4j/target \
 && cp -r pf4j/target/classes pf4j/target/test-classes /dist/pf4j/target/ \
 && cp "$(find pf4j/target -maxdepth 1 -name 'pf4j-*.jar' ! -name '*-tests.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar')" /dist/pf4j/target/pf4j.jar \
 && cp -r log-extraction/schema /dist/schema \
 && cp log-extraction/run-tests.sh /dist/run-tests.sh \
 && echo "PROJECT_VERSION=$(mvn -B -q -f pf4j/pom.xml help:evaluate -Dexpression=project.version -DforceStdout)" > /dist/build-info.env

# ---------------------------------------------------------------------------------------------------------------
# A JDK, not a JRE: some tests compile sources at runtime through javax.tools.
FROM eclipse-temurin:17-jdk

ARG GIT_COMMIT=""
# standard variables (log-record-standard/README.md, section 11), then pf4j-specific ones
ENV GIT_COMMIT=${GIT_COMMIT} \
    TEST_CLASSES="" \
    TEST_SCOPE=all \
    OUTPUT_DIR=/output \
    RUN_LABEL="" \
    LOG_LEVEL=DEBUG \
    CAPTURE_CONSOLE=true \
    MAX_STACK_DEPTH=0 \
    RUNTIME_OPTS="" \
    LOG_ECHO=false \
    PROJECT_NAME=pf4j \
    PROJECT_MODULE=pf4j

COPY --from=build /dist/ /workspace/
RUN chmod +x /workspace/run-tests.sh && mkdir -p /output

# same working directory Surefire uses: the module's base directory
WORKDIR /workspace/pf4j
VOLUME /output

ENTRYPOINT ["/workspace/run-tests.sh"]
