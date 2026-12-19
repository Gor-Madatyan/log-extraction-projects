# Logs, methods under test and test code for the three candidate tests

Logs are from `data/<project>/runs/run-1/app-logs.jsonl` (test body, test thread). `jsonl line` is the line in that file. Runs 2 and 3 have identical records (compared message by message). Whitespace in messages is collapsed; messages over 220 chars are cut (marked …).


## 1. dm-ai — KBStructureManagerCoverageTest.testPersonWithoutContributions_WarnPathAndStillProcessed

**Test:** `work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java` lines 255-299

**Test code:**

```java
  255      @Test
  256      void testPersonWithoutContributions_WarnPathAndStillProcessed() throws Exception {
  257          // GIVEN: An existing person directory with a profile but no Q/A/N files
  258          Path personDir = tempDir.resolve("people/Ivan_Tarasevich");
  259          Files.createDirectories(personDir);
  260          Files.writeString(personDir.resolve("Ivan_Tarasevich.md"),
  261                  "---\nid: Ivan_Tarasevich\nname: Ivan Tarasevich\ntype: person\n"
  262                          + "sources:\n  - old_session\nquestionsAsked: 0\nanswersProvided: 0\nnotesContributed: 0\n"
  263                          + "---\n\n# Ivan Tarasevich\n");
  264  
  265          // GIVEN: Current analysis only involves Alice
  266          AnalysisResult analysis = new AnalysisResult();
  267          Question q = new Question();
  268          q.setId("q_1");
  269          q.setAuthor("Alice");
  270          q.setArea("ai");
  271          q.setTopics(Arrays.asList("topic1"));
  272          q.setDate("2025-10-24T10:00:00Z");
  273          analysis.setQuestions(Arrays.asList(q));
  274          analysis.setAnswers(Arrays.asList());
  275          analysis.setNotes(Arrays.asList());
  276  
  277          // GIVEN: Non-empty provided contributions so the merge path runs
  278          Map<String, PersonContributions> provided = new HashMap<>();
  279          PersonContributions aliceContribs = new PersonContributions();
  280          aliceContribs.getQuestions().add(
  281                  new PersonContributions.ContributionItem("q_0001", "topic1", "2025-10-24T10:00:00Z"));
  282          provided.put("Alice", aliceContribs);
  283  
  284          // WHEN
  285          structureManager.buildStructure(analysis, tempDir, "session_2", provided, logger);
  286  
  287          // THEN: Ivan's profile still exists and Alice's profile was built
  288          assertTrue(Files.exists(personDir.resolve("Ivan_Tarasevich.md")),
  289                  "Existing profile of person without contributions should remain");
  290          Path aliceProfile = tempDir.resolve("people/Alice/Alice.md");
  291          assertTrue(Files.exists(aliceProfile), "Alice's profile should be built");
  292          String aliceContent = Files.readString(aliceProfile);
  293          assertTrue(aliceContent.contains("q_0001"), "Alice should have her question");
  294  
  295          // THEN: Ivan was processed without a source added (not part of current analysis)
  296          String ivanContent = Files.readString(personDir.resolve("Ivan_Tarasevich.md"));
  297          assertFalse(ivanContent.contains("session_2"),
  298                  "Person not in current analysis should not get the new source");
  299      }
```

**Where the log records come from** (classified by the logger call site `class.method`; the harness records no stack, so setup is told apart by what the test runs before the call):

- `S` setup, outside the call under test: **0** — none: the test body logs nothing before it calls buildStructure
- `O` logged by the entry method `KBStructureManager.buildStructure` itself: **13**
- `H` logged by other methods of `KBStructureManager` (helpers the entry method calls): **1**
  - `updateTopicStatistics` 1
- `D` logged by deeper calls in other classes: **7**
  - `KBContextLoader` 2, `KBStructureBuilder` 2, `PersonStatsCollector` 2, `KBIdMapper` 1
- total: 21

**Method(s) under test** (source, file line numbers on the left):

`work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java:37` — buildStructure(...)  — called by the test at its line 285

