/*
 * Test-log extractor for sonar-delphi. Derived from the super-fields harness (projects/super-fields/extractor), itself
 * derived from the hakunapi / dm-ai / metastore2 / microcks harnesses (projects/microcks/extractor, Apache License 2.0,
 * The Microcks Authors).
 */
package logextract;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides whether a piece of code belongs to the application (-> app-logs.jsonl) or to the tests / test harness (->
 * harness-logs.jsonl), based on the code source (directory or jar) the class was loaded from (standard,
 * section 5). sonar-delphi rules (SCHEMA.md, "Origin rules"):
 * <ul>
 * <li>{@code sonar-delphi-plugin/target/test-classes} and anything under {@code src/test}: test, module =
 * sonar-delphi-plugin;</li>
 * <li>{@code sonar-delphi-plugin/target/classes} and installed jars of sonar-delphi's reactor modules
 * ({@code au/com/integradev/delphi/<artifactId>/} in the local repository, such as delphi-frontend and delphi-checks):
 * app, module = the artifactId; their {@code -tests} jars and the check test kit (delphi-checks-testkit) are test;</li>
 * <li>any other jar: app_library if its file name is on the application classpath recorded at image build time
 * (compile and provided scopes: sonar-plugin-api and SLF4J are provided by the SonarQube scanner that loads the
 * plugin; LOGEXTRACT_APP_CLASSPATH_FILE), otherwise test_library.</li>
 * </ul>
 */
final class OriginClassifier {

   // origin.category values of the standard 1.0.0 (README section 5).
   static final String APPLICATION = "app";
   static final String LIBRARY = "app_library";
   static final String JDK = "platform";
   static final String TEST_CLASS = "test";
   static final String TEST_LIBRARY = "test_library";
   static final String HARNESS = "harness";
   static final String UNKNOWN = "unknown";

   /** Logger-name prefixes of test-only tooling, used when the emitting class cannot be resolved. */
   private static final List<String> TEST_PREFIXES = List.of("org.junit.", "org.opentest4j.", "org.apiguardian.",
         "org.mockito.", "org.apache.maven.surefire.", "org.apache.maven.plugin.testing.", "org.assertj.",
         "org.hamcrest.", "net.bytebuddy.agent.", "org.xmlunit.", "org.awaitility.", "com.github.tomakehurst.",
         "org.wiremock.");

   /** groupId path of sonar-delphi's own artifacts in the local Maven repository. */
   private static final String PROJECT_GROUP_PATH = "/au/com/integradev/delphi/";

   /** Reactor module that is test tooling, not part of the plugin. */
   private static final String TEST_KIT_ARTIFACT = "delphi-checks-testkit";

   /** Immutable description of where code lives. */
   static final class Origin {
      private final String category;
      private final String module;
      private final String artifact;
      private final String resolution;

      Origin(String category, String module, String artifact, String resolution) {
         this.category = category;
         this.module = module;
         this.artifact = artifact;
         this.resolution = resolution;
      }

      String category() {
         return category;
      }

      String module() {
         return module;
      }

      String artifact() {
         return artifact;
      }

      String resolution() {
         return resolution;
      }

      String stream() {
         return APPLICATION.equals(category) || LIBRARY.equals(category) ? "app" : "harness";
      }

      Map<String, Object> toMap() {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("category", category);
         m.put("module", module);
         m.put("artifact", artifact);
         m.put("resolution", resolution);
         return m;
      }
   }

   static final Origin HARNESS_ORIGIN = new Origin(HARNESS, null, "logextract.jar", "harness");
   static final Origin UNRESOLVED = new Origin(UNKNOWN, null, null, "unresolved");

   /** File names of the third-party jars of the main source set's classpaths (as resolved on the test classpath). */
   private final Set<String> appJars;
   private final String ownLocation;
   private final ClassValue<Origin> cache = new ClassValue<>() {
      @Override
      protected Origin computeValue(Class<?> type) {
         return doClassify(type);
      }
   };
   private final Map<String, Origin> loggerNameCache = new ConcurrentHashMap<>();

   /**
    * @param appClasspathFile one classpath entry per line (runtime classpath of the application the module's tests run)
    */
   OriginClassifier(Path appClasspathFile) {
      this.appJars = loadJarNames(appClasspathFile);
      this.ownLocation = location(OriginClassifier.class);
   }

   Origin classify(Class<?> type) {
      return cache.get(type);
   }

