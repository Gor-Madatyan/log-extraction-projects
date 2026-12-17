# syntax=docker/dockerfile:1
ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-21

FROM ${MAVEN_IMAGE} AS extractor
WORKDIR /src
COPY extractor/pom.xml .
COPY extractor/src src
RUN mvn -B -ntp package

FROM ${MAVEN_IMAGE} AS app
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
WORKDIR /workspace
COPY --from=upstream . .

# The checkout is a Git-free snapshot. Incrementals publishing and Git-derived versions are unused.
RUN grep -q 'git-changelist-maven-extension' .mvn/extensions.xml \
    && grep -q 'might-produce-incrementals' .mvn/maven.config \
    && rm .mvn/extensions.xml .mvn/maven.config

# test-compile runs the upstream dependency copy and JTE generation steps. Skip the parent POM's
# Git build-number lookup because the snapshot has no .git directory.
RUN --mount=type=cache,id=plugin-modernizer-maven,target=/root/.m2/repository,sharing=locked \
    mvn -B -ntp -pl plugin-modernizer-core test-compile \
      -Dspotless.check.skip=true -Denforcer.skip=true -Dmaven.buildNumber.skip=true

# Maven does not resolve the dynamically selected Surefire provider during test-compile.
# Its bootstrap launcher uses a different JUnit Platform version than the test classpath.
RUN --mount=type=cache,id=plugin-modernizer-maven,target=/root/.m2/repository,sharing=locked \
    for artifact in org.apache.maven.surefire:surefire-junit-platform:3.5.2 \
                    org.apache.maven.plugins:maven-surefire-plugin:3.5.2 \
                    org.junit.platform:junit-platform-launcher:1.9.3 \
                    org.junit.platform:junit-platform-commons:1.9.3; do \
      mvn -B -ntp -pl plugin-modernizer-core dependency:get -Dartifact="$artifact" || exit; \
    done

RUN --mount=type=cache,id=plugin-modernizer-maven,target=/root/.m2/repository,sharing=locked \
    set -eu; mkdir -p /opt/logextract; \
    for scope in compile runtime; do \
      mvn -B -ntp -pl plugin-modernizer-core dependency:build-classpath \
        -DincludeScope="$scope" -Dmdep.outputFile="/tmp/$scope-classpath.txt"; \
    done; \
    tr ':' '\n' </tmp/compile-classpath.txt >/tmp/app-classpath.txt; \
    printf '\n' >>/tmp/app-classpath.txt; \
    tr ':' '\n' </tmp/runtime-classpath.txt >>/tmp/app-classpath.txt; \
    sort -u /tmp/app-classpath.txt >/opt/logextract/app-classpath.txt; \
    mvn -B -ntp -pl plugin-modernizer-core dependency:tree; \
    mvn -B -ntp -pl plugin-modernizer-core dependency:build-classpath \
      -DincludeScope=test -Dmdep.outputFile=/opt/logextract/test-classpath.txt; \
    printf '%s\n' plugin-modernizer-core > /opt/logextract/app-modules.txt

# OpenRewrite resolves the POMs in recipe fixtures separately from Maven's own project model.
COPY docker/recipe-artifacts.txt docker/preload-recipe-poms.sh /tmp/
RUN --mount=type=cache,id=plugin-modernizer-maven,target=/root/.m2/repository,sharing=locked \
    bash /tmp/preload-recipe-poms.sh /tmp/recipe-artifacts.txt

# Materialize the build cache into the image for offline runs. Keep its path equal to the recorded classpaths.
RUN --mount=type=cache,id=plugin-modernizer-maven,target=/tmp/maven-cache,sharing=locked \
    mkdir -p /root/.m2/repository && cp -a /tmp/maven-cache/. /root/.m2/repository/

FROM app
COPY --from=extractor /src/target/logextract.jar /opt/logextract/
COPY docker/ /opt/logextract/
COPY schema/log-record.schema.json /opt/logextract/
ARG GIT_COMMIT
ENV GIT_COMMIT=${GIT_COMMIT}
VOLUME ["/output"]
ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]