```java
   37      public void buildStructure(AnalysisResult analysisResult,
   38                                 Path outputPath,
   39                                 String sourceName,
   40                                 Map<String, PersonContributions> personContributions,
   41                                 Logger logger) throws Exception {
   42          // Map temporary IDs (q_1, a_1, n_1) to permanent IDs (q_0001, a_0001, n_0001)
   43          KBContext idMappingContext = contextLoader.loadKBContext(outputPath);
   44          KBIdMapper idMapper = new KBIdMapper();
   45          idMapper.mapAndUpdateIds(analysisResult, idMappingContext);
   46          
   47          // CRITICAL: Collect person contributions AFTER ID mapping
   48          // This ensures we use permanent IDs (q_0001) not temporary IDs (q_1)
   49          if (personContributions == null) {
   50              personContributions = collectPersonContributionsFromAnalysis(analysisResult);
   51              if (logger != null) {
   52                  logger.info("Collected contributions for {} people from current analysis (after ID mapping)", personContributions.size());
   53                  if (!personContributions.isEmpty()) {
   54                      logger.debug("Person contributions collected: {}", personContributions.keySet());
   55                      for (Map.Entry<String, PersonContributions> entry : personContributions.entrySet()) {
   56                          logger.debug("  - {}: Q={}, A={}, N={}", entry.getKey(), 
   57                              entry.getValue().getQuestions().size(),
   58                              entry.getValue().getAnswers().size(),
   59                              entry.getValue().getNotes().size());
   60                      }
   61                  }
   62              }
   63          }
   64          
   65          // Build answers first
   66          for (Answer answer : analysisResult.getAnswers()) {
   67              structureBuilder.buildAnswerFile(answer, outputPath, sourceName);
   68          }
   69  
   70          // Build questions with references
   71          for (Question question : analysisResult.getQuestions()) {
   72              structureBuilder.buildQuestionFile(question, outputPath, sourceName, analysisResult);
   73          }
   74  
   75          // Build notes
   76          for (Note note : analysisResult.getNotes()) {
   77              structureBuilder.buildNoteFile(note, outputPath, sourceName);
   78          }
   79  
   80          // Build topic & area structures
   81          structureBuilder.buildTopicFiles(analysisResult, outputPath, sourceName);
   82          structureBuilder.buildAreaStructure(analysisResult, outputPath, sourceName);
   83  
   84          // Track which people have contributions from the current analysis
   85          Set<String> peopleFromCurrentAnalysis = new HashSet<>();
   86          if (analysisResult.getQuestions() != null) {
   87              analysisResult.getQuestions().forEach(q -> {
   88                  if (q.getAuthor() != null) {
   89                      peopleFromCurrentAnalysis.add(structureBuilder.normalizePersonName(q.getAuthor()));
   90                  }
   91              });
   92          }
   93          if (analysisResult.getAnswers() != null) {
   94              analysisResult.getAnswers().forEach(a -> {
   95                  if (a.getAuthor() != null) {
   96                      peopleFromCurrentAnalysis.add(structureBuilder.normalizePersonName(a.getAuthor()));
   97                  }
   98              });
   99          }
  100          if (analysisResult.getNotes() != null) {
  101              analysisResult.getNotes().forEach(n -> {
  102                  if (n.getAuthor() != null) {
  103                      peopleFromCurrentAnalysis.add(structureBuilder.normalizePersonName(n.getAuthor()));
  104                  }
  105              });
  106          }
  107          
  108          if (logger != null && !peopleFromCurrentAnalysis.isEmpty()) {
  109              logger.debug("People from current analysis ({}): {}", peopleFromCurrentAnalysis.size(), peopleFromCurrentAnalysis);
  110          }
  111  
  112          Map<String, PersonStatsCollector.PersonStats> personStats;
  113          Map<String, PersonContributions> contributions;
  114  
  115          if (personContributions != null && !personContributions.isEmpty()) {
  116              // Reload context after creating files to get updated question/answer/note lists
  117              KBContext context = contextLoader.loadKBContext(outputPath);
  118              personStats = new HashMap<>();
  119              for (String person : context.getExistingPeople()) {
  120                  // Normalize person name to match peopleFromCurrentAnalysis format
  121                  String normalizedPerson = structureBuilder.normalizePersonName(person);
  122                  personStats.putIfAbsent(normalizedPerson, new PersonStatsCollector.PersonStats());
  123              }
  124              
  125              // IMPORTANT: Also add people from current analysis (personContributions)
  126              // On first run, context.getExistingPeople() is empty, so we need to add people from current analysis
  127              for (String person : personContributions.keySet()) {
  128                  personStats.putIfAbsent(person, new PersonStatsCollector.PersonStats());
  129              }
  130  
  131              Map<String, List<KBContext.QuestionSummary>> questionsByPerson = new HashMap<>();
  132              for (KBContext.QuestionSummary summary : context.getExistingQuestions()) {
  133                  String author = summary.getAuthor();
  134                  if (author != null) {
  135                      // Normalize author name using the same method as peopleFromCurrentAnalysis
  136                      String normalizedAuthor = structureBuilder.normalizePersonName(author);
  137                      questionsByPerson.computeIfAbsent(normalizedAuthor, key -> new ArrayList<>()).add(summary);
  138                  }
  139              }
  140  
  141              for (Map.Entry<String, PersonStatsCollector.PersonStats> entry : personStats.entrySet()) {
  142                  PersonStatsCollector.PersonStats stats = entry.getValue();
  143                  List<KBContext.QuestionSummary> authoredQuestions = questionsByPerson.get(entry.getKey());
  144                  if (authoredQuestions != null) {
  145                      stats.questions = (int) authoredQuestions.stream()
  146                              .map(KBContext.QuestionSummary::getId)
  147                              .filter(id -> Files.exists(outputPath.resolve("questions").resolve(id + ".md")))
  148                              .count();
  149                  }
  150              }
  151  
  152              // CRITICAL: Merge personContributions from current analysis with existing contributions from files
  153              // Otherwise, contributions from previous sessions will be lost
  154              Map<String, PersonContributions> existingContributions = statsCollector.collectPersonContributionsFromFiles(outputPath);
  155              contributions = new HashMap<>(existingContributions);
  156              
  157              // Merge new contributions into existing ones
  158              for (Map.Entry<String, PersonContributions> entry : personContributions.entrySet()) {
  159                  String person = entry.getKey();
  160                  PersonContributions newContribs = entry.getValue();
  161                  
  162                  PersonContributions merged = contributions.computeIfAbsent(person, k -> new PersonContributions());
  163                  
  164                  // Merge questions (avoid duplicates by ID)
  165                  Set<String> existingQuestionIds = merged.getQuestions().stream()
  166                      .map(PersonContributions.ContributionItem::getId)
  167                      .collect(java.util.stream.Collectors.toSet());
  168                  for (PersonContributions.ContributionItem q : newContribs.getQuestions()) {
  169                      if (!existingQuestionIds.contains(q.getId())) {
  170                          merged.getQuestions().add(q);
  171                      }
  172                  }
  173                  
  174                  // Merge answers (avoid duplicates by ID)
  175                  Set<String> existingAnswerIds = merged.getAnswers().stream()
  176                      .map(PersonContributions.ContributionItem::getId)
  177                      .collect(java.util.stream.Collectors.toSet());
  178                  for (PersonContributions.ContributionItem a : newContribs.getAnswers()) {
  179                      if (!existingAnswerIds.contains(a.getId())) {
  180                          merged.getAnswers().add(a);
  181                      }
  182                  }
  183                  
  184                  // Merge notes (avoid duplicates by ID)
  185                  Set<String> existingNoteIds = merged.getNotes().stream()
  186                      .map(PersonContributions.ContributionItem::getId)
  187                      .collect(java.util.stream.Collectors.toSet());
  188                  for (PersonContributions.ContributionItem n : newContribs.getNotes()) {
  189                      if (!existingNoteIds.contains(n.getId())) {
  190                          merged.getNotes().add(n);
  191                      }
  192                  }
  193                  
  194                  // NOTE: Topics will be recalculated from files after merge, not merged here
  195                  // because the topic counts may be incorrect (based on first topic only in some cases)
  196              }
  197              
  198              // CRITICAL: Recalculate topic contributions from ALL files (current + existing)
  199              // This ensures we count ALL topics per Q/A/N, not just the first one
  200              recalculateTopicContributionsFromFiles(contributions, outputPath);
  201              
  202              if (logger != null) {
  203                  logger.debug("Merged contributions: size={}, keys={}", contributions.size(), contributions.keySet());
  204                  for (Map.Entry<String, PersonContributions> entry : contributions.entrySet()) {
  205                      logger.debug("  - {}: Q={}, A={}, N={}", entry.getKey(),
  206                          entry.getValue().getQuestions().size(),
  207                          entry.getValue().getAnswers().size(),
  208                          entry.getValue().getNotes().size());
  209                  }
  210              }
  211  
  212              Path answersDir = outputPath.resolve("answers");
  213              Path notesDir = outputPath.resolve("notes");
  214  
  215              if (Files.exists(answersDir)) {
  216                  try (Stream<Path> files = Files.list(answersDir)) {
  217                      files.filter(Files::isRegularFile)
  218                              .forEach(path -> {
  219                                  try {
  220                                      String content = Files.readString(path);
  221                                      String author = statsCollector.extractAuthor(content);
  222                                      if (author != null) {
  223                                          // Normalize author name using the same method as peopleFromCurrentAnalysis
  224                                          String normalizedAuthor = structureBuilder.normalizePersonName(author);
  225                                          PersonStatsCollector.PersonStats stats = personStats.computeIfAbsent(normalizedAuthor, k -> new PersonStatsCollector.PersonStats());
  226                                          stats.answers++;
  227                                      }
  228                                  } catch (java.io.IOException ignored) {
  229                                  }
  230                              });
  231                  }
  232              }
  233  
  234              if (Files.exists(notesDir)) {
  235                  try (Stream<Path> files = Files.list(notesDir)) {
  236                      files.filter(Files::isRegularFile)
  237                              .forEach(path -> {
  238                                  try {
  239                                      String content = Files.readString(path);
  240                                      String author = statsCollector.extractAuthor(content);
  241                                      if (author != null) {
  242                                          // Normalize author name using the same method as peopleFromCurrentAnalysis
  243                                          String normalizedAuthor = structureBuilder.normalizePersonName(author);
  244                                          PersonStatsCollector.PersonStats stats = personStats.computeIfAbsent(normalizedAuthor, k -> new PersonStatsCollector.PersonStats());
  245                                          stats.notes++;
  246                                      }
  247                                  } catch (java.io.IOException ignored) {
  248                                  }
  249                              });
  250                  }
  251              }
  252          } else {
  253              personStats = statsCollector.collectPersonStatsFromFiles(outputPath);
  254              contributions = statsCollector.collectPersonContributionsFromFiles(outputPath);
  255          }
  256  
  257          if (logger != null) {
  258              logger.debug("personStats keys: {}", personStats.keySet());
  259              logger.debug("contributions keys: {}", contributions.keySet());
  260          }
  261          
  262          for (Map.Entry<String, PersonStatsCollector.PersonStats> entry : personStats.entrySet()) {
  263              PersonStatsCollector.PersonStats stats = entry.getValue();
  264              PersonContributions contribution = contributions.get(entry.getKey());
  265              
  266              if (logger != null) {
  267                  if (contribution != null) {
  268                      logger.debug("Person '{}': contribution found - Q={}, A={}, N={}", 
  269                          entry.getKey(), 
  270                          contribution.getQuestions().size(), 
  271                          contribution.getAnswers().size(), 
  272                          contribution.getNotes().size());
  273                  } else {
  274                      logger.warn("No contribution found for person '{}' (key in contributions: {})", 
  275                          entry.getKey(), contributions.containsKey(entry.getKey()));
  276                      logger.debug("Available contribution keys: {}", contributions.keySet());
  277                  }
  278              }
  279              
  280              // Only pass sourceName if this person has contributions from current analysis
  281              boolean inCurrentAnalysis = peopleFromCurrentAnalysis.contains(entry.getKey());
  282              String sourceToAdd = inCurrentAnalysis ? sourceName : null;
  283              
  284              if (logger != null) {
  285                  logger.debug("Processing person '{}': inCurrentAnalysis={}, sourceToAdd={}, stats=[Q:{}, A:{}, N:{}], key='{}', peopleSet contains key={}",
  286                          entry.getKey(),
  287                          inCurrentAnalysis,
  288                          sourceToAdd,
  289                          stats.questions,
  290                          stats.answers,
  291                          stats.notes,
  292                          entry.getKey(),
  293                          peopleFromCurrentAnalysis.contains(entry.getKey()));
  294                  if (!inCurrentAnalysis && entry.getKey().contains("Tarasevich")) {
  295                      logger.debug("DEBUG: peopleFromCurrentAnalysis={}", peopleFromCurrentAnalysis);
  296                      logger.debug("DEBUG: Looking for key='{}' in set", entry.getKey());
  297                  }
  298              }
  299              
  300              structureBuilder.buildPersonProfile(
  301                      entry.getKey(),
  302                      outputPath,
  303                      sourceToAdd,
  304                      stats.questions,
  305                      stats.answers,
  306                      stats.notes,
  307                      contribution
  308              );
  309          }
  310  
  311          if (logger != null) {
  312              logger.info("Built {} person profiles.", personStats.size());
  313          }
  314  
  315          updateTopicStatistics(analysisResult, outputPath, logger);
  316      }
```