   /** Fallback when no emitting class is available: try to load the logger name as a class, then use prefixes. */
   Origin classifyLoggerName(String loggerName) {
      if (loggerName == null) {
         return UNRESOLVED;
      }
      return loggerNameCache.computeIfAbsent(loggerName, name -> {
         try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            Class<?> c = Class.forName(name, false, cl != null ? cl : OriginClassifier.class.getClassLoader());
            Origin o = classify(c);
            if (!"unresolved".equals(o.resolution())) {
               return o;
            }
         } catch (Throwable ignored) {
            // Not a class name.
         }
         if (name.startsWith("logextract")) {
            return HARNESS_ORIGIN;
         }
         for (String p : TEST_PREFIXES) {
            if (name.startsWith(p)) {
               return new Origin(TEST_LIBRARY, null, null, "logger_name");
            }
         }
         if (name.startsWith("au.com.integradev.delphi.")) {
            return new Origin(APPLICATION, null, null, "logger_name");
         }
         return new Origin(LIBRARY, null, null, "logger_name");
      });
   }

   private Origin doClassify(Class<?> type) {
      String loc = location(type);
      if (loc == null) {
         if (type.getClassLoader() == null || type.getClassLoader() == ClassLoader.getPlatformClassLoader()
               || isJdkName(type.getName())) {
            return new Origin(JDK, null, null, "code_source");
         }
         // Dynamically generated class (proxy, generated accessor...) without code source: the caller falls back on
         // the logger name, console lines stay unknown.
         return UNRESOLVED;
      }
      if (loc.equals(ownLocation)) {
         return HARNESS_ORIGIN;
      }
      String normalized = loc.endsWith("/") ? loc.substring(0, loc.length() - 1) : loc;
      if (normalized.endsWith("/target/test-classes")) {
         return new Origin(TEST_CLASS, moduleDirName(normalized, "/target/test-classes"), "test-classes",
               "code_source");
      }
      if (normalized.contains("/src/test/") || normalized.contains("/target/test-classes/")) {
         // Fixture loaded by a test at run time.
         return new Origin(TEST_CLASS, null, normalized.substring(normalized.lastIndexOf('/') + 1), "code_source");
      }
      if (normalized.endsWith("/target/classes")) {
         return new Origin(APPLICATION, moduleDirName(normalized, "/target/classes"), "classes", "code_source");
      }
      int g = normalized.indexOf(PROJECT_GROUP_PATH);
      if (g >= 0 && normalized.endsWith(".jar")) {
         String rest = normalized.substring(g + PROJECT_GROUP_PATH.length());
         String artifactId = rest.substring(0, rest.indexOf('/') > 0 ? rest.indexOf('/') : rest.length());
         String jarName = normalized.substring(normalized.lastIndexOf('/') + 1);
         boolean test = jarName.endsWith("-tests.jar") || TEST_KIT_ARTIFACT.equals(artifactId);
         return new Origin(test ? TEST_CLASS : APPLICATION, artifactId, jarName,
               "code_source");
      }
      String jar = normalized.substring(normalized.lastIndexOf('/') + 1);
      if (appJars != null) {
         return new Origin(appJars.contains(jar) ? LIBRARY : TEST_LIBRARY, null, jar, "code_source");
      }
      for (String p : TEST_PREFIXES) {
         if (type.getName().startsWith(p)) {
            return new Origin(TEST_LIBRARY, null, jar, "logger_name");
         }
      }
      return new Origin(LIBRARY, null, jar, "logger_name");
   }

   /** Name of the Maven module directory in front of the given suffix (directory names equal the artifactIds). */
   private static String moduleDirName(String path, String suffix) {
      String dir = path.substring(0, path.length() - suffix.length());
      return dir.substring(dir.lastIndexOf('/') + 1);
   }

   private static boolean isJdkName(String n) {
      return n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("jdk.") || n.startsWith("sun.")
            || n.startsWith("com.sun.");
   }

   private static String location(Class<?> type) {
      try {
         CodeSource cs = type.getProtectionDomain().getCodeSource();
         if (cs == null || cs.getLocation() == null) {
            return null;
         }
         URI uri = cs.getLocation().toURI();
         return uri.getPath() != null ? uri.getPath() : uri.toString();
      } catch (Exception e) {
         return null;
      }
   }

   private static Set<String> loadJarNames(Path file) {
      Set<String> lines = loadLines(file);
      if (lines == null) {
         return null;
      }
      Set<String> jars = new HashSet<>();
      for (String e : lines) {
         jars.add(e.substring(e.lastIndexOf('/') + 1));
      }
      return jars;
   }

   private static Set<String> loadLines(Path file) {
      if (file == null || !Files.isRegularFile(file)) {
         return null;
      }
      try {
         Set<String> out = new HashSet<>();
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String l = line.trim();
            if (!l.isEmpty() && !l.startsWith("#")) {
               out.add(l);
            }
         }
         return out;
      } catch (Exception e) {
         return null;
      }
   }
}
