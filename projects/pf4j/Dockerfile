# syntax=docker/dockerfile:1.7
#
# pf4j test runner with structured log capture.
#
# Build (from the repository root):
#   docker build -f log-extraction/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse HEAD) -t pf4j-test-logs .
# Run the whole suite / selected classes:
#   docker run --rm -v "$PWD/test-logs:/logs" pf4j-test-logs
#   docker run --rm -v "$PWD/test-logs:/logs" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
#
# Output: /logs/app-logs.jsonl and /logs/harness-logs.jsonl (schema: /workspace/schema/log-record.schema.json)

# ---------------------------------------------------------------------------------------------------------------
FROM maven:3.9.9-eclipse-temurin-17 AS build

WORKDIR /src
COPY . .

# 1. pf4j: main classes, test classes and the packaged jar (MultiReleaseJarIT inspects the jar)
# 2. every test-scope dependency, without slf4j-simple: the capture provider takes its place
# 3. the capture layer and the JUnit Platform launcher it needs
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl pf4j -am package \
        -DskipTests -Djacoco.skip=true -Djavadoc.disabled=true -Dsource.disabled=true \
 && mvn -B -q -pl pf4j org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
        -DincludeScope=test -DexcludeArtifactIds=slf4j-simple -DoutputDirectory=/dist/lib \
 && mvn -B -q -f log-extraction/capture/pom.xml package \
        org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
        -DincludeScope=runtime -DoutputDirectory=/dist/lib \
 && cp log-extraction/capture/target/log-capture.jar /dist/lib/ \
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
ENV GIT_COMMIT=${GIT_COMMIT} \
    PROJECT_NAME=pf4j \
    TEST_CLASSES="" \
    LOG_OUTPUT_DIR=/logs \
    LOG_LEVEL=DEBUG \
    LOG_ECHO=false \
    JAVA_OPTS=""

COPY --from=build /dist/ /workspace/
RUN chmod +x /workspace/run-tests.sh && mkdir -p /logs

# same working directory Surefire uses: the module's base directory
WORKDIR /workspace/pf4j
VOLUME /logs

ENTRYPOINT ["/workspace/run-tests.sh"]