**Logs produced (21 records)** — `data/dm-ai/runs/run-1/app-logs.jsonl`, session key `[engine:junit-jupiter]/[class:com.github.istin.dmtools.common.kb.utils.KBStructureManagerCoverageTest]/[method:testPersonWithoutContributions_WarnPathAndStillProcessed()]`. Letter = category above, then the line in the jsonl file.

```
  1 D L1666   INFO  KBContextLoader.loadKBContext:88 | Loaded KB context: 1 people, 0 topics, 0 questions
  2 D L1667   INFO  KBIdMapper.mapAndUpdateIds:35 | ID mapping completed: 1 temporary IDs → real IDs
  3 D L1668   INFO  KBStructureBuilder.collectFromExistingFiles:1052 | Collecting Q/A/N from existing files...
  4 D L1669   DEBUG KBStructureBuilder.collectTopicsFromFile:1116 | File q_0001.md (question): id=q_0001, topics=topic1
  5 O L1670   DEBUG KBStructureManager.buildStructure:109 | People from current analysis (1): [Alice]
  6 D L1671   INFO  KBContextLoader.loadKBContext:88 | Loaded KB context: 1 people, 1 topics, 1 questions
  7 D L1672   INFO  PersonStatsCollector.collectPersonContributionsFromFiles:159 | Collected contributions for 1 people from all KB files
  8 D L1673   INFO  PersonStatsCollector.collectPersonContributionsFromFiles:162 |  Alice: 1 questions, 0 answers, 0 notes
  9 O L1674   DEBUG KBStructureManager.buildStructure:203 | Merged contributions: size=1, keys=[Alice]
 10 O L1675   DEBUG KBStructureManager.buildStructure:205 |  - Alice: Q=1, A=0, N=0
 11 O L1676   DEBUG KBStructureManager.buildStructure:258 | personStats keys: [Alice, Ivan_Tarasevich]
 12 O L1677   DEBUG KBStructureManager.buildStructure:259 | contributions keys: [Alice]
 13 O L1678   DEBUG KBStructureManager.buildStructure:268 | Person 'Alice': contribution found - Q=1, A=0, N=0
 14 O L1679   DEBUG KBStructureManager.buildStructure:285 | Processing person 'Alice': inCurrentAnalysis=true, sourceToAdd=session_2, stats=[Q:1, A:0, N:0], key='Alice', peopleSet contains key=true
 15 O L1680   WARN  KBStructureManager.buildStructure:274 | No contribution found for person 'Ivan_Tarasevich' (key in contributions: false)
 16 O L1681   DEBUG KBStructureManager.buildStructure:276 | Available contribution keys: [Alice]
 17 O L1682   DEBUG KBStructureManager.buildStructure:285 | Processing person 'Ivan_Tarasevich': inCurrentAnalysis=false, sourceToAdd=null, stats=[Q:0, A:0, N:0], key='Ivan_Tarasevich', peopleSet contains key=false
 18 O L1683   DEBUG KBStructureManager.buildStructure:295 | DEBUG: peopleFromCurrentAnalysis=[Alice]
 19 O L1684   DEBUG KBStructureManager.buildStructure:296 | DEBUG: Looking for key='Ivan_Tarasevich' in set
 20 O L1685   INFO  KBStructureManager.buildStructure:312 | Built 2 person profiles.
 21 H L1686   INFO  KBStructureManager.updateTopicStatistics:433 | Updated statistics for 1 topics
```

