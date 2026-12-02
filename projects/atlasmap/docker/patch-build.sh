#!/usr/bin/env bash
# Build-configuration changes applied to the copy of AtlasMap inside the image only (never to the repository).
# No production or test source file is changed. See projects/atlasmap/SCHEMA.md, "Decisions".
#
#  1. parent/pom.xml: Surefire forkCount 2 -> 1. AtlasMap runs two test JVMs of a module at the same time and splits the
#     test classes between them at random. With one fork per module, test JVMs run one after another (process model
#     of the LogPath standard) and every run puts the same classes in the same JVM, so logs are comparable across
#     runs. reuseForks stays true: one JVM per module, as before.
#  2. camel/pom.xml: add junit-vintage-engine (test scope). camel's tests are JUnit 4 (camel-test-spring) and
#     Surefire runs them with its JUnit 4 provider, which has no test listener hook. With the vintage engine on the
#     test classpath Surefire uses the JUnit Platform provider, so the same tests run through the JUnit Platform and
#     get sessions and lifecycle events like every other module.
set -euo pipefail
cd "${1:-/workspace}"

grep -q '<forkCount>2</forkCount>' parent/pom.xml
sed -i 's#<forkCount>2</forkCount>#<forkCount>1</forkCount>#' parent/pom.xml

if ! grep -q 'junit-vintage-engine' camel/pom.xml; then
  perl -0pi -e 's#(\s*<dependency>\s*<groupId>org\.apache\.camel</groupId>\s*<artifactId>camel-test-spring</artifactId>)#\n    <dependency>\n      <!-- logextract: run the JUnit 4 tests on the JUnit Platform -->\n      <groupId>org.junit.vintage</groupId>\n      <artifactId>junit-vintage-engine</artifactId>\n      <version>\${junit-jupiter.version}</version>\n      <scope>test</scope>\n    </dependency>$1#' camel/pom.xml
fi
grep -q 'junit-vintage-engine' camel/pom.xml
echo "[logextract] build patches applied: forkCount=1, camel junit-vintage-engine"
