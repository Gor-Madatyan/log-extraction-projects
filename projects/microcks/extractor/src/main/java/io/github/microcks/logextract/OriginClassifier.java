/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.microcks.logextract;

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
 * harness-logs.jsonl), based on the code source (directory or jar) the class was loaded from.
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
         "org.mockito.", "org.testcontainers.", "tc.", "com.github.dockerjava.", "org.springframework.test.",
         "org.springframework.boot.test.", "de.bwaldvogel.", "org.apache.maven.surefire.", "org.assertj.",
         "org.hamcrest.", "org.skyscreamer.", "com.code_intelligence.", "dasniko.");

   private static final Pattern VERSIONED_JAR = Pattern.compile("^(.+?)-\\d[^/]*\\.jar$");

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

   private final Set<String> runtimeJars;
   private final String ownLocation;
   private final Map<String, String> moduleNames = new ConcurrentHashMap<>();
   private final ClassValue<Origin> cache = new ClassValue<>() {
      @Override
      protected Origin computeValue(Class<?> type) {
         return doClassify(type);
      }
   };
   private final Map<String, Origin> loggerNameCache = new ConcurrentHashMap<>();

   OriginClassifier(Path runtimeClasspathFile) {
      this.runtimeJars = loadRuntimeJars(runtimeClasspathFile);
      this.ownLocation = location(OriginClassifier.class);
   }

   boolean hasRuntimeClasspath() {
      return runtimeJars != null;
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
         if (name.startsWith("io.github.microcks.logextract")) {
            return HARNESS_ORIGIN;
         }
         for (String p : TEST_PREFIXES) {
            if (name.startsWith(p)) {
               return new Origin(TEST_LIBRARY, null, null, "logger_name");
            }
         }
         if (name.startsWith("io.github.microcks.")) {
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
         // Dynamically generated class (Groovy script, proxy...) without code source: the caller falls back on the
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
      if (normalized.contains("/io/github/microcks/microcks") || jar.startsWith("microcks-")) {
         return new Origin(APPLICATION, artifactIdOf(jar), jar, "code_source");
      }
      if (runtimeJars != null) {
         return new Origin(runtimeJars.contains(jar) ? LIBRARY : TEST_LIBRARY, null, jar, "code_source");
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

   /** Map {@code <moduleDir>/target/classes} to the module artifactId read from {@code <moduleDir>/pom.xml}. */
   private String moduleOf(String classesDir) {
      String moduleDir = classesDir.substring(0, classesDir.lastIndexOf("/target/"));
      return moduleNames.computeIfAbsent(moduleDir, OriginClassifier::readArtifactId);
   }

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

   private static Set<String> loadRuntimeJars(Path file) {
      if (file == null || !Files.isRegularFile(file)) {
         return null;
      }
      try {
         Set<String> jars = new HashSet<>();
         String content = Files.readString(file, StandardCharsets.UTF_8).trim();
         for (String entry : content.split(File.pathSeparator)) {
            String e = entry.trim();
            if (!e.isEmpty()) {
               jars.add(e.substring(e.lastIndexOf('/') + 1));
            }
         }
         return jars;
      } catch (Exception e) {
         return null;
      }
   }
}