## 2. openapi-generator — ExampleGeneratorTest.generateFromResponseSchemaWithAllOfCircularSchema

**Test:** `work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java` lines 399-428

**Test code:**

```java
  399      @Test
  400      public void generateFromResponseSchemaWithAllOfCircularSchema() throws Exception{
  401          OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/example_generator_test.yaml");
  402  
  403          new InlineModelResolver().flatten(openAPI);
  404  
  405          ExampleGenerator exampleGenerator = new ExampleGenerator(openAPI.getComponents().getSchemas(), openAPI);
  406          Set<String> mediaTypeKeys = new TreeSet<>();
  407          mediaTypeKeys.add("application/json");
  408          List<Map<String, String>> examples = exampleGenerator.generateFromResponseSchema(
  409                  "200",
  410                  openAPI
  411                          .getPaths()
  412                          .get("/generate_from_response_schema_with_allOf_circular_model")
  413                          .getGet()
  414                          .getResponses()
  415                          .get("200")
  416                          .getContent()
  417                          .get("application/json")
  418                          .getSchema(),
  419                  mediaTypeKeys
  420          );
  421  
  422          ObjectMapper mapper = new ObjectMapper();
  423  
  424          assertEquals(1, examples.size());
  425          assertEquals("application/json", examples.get(0).get("contentType"));
  426          assertEquals(mapper.readTree(String.format(Locale.ROOT, "{%n  \"example_schema_property_alloff_circular\" : \"example schema property allOff circular\"%n}")), mapper.readTree(examples.get(0).get("example")));
  427          assertEquals("200", examples.get(0).get("statusCode"));
  428      }
```

**Where the log records come from** (classified by the logger call site `class.method`; the harness records no stack, so setup is told apart by what the test runs before the call):

- `S` setup, outside the call under test: **17** — records 1-17 come from TestUtils.parseFlattenSpec(...) and the explicit new InlineModelResolver().flatten(openAPI), which the test runs before it calls ExampleGenerator
- `O` logged by the entry method `ExampleGenerator.generateFromResponseSchema` itself: **0**
- `H` logged by other methods of `ExampleGenerator` (helpers the entry method calls): **5**
  - `resolveModelToExample` 2, `resolvePropertyToExample` 2, `resolveAllOfSchemaProperties` 1
- `D` logged by deeper calls in other classes: **0**
- total: 22

**Method(s) under test** (source, file line numbers on the left):

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java:64` — generateFromResponseSchema(...)  — entry point called by the test

```java
   64      public List<Map<String, String>> generateFromResponseSchema(String statusCode, Schema responseSchema, Set<String> producesInfo) {
   65          List<Map<String, String>> examples = generateFromResponseSchema(responseSchema, producesInfo);
   66          if (examples == null) {
   67              return null;
   68          }
   69  
   70          for (Map<String, String> example : examples) {
   71              example.put(STATUS_CODE, statusCode);
   72          }
   73  
   74          return examples;
   75      }
```

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java:349` — resolveModelToExample(...)

```java
  349      private Object resolveModelToExample(String name, String mediaType, Schema schema, Set<String> processedModels) {
  350          if (processedModels.contains(name)) {
  351              return schema.getExample();
  352          }
  353  
  354          processedModels.add(name);
  355          Map<String, Object> values = new LinkedHashMap<>();
  356          LOGGER.debug("Resolving model '{}' to example", name);
  357          if (schema.getExample() != null) {
  358              LOGGER.debug("Using example from spec: {}", schema.getExample());
  359              return schema.getExample();
  360          } else if (schema.getProperties() != null) {
  361              LOGGER.debug("Creating example from model values");
  362              traverseSchemaProperties(mediaType, schema, processedModels, values);
  363              schema.setExample(values);
  364              return schema.getExample();
  365          } else if (ModelUtils.isAllOf(schema) || ModelUtils.isAllOfWithProperties(schema)) {
  366              LOGGER.debug("Resolving allOf model '{}' to example", name);
  367              resolveAllOfSchemaProperties(mediaType, schema, processedModels, values);
  368              schema.setExample(values);
  369              return schema.getExample();
  370          } else if (ModelUtils.isAnyOf(schema) || ModelUtils.isOneOf(schema)) {
  371              LOGGER.debug("Resolving anyOf/oneOf model '{}' using the first schema to example", name);
  372              Optional<Schema> found = ModelUtils.getInterfaces(schema)
  373                      .stream()
  374                      .filter(this::hasValidRef)
  375                      .findFirst();
  376  
  377              if (found.isEmpty()) {
  378                  return null;
  379              }
  380              return resolvePropertyToExample(name, mediaType, found.get(), processedModels);
  381          } else if (ModelUtils.isArraySchema(schema) || ModelUtils.isEnumSchema(schema)) {
  382              return resolvePropertyToExample(schema.getName(), mediaType, schema, processedModels);
  383          } else if (ModelUtils.isMapSchema(schema)) {
  384              schema.setExample(resolvePropertyToExample(name, mediaType, schema, processedModels));
  385              return schema.getExample();
  386          } else if (ModelUtils.isObjectSchema(schema)) {
  387              schema.setExample(values);
  388              return schema.getExample();
  389          } else {
  390              // TODO log an error message as the model does not have any properties
  391              return null;
  392          }
  393      }
```

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java:414` — resolveAllOfSchemaProperties(...)  — holds the circular-reference WARN (line 425)

```java
  414      private void resolveAllOfSchemaProperties(String mediaType, Schema schema, Set<String> processedModels, Map<String, Object> values) {
  415          List<Schema> interfaces = schema.getAllOf();
  416          if (interfaces == null) {
  417              return;
  418          }
  419  
  420          for (Schema composed : interfaces) {
  421              if (composed.get$ref() != null) {
  422                  String ref = ModelUtils.getSimpleRef(composed.get$ref());
  423  
  424                  if (processedModels.contains(ref)) {
  425                      LOGGER.warn("Circular reference detected in allOf for $ref: {}. Skipping.", ref);
  426                      continue;
  427                  }
  428  
  429                  Schema resolved = ModelUtils.getSchema(openAPI, ref);
  430                  if (resolved != null) {
  431                      processedModels.add(ref);
  432                      traverseSchemaProperties(mediaType, resolved, processedModels, values);
  433                      processedModels.remove(ref);
  434                  }
  435              } else {
  436                  traverseSchemaProperties(mediaType, composed, processedModels, values);
  437              }
  438          }
  439      }
