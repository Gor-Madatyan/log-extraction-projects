# Case 1: KBStructureManager (dm-ai)

The mutants of `KBStructureManager.buildStructure`, run with the test
`KBStructureManagerCoverageTest.testPersonWithoutContributions_WarnPathAndStillProcessed`. The general procedure is in
[method.md](../../method.md); this file holds what is specific to the case. The mutants are listed in the
[index](../README.md).

A mutant file holds the facts of the run: the change, the test result and the log records that differ. The sections of the
[template](../../method.md#9-explain-a-mutant) that explain the run are left out. In these files, `<tempDir>` stands for the temporary
directory of the test, whose name differs in every run, and leading spaces of log messages are omitted.

## 1. How the mutants were made and run

**PIT.** The project is built with Gradle and the test is a JUnit 5 test. This init script adds a task that runs the
command-line entry point of PIT on the test runtime classpath:

```groovy
// PIT_TARGET_CLASSES and PIT_TARGET_TESTS come from the environment
allprojects {
    if (project.path != ':dmtools-core') return
    plugins.withId('java') {
        def tool = configurations.create('pitestTool')
        repositories { mavenCentral() }
        dependencies {
            pitestTool 'org.pitest:pitest-command-line:1.31.0'
            pitestTool 'org.pitest:pitest-junit5-plugin:1.2.3'
        }
        tasks.register('pitRun', JavaExec) {
            dependsOn 'testClasses'
            classpath = tool
            mainClass = 'org.pitest.mutationtest.commandline.MutationCoverageReport'
            doFirst {
                def cp = sourceSets.test.runtimeClasspath.files.findAll { it.exists() }*.absolutePath.join(',')
                args '--reportDir', '/pit-out', '--targetClasses', System.getenv('PIT_TARGET_CLASSES'),
                     '--targetTests', System.getenv('PIT_TARGET_TESTS'),
                     '--sourceDirs', file('src/main/java').absolutePath, '--classPath', cp,
                     '--outputFormats', 'XML,HTML', '--threads', '2', '--timestampedReports', 'false'
            }
        }
    }
}
```

It runs in a throwaway container from the harness image, with `/pit-out` mounted for the reports:

```bash
./gradlew --no-daemon --console=plain -I /scripts/pit.init.gradle :dmtools-core:pitRun
```

`PIT_TARGET_CLASSES` is `com.github.istin.dmtools.common.kb.utils.KBStructureManager`. PIT runs twice:

- for the whole test class `KBStructureManagerCoverageTest`;
- for the chosen test alone. The option `--includedTestMethods` does not isolate the test here: other tests of the class
  still appear in the run, and mutants end with `RUN_ERROR`. Instead, a throwaway class that holds only the fields, the
  `setUp` method and the chosen test is copied into the test sources inside the container.

**Recompile.** The mutant is compiled inside the container, in `/dm.ai/dmtools-core`, over the classes of the image:

```bash
javac -g -nowarn -proc:none -source 17 -target 17 -encoding UTF-8 \
  -cp "build/classes/java/main:$(paste -sd: /opt/logextract/app-classpath.txt)" -d build/classes/java/main \
  src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java
```

Compiled this way, the unmutated file gives class files identical to those of the image.

**Probe.** There is none.

## 2. How the mutants were chosen

The rule is the default of the method: all mutants of `KBStructureManager` that the chosen test reaches, which are those
without the status `NO_COVERAGE` in the PIT run for that test alone. They are in `buildStructure`, in
`updateTopicStatistics` and `recalculateTopicContributionsFromFiles`, which it calls, and in the lambdas of these methods.

Left out are the mutants of the class that the test does not reach. The classes that `KBStructureManager` calls were not
mutated.

## 3. Run data and missing evidence

The run data is in `data/poc-mutants/1-dm-ai-kb-structure-manager/`, in the layout of the
[method](../../method.md#where-the-data-goes). The PIT reports are in `pit/class/` and `pit/single/`.

Missing evidence: the result of the code is known only where the test fails. Where it passes, it is not yet checked.
