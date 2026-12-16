# metastore2: survey

Size, tests and log statements of MetaStore2, measured with
[tools/count-size.py](../../tools/count-size.py) ([Step 2](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)
of the [procedure](../../PROCEDURE.md)). What reading the sources showed is in [FINDINGS.md](FINDINGS.md).

## 1. Measurement

- Upstream commit: `7c8dec28896e310937a1e5b5f4d9621edbda2f96` ([upstream.env](upstream.env)), checked out in
  `work/metastore2/src`.
- Command, from the repository root:

  ```bash
  mkdir -p data/metastore2 && python3 tools/count-size.py --json data/metastore2/count-size.json metastore2
  ```

## 2. Size per module

MetaStore2 is a single Gradle project: the tool finds one module (the repository root) and prints
only its `global` row. The columns are defined in the header of
[tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---|---|---|---|---|---|---|---|
| global | 10.3 | 649 | 63.3 | 28.7 | 4 | 106 | 85 | 942 |

## 3. Notes

- The production code counted in `main_*` is the service (`edu.kit.datamanager.metastore2`,
  `edu.kit.datamanager.entities`) and the OAI-PMH JAXB classes (`org.openarchives.oai._2`); the
  logger calls the tool matches are all in `edu.kit.datamanager.metastore2`.
- The tests log almost nothing through a logger; they write to the console instead
  (`System.out.println`, MockMvc `print()`), which `test_log` does not count.
- The application's logs also come from its runtime libraries (KIT Data Manager `repo-core` and
  `service-base`, Spring), which the tool does not measure.
- Limits of the counts: logging through `java.util.logging` (`Logger.getLogger(...).log(...)`) is
  not matched by the tool's pattern; `test_classes` counts every type declaration under `src/test`,
  including helper classes and classes whose tests are commented out, so it is larger than the
  number of classes Gradle runs; `test_methods` counts `@Test` annotations, including `@Ignore`d
  methods.

## 4. Decision

This survey was written after the harness was built.

- Chosen for the source reading: the single module `metastore2` (the whole Gradle project). The
  harness runs its tests in one Gradle test JVM ([SCHEMA.md §3](SCHEMA.md#3-process-model)).
- Left out: none; the build has no other module.