```

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java:230` — resolvePropertyToExample(...)  — source of records 21 and 22

```java
  230      private Object resolvePropertyToExample(String propertyName, String mediaType, Schema property, Set<String> processedModels) {
  231          if (property == null) {
  232              LOGGER.error("Property schema shouldn't be null. Please report the issue to the openapi-generator team.");
  233              return "";
  234          }
  235          LOGGER.debug("Resolving example for property {}...", property);
  236          if (property.getExample() != null) {
  237              LOGGER.debug("Example set in openapi spec, returning example: '{}'", property.getExample().toString());
  238              // When a property is of type Date, we want to ensure that we're returning a formatted Date.
  239              // And not returning the Date object directly.
  240              if (property.getExample() instanceof Date) {
  241                  return dateFormat.format(property.getExample());
  242              }
  243              return property.getExample();
  244          } else if (ModelUtils.isBooleanSchema(property)) {
  245              Object defaultValue = property.getDefault();
  246              if (defaultValue != null) {
  247                  return defaultValue;
  248              }
  249              return Boolean.TRUE;
  250          } else if (ModelUtils.isArraySchema(property)) {
  251              Schema innerType = ModelUtils.getSchemaItems(property);
  252              if (innerType != null) {
  253                  int maxItems = null == property.getMaxItems() ? 2 : property.getMaxItems();
  254                  // cap at 5 items to avoid memory issues, but honor minItems even if it exceeds that cap
  255                  int arrayLength = Math.max(null == property.getMinItems() ? 0 : property.getMinItems(), Math.min(maxItems, 5));
  256                  Object[] objectProperties = new Object[arrayLength];
  257                  Object objProperty = resolvePropertyToExample(propertyName, mediaType, innerType, processedModels);
  258                  for (int i = 0; i < arrayLength; i++) {
  259                      objectProperties[i] = objProperty;
  260                  }
  261                  return objectProperties;
  262              }
  263          } else if (ModelUtils.isDateSchema(property)) {
  264              return "2000-01-23";
  265          } else if (ModelUtils.isDateTimeSchema(property)) {
  266              return "2000-01-23T04:56:07.000+00:00";
  267          } else if (ModelUtils.isNumberSchema(property)) {
  268              Double min = getPropertyValue(property.getMinimum());
  269              Double max = getPropertyValue(property.getMaximum());
  270              if (ModelUtils.isFloatSchema(property)) { // float
  271                  return (float) randomNumber(min, max);
  272              } else if (ModelUtils.isDoubleSchema(property)) { // decimal/double
  273                  return BigDecimal.valueOf(randomNumber(min, max));
  274              } else { // no format defined
  275                  return randomNumber(min, max);
  276              }
  277          } else if (ModelUtils.isFileSchema(property)) {
  278              return "";  // TODO
  279  
  280          } else if (ModelUtils.isIntegerSchema(property)) {
  281              Double min = getPropertyValue(property.getMinimum());
  282              Double max = getPropertyValue(property.getMaximum());
  283              if (ModelUtils.isLongSchema(property)) {
  284                  return (long) randomNumber(min, max);
  285              }
  286              return (int) randomNumber(min, max);
  287          } else if (ModelUtils.isMapSchema(property)) {
  288              Map<String, Object> mp = new HashMap<String, Object>();
  289              if (property.getName() != null) {
  290                  mp.put(property.getName(),
  291                          resolvePropertyToExample(propertyName, mediaType, ModelUtils.getAdditionalProperties(property), processedModels));
  292              } else {
  293                  mp.put("key",
  294                          resolvePropertyToExample(propertyName, mediaType, ModelUtils.getAdditionalProperties(property), processedModels));
  295              }
  296              return mp;
  297          } else if (ModelUtils.isUUIDSchema(property)) {
  298              return "046b6c7f-0b8a-43b9-b35d-6489e6daee91";
  299          } else if (ModelUtils.isURISchema(property)) {
  300              return "https://openapi-generator.tech";
  301          } else if (ModelUtils.isStringSchema(property)) {
  302              LOGGER.debug("String property");
  303              if (property.getDefault() != null) {
  304                  return String.valueOf(property.getDefault());
  305              }
  306              if (isEnumSchema(property)) {
  307                  LOGGER.debug("Enum value found: '{}'", property.getEnum().get(0));
  308                  return property.getEnum().get(0);
  309              }
  310              String format = property.getFormat();
  311              if (format != null && (URI.equals(format) || URL.equals(format))) {
  312                  LOGGER.debug("URI or URL format, without default or enum, generating random one.");
  313                  return "http://example.com/aeiou";
  314              }
  315              LOGGER.debug("No values found, using property name {} as example", propertyName);
  316              return propertyName;
  317          } else if (!StringUtils.isEmpty(property.get$ref())) { // model
  318              String simpleName = ModelUtils.getSimpleRef(property.get$ref());
  319              Schema schema = ModelUtils.getSchema(openAPI, simpleName);
  320              if (schema == null) { // couldn't find the model/schema
  321                  return "{}";
  322              }
  323              return resolveModelToExample(simpleName, mediaType, schema, processedModels);
  324  
  325          } else if (ModelUtils.isObjectSchema(property)) {
  326              return new LinkedHashMap<>();
  327          }
  328  
  329          return "";
  330      }
```

**Logs produced (22 records)** — `data/openapi-generator/runs/run-1/app-logs.jsonl`, session key `[engine:testng]/[class:org.openapitools.codegen.ExampleGeneratorTest]/[method:generateFromResponseSchemaWithAllOfCircularSchema()]`. Letter = category above, then the line in the jsonl file.

