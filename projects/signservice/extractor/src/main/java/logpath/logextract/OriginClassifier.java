/*
 * LogPath test-log extractor for Sweden Connect SignService. Derived from the LogPath dependency-check harness
 * (itself derived from the atlasmap / ai-git-bot / microcks harnesses,
 * microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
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
 * harness-logs.jsonl), based on the code source (directory or jar) the class was loaded from (LogPath standard,
 * section 5). signservice rules (SCHEMA.md, "Which file a record goes to"):
 * <ul>
 * <li>{@code target/test-classes} of any module, and any jar / directory under a module's {@code src/test} or
 * {@code target/test-classes} (test fixtures loaded at run time, e.g. plugin jars of the CLI tests): test;</li>
 * <li>{@code target/classes} or the jar of a signservice <b>production</b> module (listed in app-modules.txt):
 * app;</li>
 * <li>a third-party jar on the compile / runtime classpath of at least one production module (app-classpath.txt):
 * app_library, otherwise test_library.</li>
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
         "org.mockito.", "org.apache.maven.surefire.", "org.apache.maven.plugin.testing.", "org.assertj.",
         "org.hamcrest.", "net.bytebuddy.agent.", "org.xmlunit.", "org.awaitility.", "com.github.tomakehurst.",
         "org.wiremock.");

   private static final Pattern VERSIONED_JAR = Pattern.compile("^(.+?)-\\d[^/]*\\.jar$");
   private static final Pattern SIGNSERVICE_REPO_JAR = Pattern.compile("/se/swedenconnect/signservice/(signservice-[^/]+)/[^/]+/[^/]+\\.jar$");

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

   /** File names of the third-party jars on the runtime classpath of the production modules; null if unknown. */
   private final Set<String> appJars;
   /** artifactIds of the signservice production modules; null if unknown. */
   private final Set<String> appModules;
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
    * @param appClasspathFile one classpath entry per line (union of the runtime classpaths of the production modules)
    * @param moduleDir directory of the module whose tests run in this JVM
    */
   OriginClassifier(Path appClasspathFile, Path moduleDir) {
      this.appJars = loadJarNames(appClasspathFile);
      this.appModules = loadLines(appClasspathFile.resolveSibling("app-modules.txt"));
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
         if (name.startsWith("se.swedenconnect.signservice.")) {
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
         return new Origin(TEST_CLASS, moduleOf(normalized), "test-classes", "code_source");
      }
      if (normalized.contains("/target/test-classes/") || normalized.contains("/src/test/")) {
         // Fixture loaded by a test at run time (plugin jar, test archive...).
         String moduleDir = normalized.substring(0, normalized.contains("/target/test-classes/")
               ? normalized.indexOf("/target/test-classes/") : normalized.indexOf("/src/test/"));
         return new Origin(TEST_CLASS, moduleNames.computeIfAbsent(moduleDir, OriginClassifier::readArtifactId),
               normalized.substring(normalized.lastIndexOf('/') + 1), "code_source");
      }
      if (normalized.endsWith("/target/classes")) {
         String module = moduleOf(normalized);
         return new Origin(isAppModule(module) ? APPLICATION : TEST_CLASS, module, "classes", "code_source");
      }
      String jar = normalized.substring(normalized.lastIndexOf('/') + 1);
      Matcher am = SIGNSERVICE_REPO_JAR.matcher(normalized);
      if (am.find() || normalized.contains("/target/") && jar.endsWith(".jar") && isSignserviceModuleJar(normalized)) {
         String module = am.find(0) ? am.group(1) : artifactIdOf(jar);
         boolean testJar = jar.endsWith("-tests.jar") || jar.endsWith("-test-sources.jar");
         return new Origin(!testJar && isAppModule(module) ? APPLICATION : TEST_CLASS, module, jar, "code_source");
      }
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

   /** A jar built in a reactor module's target directory (reactor resolution of a packaged sibling). */
   private boolean isSignserviceModuleJar(String path) {
      String moduleDir = path.substring(0, path.lastIndexOf("/target/"));
      return Files.isRegularFile(Path.of(moduleDir, "pom.xml"))
            && moduleNames.computeIfAbsent(moduleDir, OriginClassifier::readArtifactId) != null
            && readGroupId(moduleDir).startsWith("se.swedenconnect.signservice");
   }

   private boolean isAppModule(String artifactId) {
      if (appModules != null) {
         return appModules.contains(artifactId);
      }
      // Without the module list every signservice module is a production module.
      return artifactId.startsWith("signservice-");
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

   /**
    * artifactId of the module in {@code moduleDir}: the first &lt;artifactId&gt; outside the &lt;parent&gt; block
    * (signservice's module poms declare their artifactId before &lt;parent&gt;).
    */
   static String readArtifactId(String moduleDir) {
      try {
         String pom = Files.readString(Path.of(moduleDir, "pom.xml"), StandardCharsets.UTF_8);
         pom = pom.replaceAll("(?s)<!--.*?-->", "").replaceFirst("(?s)<parent>.*?</parent>", "");
         Matcher m = Pattern.compile("<artifactId>([^<]+)</artifactId>").matcher(pom);
         if (m.find()) {
            return m.group(1).trim();
         }
      } catch (Exception ignored) {
         // fall through
      }
      return new File(moduleDir).getName();
   }

   private static String readGroupId(String moduleDir) {
      try {
         String pom = Files.readString(Path.of(moduleDir, "pom.xml"), StandardCharsets.UTF_8);
         Matcher m = Pattern.compile("<groupId>([^<]+)</groupId>").matcher(pom);
         return m.find() ? m.group(1).trim() : "";
      } catch (Exception e) {
         return "";
      }
   }

   private static String artifactIdOf(String jar) {
      Matcher m = VERSIONED_JAR.matcher(jar);
      return m.matches() ? m.group(1) : jar;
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
