/*
 * Test-log extractor for swagger-core, adapted from the plugin-modernizer-tool and openapi-generator harnesses in
 * this repository (original Microcks authors, Apache License 2.0).
 */
package logextract;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides whether a piece of code belongs to the application (-> app-logs.jsonl) or to the tests / test harness (->
 * harness-logs.jsonl), based on the code source (directory or jar) the class was loaded from (standard,
 * docs/record.md, routing). swagger-core rules (SCHEMA.md, "Origin rules"):
 * <ul>
 * <li>compiled tests of the module ({@code target/test-classes}) and test jars of reactor modules: test;</li>
 * <li>production classes of any reactor module, from {@code target/classes} or from its installed jar (the tests of
 * one module run the other modules as dependencies): app, {@code origin.module} = artifactId;</li>
 * <li>other code sources: app_library if on the runtime classpath of the module whose tests run (recorded at image
 * build), otherwise test_library.</li>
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

   /** Absolute paths of application dependencies recorded at image build. */
   private final Set<String> appJars;
   /** artifactIds of the reactor modules (production code of the project). */
   private final Set<String> appModules;
   private final String ownLocation;
   private final ClassValue<Origin> cache = new ClassValue<>() {
      @Override
      protected Origin computeValue(Class<?> type) {
         return doClassify(type);
      }
   };
   private final Map<String, Origin> loggerNameCache = new ConcurrentHashMap<>();

   /**
    * @param appClasspathFile one classpath entry per line (runtime classpath of the module whose tests run)
    * @param appModulesFile   one reactor artifactId per line
    */
   OriginClassifier(Path appClasspathFile, Path appModulesFile) {
      this.appJars = loadPaths(appClasspathFile);
      this.appModules = loadPaths(appModulesFile);
      this.ownLocation = location(OriginClassifier.class);
   }

   Origin classify(Class<?> type) {
      return cache.get(type);
   }

   /** Fallback when no emitting class is available: try to resolve the logger name to a code source. */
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
         return UNRESOLVED;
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
      String jar = normalized.substring(normalized.lastIndexOf('/') + 1);
      String reactorModule = reactorModule(normalized, jar);
      if (reactorModule != null) {
         return jar.endsWith("-tests.jar")
               ? new Origin(TEST_CLASS, reactorModule, jar, "code_source")
               : new Origin(APPLICATION, reactorModule, jar, "code_source");
      }
      return new Origin(appJars.contains(normalized) ? LIBRARY : TEST_LIBRARY, null, jar, "code_source");
   }

   /**
    * artifactId of a reactor module whose installed jar this is (local repository layout
    * {@code .../io/swagger/core/v3/<artifactId>/<version>/<artifactId>-<version>[-tests].jar}), or null.
    */
   private String reactorModule(String path, String jar) {
      String[] parts = path.split("/");
      if (parts.length < 6) {
         return null;
      }
      String artifactId = parts[parts.length - 3];
      boolean inGroup = "v3".equals(parts[parts.length - 4]) && "core".equals(parts[parts.length - 5])
            && "swagger".equals(parts[parts.length - 6]);
      return inGroup && appModules.contains(artifactId) && jar.startsWith(artifactId + "-") ? artifactId : null;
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

   private static Set<String> loadPaths(Path file) {
      try {
         Set<String> out = new HashSet<>();
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String l = line.trim();
            if (!l.isEmpty() && !l.startsWith("#")) {
               out.add(l);
            }
         }
         return out;
      } catch (java.io.IOException e) {
         throw new IllegalStateException("Cannot read application classpath " + file, e);
      }
   }
}