```
  1 S L2219   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  2 S L2220   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfSchema_allOf not refactored into a separate model using $ref.
  3 S L2221   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  4 S L2222   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfSiblingSchema_allOf not refactored into a separate model using $ref.
  5 S L2223   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  6 S L2224   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfParentSchema_allOf not refactored into a separate model using $ref.
  7 S L2225   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  8 S L2226   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfCircularSchema_allOf not refactored into a separate model using $ref.
  9 S L2227   INFO  InlineModelResolver.addSchemas:1180 | Inline schema created as ExampleAnyOfSchema_anyOf. To have complete control of the model name, set the `title` field or use the modelNameMapping option (e.g. --model-name-mappings ExampleAnyOfSchema_anyOf=NewModel,ModelA…
 10 S L2228   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 11 S L2229   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfSchema_allOf not refactored into a separate model using $ref.
 12 S L2230   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 13 S L2231   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfSiblingSchema_allOf not refactored into a separate model using $ref.
 14 S L2232   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 15 S L2233   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfParentSchema_allOf not refactored into a separate model using $ref.
 16 S L2234   DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 17 S L2235   DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema ExampleAllOfCircularSchema_allOf not refactored into a separate model using $ref.
 18 H L2236   DEBUG ExampleGenerator.resolveModelToExample:356 | Resolving model 'ExampleAllOfCircularSchema' to example
 19 H L2237   DEBUG ExampleGenerator.resolveModelToExample:366 | Resolving allOf model 'ExampleAllOfCircularSchema' to example
 20 H L2238   WARN  ExampleGenerator.resolveAllOfSchemaProperties:425 | Circular reference detected in allOf for $ref: ExampleAllOfCircularSchema. Skipping.
 21 H L2239   DEBUG ExampleGenerator.resolvePropertyToExample:235 | Resolving example for property class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimum: …
 22 H L2240   DEBUG ExampleGenerator.resolvePropertyToExample:237 | Example set in openapi spec, returning example: 'example schema property allOff circular'
```

## 3. openapi-generator — DefaultGeneratorTest.testRecursionBug4650

**Test:** `work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/DefaultGeneratorTest.java` lines 889-908

**Test code:**

```java
  889      @Test
  890      public void testRecursionBug4650() {
  891          OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/bugs/recursion-bug-4650.yaml");
  892          ClientOptInput opts = new ClientOptInput();
  893          opts.openAPI(openAPI);
  894          DefaultCodegen config = new DefaultCodegen();
  895          config.setStrictSpecBehavior(false);
  896          opts.config(config);
  897          final DefaultGenerator generator = new DefaultGenerator();
  898          generator.opts(opts);
  899          generator.configureGeneratorProperties();
  900  
  901          List<File> files = new ArrayList<>();
  902          List<String> filteredSchemas = ModelUtils.getSchemasUsedOnlyInFormParam(openAPI);
  903          List<ModelMap> allModels = new ArrayList<>();
  904          List<ModelMap> aliasModels = new ArrayList<>();
  905          // The bug causes a StackOverflowError when calling generateModels
  906          generator.generateModels(files, allModels, filteredSchemas, aliasModels);
  907          // all fine, we have passed
  908      }
```

**Where the log records come from** (classified by the logger call site `class.method`; the harness records no stack, so setup is told apart by what the test runs before the call):

- `S` setup, outside the call under test: **12** — records 1-5: TestUtils.parseFlattenSpec; 6: new DefaultGenerator() (DefaultGenerator.java:112); 7: generator.opts(opts) (:159); 8-12: generator.configureGeneratorProperties() running InlineModelResolver (:279). All of it runs before the test calls generateModels
- `O` logged by the entry method `DefaultGenerator.generateModels` itself: **0**
- `H` logged by other methods of `DefaultGenerator` (helpers the entry method calls): **0**
- `D` logged by deeper calls in other classes: **61**
  - `DefaultCodegen` 61
- total: 73

**Method(s) under test** (source, file line numbers on the left):

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java:433` — generateModels(files, allModels, unusedModels, aliasModels) — called by the test; overload with processedModels at line 437

```java
  433      void generateModels(List<File> files, List<ModelMap> allModels, List<String> unusedModels, List<ModelMap> aliasModels) {
  434          generateModels(files, allModels, unusedModels, aliasModels, new ArrayList<>(), DefaultGenerator.this::modelKeys);
  435      }
