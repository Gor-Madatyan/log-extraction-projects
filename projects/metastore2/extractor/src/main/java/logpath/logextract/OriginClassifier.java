/*
 * LogPath test-log extractor for metastore2. Derived from the LogPath javarosa / dependency-check / atlasmap / ai-git-bot /
 * microcks harnesses
 * (microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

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
 * harness-logs.jsonl), based on the code source (directory or jar) the class was loaded from (LogPath standard,
 * section 5). metastore2 rules (SCHEMA.md, "Which file a record goes to"):
 * <ul>
 * <li>{@code build/classes/java/test}, {@code build/resources/test} and anything under {@code src/test}: test;</li>
 * <li>{@code build/classes/java/main}, {@code build/resources/main}: app (the single production module metastore2,
 * including the JAXB classes generated for OAI-PMH in {@code org.openarchives.oai._2});</li>
 * <li>a jar of the test runtime classpath whose module (group:name, any version) is on the compile or runtime
 * classpath of the main source set (app-classpath.txt, written at image build time): app_library, otherwise
 * test_library.</li>
 * </ul>
 */
final class OriginClassifier {

   // origin.category values of the LogPath standard 1.0.0 (README section 5).
   static final String APPLICATION = "app";
   static final String LIBRARY = "app_library";
   static final String JDK = "platform";
   static final String TEST_CLASS = "test";
   static final String TEST_LIBRARY = "test_library";
   static final String HARNESS = "harness";
   static final String UNKNOWN = "unknown";

   /** Logger-name prefixes of test-only tooling, used when the emitting class cannot be resolved. */
   private static final List<String> TEST_PREFIXES = List.of("org.junit.", "org.opentest4j.", "org.apiguardian.",
         "org.mockito.", "org.apache.maven.surefire.", "org.gradle.", "worker.org.gradle.", "org.apache.maven.plugin.testing.", "org.assertj.",
         "org.hamcrest.", "net.bytebuddy.agent.", "org.xmlunit.", "org.awaitility.", "com.github.tomakehurst.",
         "org.wiremock.");

   /** The single Gradle project of metastore2 (settings.gradle: rootProject.name). */
   static final String MODULE = "metastore2";

   /** Immutable description of where code lives. */
   record Origin(String category, String module, String artifact, String resolution) {

      String stream() {
         return switch (category) {
            case APPLICATION, LIBRARY -> "app";
            default -> "harness";
         };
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
    * @param appClasspathFile one classpath entry per line (test-classpath jars of main compile / runtime modules)
    * @param moduleDir directory of the Gradle project whose tests run in this JVM
    */
   OriginClassifier(Path appClasspathFile, Path moduleDir) {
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
         if (name.startsWith("logpath.logextract")) {
            return HARNESS_ORIGIN;
         }
         for (String p : TEST_PREFIXES) {
            if (name.startsWith(p)) {
               return new Origin(TEST_LIBRARY, null, null, "logger_name");
            }
         }
         if (name.startsWith("edu.kit.datamanager.metastore2.") || name.startsWith("org.openarchives.oai._2.")) {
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
      if (normalized.endsWith("/build/classes/java/test") || normalized.endsWith("/build/resources/test")) {
         return new Origin(TEST_CLASS, MODULE, normalized.endsWith("/test") && normalized.contains("/classes/")
               ? "test-classes" : "test-resources", "code_source");
      }
      if (normalized.contains("/src/test/") || normalized.contains("/build/resources/test/")) {
         // Fixture loaded by a test at run time.
         return new Origin(TEST_CLASS, MODULE, normalized.substring(normalized.lastIndexOf('/') + 1), "code_source");
      }
      if (normalized.endsWith("/build/classes/java/main") || normalized.endsWith("/build/resources/main")) {
         return new Origin(APPLICATION, MODULE, normalized.contains("/classes/") ? "classes" : "resources",
               "code_source");
      }
      if (normalized.contains("/build/classes/java/jmh")) {
         return new Origin(TEST_CLASS, MODULE, "jmh-classes", "code_source");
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
