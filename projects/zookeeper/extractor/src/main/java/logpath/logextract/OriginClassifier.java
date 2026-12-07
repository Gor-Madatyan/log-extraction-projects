/*
 * LogPath test-log extractor for Apache ZooKeeper (zookeeper-server). Derived from the LogPath dependency-check / atlasmap /
 * ai-git-bot / microcks harnesses (projects/microcks/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

import java.io.File;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether a piece of code belongs to the application (-> app-logs.jsonl) or to the tests / test harness (->
 * harness-logs.jsonl), from the code source (directory or jar) its class was loaded from (LogPath standard, section 5).
 * ZooKeeper rules (SCHEMA.md, "Which file a record goes to"):
 * <ul>
 * <li>{@code target/test-classes} of the module under test: test code;</li>
 * <li>{@code target/classes} of the module under test (zookeeper-server): app;</li>
 * <li>any jar listed in app-classpath.txt (union of the compile and runtime classpaths of zookeeper-server, recorded
 * at image build time): a ZooKeeper jar ({@code org/apache/zookeeper/...}, e.g. zookeeper-jute) is app, any other
 * jar app_library (Netty, Jetty, Logback, Jackson...);</li>
 * <li>a ZooKeeper jar not on that classpath ({@code *-tests.jar}): test; any other jar: test_library (JUnit,
 * Mockito, JMockit, Kerby, Bouncy Castle...).</li>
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

   /** Logger-name prefixes of test-only tooling, used only when the emitting class cannot be located. */
   private static final List<String> TEST_PREFIXES = List.of("org.junit.", "org.opentest4j.", "org.apiguardian.",
         "org.mockito.", "org.apache.maven.surefire.", "org.assertj.", "org.hamcrest.", "net.bytebuddy.agent.",
         "org.apache.kerby.", "org.apache.directory.", "mockit.");

   /** {@code .../org/apache/zookeeper/<artifactId>/<version>/<file>.jar} in the local Maven repository. */
   private static final Pattern ZK_REPO_JAR = Pattern.compile("/org/apache/zookeeper/([^/]+)/[^/]+/([^/]+\\.jar)$");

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

   /** Full paths of the entries on the compile + runtime classpath of the module under test; null if unknown. */
   private final Set<String> appEntries;
   /** File names of the same entries (the test JVM may see a jar under another directory). */
   private final Set<String> appJarNames;
   private final String ownLocation;
   private final Map<String, String> moduleNames = new ConcurrentHashMap<>();
   private final ClassValue<Origin> cache = new ClassValue<>() {
      @Override
      protected Origin computeValue(Class<?> type) {
         return doClassify(type);
      }
   };
   private final Map<String, Origin> loggerNameCache = new ConcurrentHashMap<>();

   /**
    * @param appClasspathFile one classpath entry per line (compile + runtime classpath of the module under test)
    * @param moduleDir directory of the module whose tests run in this JVM
    */
   OriginClassifier(Path appClasspathFile, Path moduleDir) {
      this.appEntries = loadLines(appClasspathFile);
      Set<String> names = null;
      if (appEntries != null) {
         names = new HashSet<>();
         for (String e : appEntries) {
            names.add(e.substring(e.lastIndexOf('/') + 1));
         }
      }
      this.appJarNames = names;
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
         if (name.startsWith("org.apache.zookeeper.") || name.startsWith("org.apache.jute.")) {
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
         // Dynamically generated class (proxy, lambda form...) without code source: the caller falls back on the
         // logger name, console lines stay unknown.
         return UNRESOLVED;
      }
      if (loc.equals(ownLocation)) {
         return HARNESS_ORIGIN;
      }
      String normalized = loc.endsWith("/") ? loc.substring(0, loc.length() - 1) : loc;
      if (normalized.endsWith("/target/test-classes")) {
         return new Origin(TEST_CLASS, moduleOf(normalized), "test-classes", "code_source");
      }
      if (normalized.endsWith("/target/classes")) {
         return new Origin(APPLICATION, moduleOf(normalized), "classes", "code_source");
      }
      String jar = normalized.substring(normalized.lastIndexOf('/') + 1);
      boolean onAppClasspath = appEntries == null || appEntries.contains(normalized) || appJarNames.contains(jar);
      Matcher hm = ZK_REPO_JAR.matcher(normalized);
      if (hm.find()) {
         String module = hm.group(1);
         boolean testJar = jar.endsWith("-tests.jar") || jar.endsWith("-test-sources.jar");
         return new Origin(!testJar && onAppClasspath ? APPLICATION : TEST_CLASS, module, jar, "code_source");
      }
      return new Origin(onAppClasspath ? LIBRARY : TEST_LIBRARY, null, jar, "code_source");
   }

   private static boolean isJdkName(String n) {
      return n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("jdk.") || n.startsWith("sun.")
            || n.startsWith("com.sun.");
   }

   /** Map {@code <moduleDir>/target/classes} to the module artifactId read from {@code <moduleDir>/pom.xml}. */
   private String moduleOf(String classesDir) {
      String moduleDir = classesDir.substring(0, classesDir.lastIndexOf("/target/"));
      return moduleNames.computeIfAbsent(moduleDir, OriginClassifier::readArtifactId);
   }

   /** artifactId of the module in {@code moduleDir}: the first &lt;artifactId&gt; after &lt;/parent&gt;. */
   static String readArtifactId(String moduleDir) {
      try {
         String pom = Files.readString(Path.of(moduleDir, "pom.xml"), StandardCharsets.UTF_8);
         int parentEnd = pom.indexOf("</parent>");
         Matcher m = Pattern.compile("<artifactId>([^<]+)</artifactId>").matcher(pom);
         while (m.find()) {
            if (m.start() > parentEnd) {
               return m.group(1).trim();
            }
         }
      } catch (Exception ignored) {
         // fall through
      }
      return new File(moduleDir).getName();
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

   private static Set<String> loadLines(Path file) {
      if (file == null || !Files.isRegularFile(file)) {
         return null;
      }
      try {
         Set<String> out = new HashSet<>();
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String l = line.trim();
            if (!l.isEmpty() && !l.startsWith("#")) {
               out.add(l.endsWith("/") ? l.substring(0, l.length() - 1) : l);
            }
         }
         return out;
      } catch (Exception e) {
         return null;
      }
   }
}