```

`work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java:437` — generateModels(..., processedModels, modelKeysSupplier) — the overload that does the work

```java
  437      void generateModels(List<File> files, List<ModelMap> allModels, List<String> unusedModels, List<ModelMap> aliasModels, List<String> processedModels, Supplier<Set<String>> modelKeysSupplier) {
  438          if (!generateModels) {
  439              // TODO: Process these anyway and add to dryRun info
  440              LOGGER.info("Skipping generation of models.");
  441              return;
  442          }
  443  
  444          Set<String> modelKeys = modelKeysSupplier.get();
  445          if (modelKeys.isEmpty()) {
  446              return;
  447          }
  448  
  449          // store all processed models
  450          Map<String, ModelsMap> allProcessedModels = new TreeMap<>((o1, o2) -> ObjectUtils.compare(config.toModelName(o1), config.toModelName(o2)));
  451  
  452          Boolean skipFormModel = GlobalSettings.getProperty(CodegenConstants.SKIP_FORM_MODEL) != null ?
  453                  Boolean.valueOf(GlobalSettings.getProperty(CodegenConstants.SKIP_FORM_MODEL)) :
  454                  getGeneratorPropertyDefaultSwitch(CodegenConstants.SKIP_FORM_MODEL, true);
  455  
  456          // process models only
  457          for (String name : modelKeys) {
  458              processedModels.add(name);
  459              try {
  460                  //don't generate models that have an import mapping
  461                  if (config.schemaMapping().containsKey(name)) {
  462                      LOGGER.info("Model {} not generated due to schema mapping", name);
  463                      continue;
  464                  }
  465  
  466                  // don't generate models that are not used as object (e.g. form parameters)
  467                  if (unusedModels.contains(name)) {
  468                      if (Boolean.FALSE.equals(skipFormModel)) {
  469                          // if skipFormModel sets to true, still generate the model and log the result
  470                          LOGGER.info("Model {} (marked as unused due to form parameters) is generated due to the global property `skipFormModel` set to false", name);
  471                      } else {
  472                          LOGGER.info("Model {} not generated since it's marked as unused (due to form parameters) and `skipFormModel` (global property) set to true (default)", name);
  473                          // TODO: Should this be added to dryRun? If not, this seems like a weird place to return early from processing.
  474                          continue;
  475                      }
  476                  }
  477  
  478                  Schema schema = ModelUtils.getSchemas(this.openAPI).get(name);
  479  
  480                  if (schema.getExtensions() != null && Boolean.TRUE.equals(schema.getExtensions().get(X_INTERNAL))) {
  481                      LOGGER.info("Model {} not generated since x-internal is set to true", name);
  482                      continue;
  483                  } else if (ModelUtils.isFreeFormObject(schema, openAPI)) { // check to see if it's a free-form object
  484                      if (!ModelUtils.shouldGenerateFreeFormObjectModel(name, config)) {
  485                          LOGGER.info("Model {} not generated since it's a free-form object", name);
  486                          continue;
  487                      }
  488                  } else if (ModelUtils.isMapSchema(schema)) { // check to see if it's a "map" model
  489                      if (!ModelUtils.shouldGenerateMapModel(schema)) {
  490                          // schema without property, i.e. alias to map
  491                          LOGGER.info("Model {} not generated since it's an alias to map (without property) and `generateAliasAsModel` is set to false (default)", name);
  492                          continue;
  493                      }
  494                  } else if (ModelUtils.isArraySchema(schema)) { // check to see if it's an "array" model
  495                      if (!ModelUtils.shouldGenerateArrayModel(schema)) {
  496                          // schema without property, i.e. alias to array
  497                          LOGGER.info("Model {} not generated since it's an alias to array (without property) and `generateAliasAsModel` is set to false (default)", name);
  498                          continue;
  499                      }
  500                  }
  501  
  502                  Map<String, Schema> schemaMap = new HashMap<>();
  503                  schemaMap.put(name, schema);
  504                  ModelsMap models = processModels(config, schemaMap);
  505                  models.put("classname", config.toModelName(name));
  506                  models.putAll(config.additionalProperties());
  507                  allProcessedModels.put(name, models);
  508              } catch (Exception e) {
  509                  throw new RuntimeException("Could not process model '" + name + "'" + ".Please make sure that your schema is correct!", e);
  510              }
  511          }
  512  
  513          // loop through all models to update children models, isSelfReference, isCircularReference, etc
  514          allProcessedModels = config.updateAllModels(allProcessedModels);
  515  
  516          // post process all processed models
  517          allProcessedModels = config.postProcessAllModels(allProcessedModels);
  518  
  519          if (generateRecursiveDependentModels) {
  520              for (ModelsMap modelsMap : allProcessedModels.values()) {
  521                  for (ModelMap mm : modelsMap.getModels()) {
  522                      CodegenModel cm = mm.getModel();
  523                      if (cm != null) {
  524                          for (CodegenProperty variable : cm.getVars()) {
  525                              generateModelsForVariable(files, allModels, unusedModels, aliasModels, processedModels, variable);
  526                          }
  527                          //TODO:  handle interfaces
  528                          String parentSchema = cm.getParentSchema();
  529                          if (parentSchema != null && !processedModels.contains(parentSchema) && ModelUtils.getSchemas(this.openAPI).containsKey(parentSchema)) {
  530                              generateModels(files, allModels, unusedModels, aliasModels, processedModels, () -> Set.of(parentSchema));
  531                          }
  532                      }
  533                  }
  534              }
  535          }
  536  
  537          // generate files based on processed models
  538          for (String modelName : allProcessedModels.keySet()) {
  539              ModelsMap models = allProcessedModels.get(modelName);
  540              models.put("modelPackage", config.modelPackage());
  541              try {
  542                  //don't generate models that have a schema mapping
  543                  if (config.schemaMapping().containsKey(modelName)) {
  544                      continue;
  545                  }
  546  
  547                  // TODO revise below as we've already performed unaliasing so that the isAlias check may be removed
  548                  List<ModelMap> modelList = models.getModels();
  549                  if (modelList != null && !modelList.isEmpty()) {
  550                      ModelMap modelTemplate = modelList.get(0);
  551                      if (modelTemplate != null && modelTemplate.getModel() != null) {
  552                          CodegenModel m = modelTemplate.getModel();
  553                          if (m.isAlias) {
  554                              // alias to number, string, enum, etc, which should not be generated as model
  555                              // but aliases are still used to dereference models in some languages (such as in html2).
  556                              aliasModels.add(modelTemplate);  // Store aliases in the separate list.
  557                              continue;  // Don't create user-defined classes for aliases
  558                          }
  559                      }
  560                      allModels.add(modelTemplate);
  561                  }
  562  
  563                  // Don't generate model files for types that were explicitly type-mapped
  564                  // AND whose mapped name has a corresponding import mapping.
  565                  // This indicates the user wants to replace the schema type with an
  566                  // external type (e.g. --type-mappings Address=CustomAddress
  567                  // --import-mappings CustomAddress=package:custom/address.dart).
  568                  // The model metadata is still kept in allModels for use by supporting file templates.
  569                  if (config.typeMapping().containsKey(modelName)) {
  570                      String mappedTypeName = config.typeMapping().get(modelName);
  571                      if (config.importMapping().containsKey(mappedTypeName)) {
  572                          LOGGER.info("Model {} (type-mapped to {}) not generated due to import mapping", modelName, mappedTypeName);
  573                          continue;
  574                      }
  575                  }
  576  
  577                  // to generate model files
  578                  generateModel(files, models, modelName);
  579  
  580                  // to generate model test files
  581                  generateModelTests(files, models, modelName);
  582  
  583                  // to generate model documentation files
  584                  generateModelDocumentation(files, models, modelName);
  585  
  586              } catch (Exception e) {
  587                  throw new RuntimeException("Could not generate model '" + modelName + "'", e);
  588              }
  589          }
  590          if (GlobalSettings.getProperty("debugModels") != null) {
  591              LOGGER.info("############ Model info ############");
  592              Json.prettyPrint(allModels);
  593          }
  594      }
```

**Logs produced (73 records)** — `data/openapi-generator/runs/run-1/app-logs.jsonl`, session key `[engine:testng]/[class:org.openapitools.codegen.DefaultGeneratorTest]/[method:testRecursionBug4650()]`. Letter = category above, then the line in the jsonl file.

```
  1 S L41804  DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  2 S L41805  DEBUG InlineModelResolver.flattenProperties:981 | Schema not yet handled in model resolver: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  3 S L41806  DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema AndFilter_allOf not refactored into a separate model using $ref.
  4 S L41807  DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  5 S L41808  DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema OrFilter_allOf not refactored into a separate model using $ref.
  6 S L41809  INFO  DefaultGenerator.<init>:112 | Generating with dryRun=false
  7 S L41810  INFO  CodegenIgnoreProcessor.<init>:69 | Output directory () does not exist, or is inaccessible. No file (.openapi-generator-ignore) will be evaluated.
  8 S L41811  DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
  9 S L41812  DEBUG InlineModelResolver.flattenProperties:981 | Schema not yet handled in model resolver: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 10 S L41813  DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema AndFilter_allOf not refactored into a separate model using $ref.
 11 S L41814  DEBUG InlineModelResolver.flattenProperties:1029 | Schema not yet handled in model resolver: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusi…
 12 S L41815  DEBUG InlineModelResolver.flattenComposedChildren:751 | Inline allOf schema OrFilter_allOf not refactored into a separate model using $ref.
 13 D L41816  DEBUG DefaultCodegen.toAllOfName:2701 | allOf with multiple schemas defined. Using only the first one: Filter
 14 D L41817  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for all_of_0: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 15 D L41818  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='Filter', baseName='all_of_0', complexType='Filter', getter='getAllUnderscoreofUnderscore0', setter='setAllUnderscoreofUnderscore0', description='null', dataTyp…
 16 D L41819  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for all_of_1: class ObjectSchema { class Schema { type: object format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 17 D L41820  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 18 D L41821  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='string', baseName='operator', complexType='string', getter='getOperator', setter='setOperator', description='null', dataType='String', datatypeWithEnum='Operat…
 19 D L41822  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class ArraySchema { class Schema { type: array format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimu…
 20 D L41823  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMini…
 21 D L41824  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='Filter', baseName='filters', complexType='Filter', getter='getFilters', setter='setFilters', description='null', dataType='Filter', datatypeWithEnum='Filter', …
 22 D L41825  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='array', baseName='filters', complexType='Filter', getter='getFilters', setter='setFilters', description='null', dataType='List', datatypeWithEnum='List', dataF…
 23 D L41826  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='object', baseName='all_of_1', complexType='object', getter='getAllUnderscoreofUnderscore1', setter='setAllUnderscoreofUnderscore1', description='null', dataTyp…
 24 D L41827  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for Filter: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinim…
 25 D L41828  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='Filter', baseName='Filter', complexType='Filter', getter='getFilter', setter='setFilter', description='null', dataType='Filter', datatypeWithEnum='Filter', dat…
 26 D L41829  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for Object: class ObjectSchema { class Schema { type: object format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinim…
 27 D L41830  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 28 D L41831  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for operator : null required=false
 29 D L41832  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class ArraySchema { class Schema { type: array format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimu…
 30 D L41833  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for filters : null required=false
 31 D L41834  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='object', baseName='Object', complexType='object', getter='getObject', setter='setObject', description='null', dataType='Object', datatypeWithEnum='Object', dat…
 32 D L41835  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 33 D L41836  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for operator : null required=false
 34 D L41837  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class ArraySchema { class Schema { type: array format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimu…
 35 D L41838  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for filters : null required=false
 36 D L41839  DEBUG DefaultCodegen.addVars:6436 | The property `operator` already defined in the child model. Using the one from child.
 37 D L41840  DEBUG DefaultCodegen.addVars:6436 | The property `filters` already defined in the child model. Using the one from child.
 38 D L41841  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for one_of_0: class Schema { type: null format: null $ref: #/components/schemas/AndFilter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusive…
 39 D L41842  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='AndFilter', baseName='one_of_0', complexType='AndFilter', getter='getOneUnderscoreofUnderscore0', setter='setOneUnderscoreofUnderscore0', description='null', d…
 40 D L41843  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for one_of_1: class Schema { type: null format: null $ref: #/components/schemas/OrFilter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveM…
 41 D L41844  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='OrFilter', baseName='one_of_1', complexType='OrFilter', getter='getOneUnderscoreofUnderscore1', setter='setOneUnderscoreofUnderscore1', description='null', dat…
 42 D L41845  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 43 D L41846  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='string', baseName='operator', complexType='string', getter='getOperator', setter='setOperator', description='null', dataType='String', datatypeWithEnum='Operat…
 44 D L41847  WARN  DefaultCodegen.updateModelForComposedSchema:3061 | 'oneOf' is intended to include only the additional optional OAS extension discriminator object. For more details, see https://json-schema.org/draft/2019-09/json-schema-core.html#rfc.section.9.2.1.3 and the OAS section on…
 45 D L41848  DEBUG DefaultCodegen.addVars:6436 | The property `operator` already defined in the child model. Using the one from child.
 46 D L41849  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for AndFilter: class Schema { type: null format: null $ref: #/components/schemas/AndFilter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiv…
 47 D L41850  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='AndFilter', baseName='AndFilter', complexType='AndFilter', getter='getAndFilter', setter='setAndFilter', description='null', dataType='AndFilter', datatypeWith…
 48 D L41851  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for OrFilter: class Schema { type: null format: null $ref: #/components/schemas/OrFilter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveM…
 49 D L41852  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='OrFilter', baseName='OrFilter', complexType='OrFilter', getter='getOrFilter', setter='setOrFilter', description='null', dataType='OrFilter', datatypeWithEnum='…
 50 D L41853  DEBUG DefaultCodegen.addVars:6436 | The property `operator` already defined in the child model. Using the one from child.
 51 D L41854  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class ArraySchema { class Schema { type: array format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimu…
 52 D L41855  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for filters : null required=false
 53 D L41856  DEBUG DefaultCodegen.addVars:6436 | The property `operator` already defined in the child model. Using the one from child.
 54 D L41857  DEBUG DefaultCodegen.addVars:6436 | The property `filters` already defined in the child model. Using the one from child.
 55 D L41858  DEBUG DefaultCodegen.toAllOfName:2701 | allOf with multiple schemas defined. Using only the first one: Filter
 56 D L41859  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for all_of_0: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 57 D L41860  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for all_of_0 : null required=false
 58 D L41861  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for all_of_1: class ObjectSchema { class Schema { type: object format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 59 D L41862  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 60 D L41863  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='string', baseName='operator', complexType='string', getter='getOperator', setter='setOperator', description='null', dataType='String', datatypeWithEnum='Operat…
 61 D L41864  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='object', baseName='all_of_1', complexType='object', getter='getAllUnderscoreofUnderscore1', setter='setAllUnderscoreofUnderscore1', description='null', dataTyp…
 62 D L41865  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for Filter: class Schema { type: null format: null $ref: #/components/schemas/Filter description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinim…
 63 D L41866  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for Filter : null required=false
 64 D L41867  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for Object: class ObjectSchema { class Schema { type: object format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinim…
 65 D L41868  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 66 D L41869  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for operator : null required=false
 67 D L41870  DEBUG DefaultCodegen.fromProperty:4418 | debugging from property return: CodegenProperty{openApiType='object', baseName='Object', complexType='object', getter='getObject', setter='setObject', description='null', dataType='Object', datatypeWithEnum='Object', dat…
 68 D L41871  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for operator: class StringSchema { class Schema { type: string format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMin…
 69 D L41872  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for operator : null required=false
 70 D L41873  DEBUG DefaultCodegen.fromProperty:4117 | debugging fromProperty for filters: class ArraySchema { class Schema { type: array format: null $ref: null description: null title: null multipleOf: null maximum: null exclusiveMaximum: null minimum: null exclusiveMinimu…
 71 D L41874  DEBUG DefaultCodegen.fromProperty:4121 | Cached fromProperty for filters : null required=false
 72 D L41875  DEBUG DefaultCodegen.addVars:6436 | The property `operator` already defined in the child model. Using the one from child.
 73 D L41876  DEBUG DefaultCodegen.addVars:6436 | The property `filters` already defined in the child model. Using the one from child.
```
