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

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes run.json (LogPath standard, section 9) after the last test JVM has ended, and decides the harness exit code
 * (section 11): 0 all tests passed, 1 a test or container failed, 2 bad selection or no test ran, 3 harness error
 * (output incomplete). Run by run-tests.sh as {@code java -cp logextract.jar io.github.microcks.logextract.RunManifest};
 * everything it needs comes from the environment of the entrypoint script. Its exit status is the harness exit code.
 */
public final class RunManifest {

   private static final Pattern GIT_COMMIT = Pattern.compile("^[0-9a-f]{7,64}$");
   private static final Pattern WILDCARD = Pattern.compile("[*?/\\[%!]");
   private static final List<String> LEVELS = List.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");

   private RunManifest() {
   }

   public static void main(String[] args) {
      int code;
      try {
         code = run();
      } catch (Exception e) {
         System.err.println("[logextract] could not write run.json: " + e);
         code = 3;
      }
      System.exit(code);
   }

   private static String env(String name, String def) {
      String v = System.getenv(name);
      return v != null && !v.isBlank() ? v.trim() : def;
   }

   private static List<String> split(String v) {
      List<String> out = new ArrayList<>();
      if (v != null) {
         for (String s : v.split("[,\\s]+")) {
            if (!s.isBlank()) {
               out.add(s.trim());
            }
         }
      }
      return out;
   }

   /** Per-process aggregate. */
   private static final class Proc {
      Map<String, Object> process;
      long maxSeq;
      long records;
      int plansFinished;
   }

   @SuppressWarnings("unchecked")
   static int run() throws IOException {
      Path out = Path.of(env("OUTPUT_DIR", "/output"));
      Integer forced = env("LOGEXTRACT_FORCE_EXIT", null) != null ? Integer.valueOf(env("LOGEXTRACT_FORCE_EXIT", ""))
            : null;

      Map<String, Proc> procs = new LinkedHashMap<>();
      Map<String, Long> counts = new LinkedHashMap<>();
      for (String k : List.of("app_records", "harness_records", "tests_found", "tests_successful", "tests_failed",
            "tests_aborted", "tests_skipped", "containers_found", "containers_failed")) {
         counts.put(k, 0L);
      }
      TreeSet<String> classes = new TreeSet<>();
      boolean readable = true;
      String runId = env("RUN_ID", null);

      for (String stream : List.of("app", "harness")) {
         Path file = out.resolve(stream + "-logs.jsonl");
         if (!Files.exists(file)) {
            continue;
         }
         try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
               if (line.isBlank()) {
                  continue;
               }
               Map<String, Object> r;
               try {
                  r = (Map<String, Object>) Json.parse(line);
               } catch (RuntimeException e) {
                  readable = false; // truncated last line of a killed JVM
                  continue;
               }
               counts.merge(stream + "_records", 1L, Long::sum);
               Map<String, Object> p = (Map<String, Object>) r.get("process");
               Proc proc = procs.computeIfAbsent((String) p.get("id"), k -> new Proc());
               proc.process = p;
               proc.records++;
               proc.maxSeq = Math.max(proc.maxSeq, ((Number) r.get("seq")).longValue());
               if (runId == null) {
                  runId = (String) r.get("run_id");
               }
               Map<String, Object> test = (Map<String, Object>) r.get("test");
               if (test != null && test.get("class") != null) {
                  classes.add((String) test.get("class"));
               }
               Map<String, Object> lc = (Map<String, Object>) r.get("lifecycle");
               if (lc == null) {
                  continue;
               }
               String event = (String) lc.get("event");
               String scope = (String) ((Map<String, Object>) r.get("session")).get("scope");
               switch (event) {
                  case "test_finished" -> counts.merge("tests_" + ((String) lc.get("status")).toLowerCase(), 1L,
                        Long::sum);
                  case "container_finished" -> {
                     if ("FAILED".equals(lc.get("status"))) {
                        counts.merge("containers_failed", 1L, Long::sum);
                     }
                  }
                  case "skipped" -> {
                     if ("test".equals(scope)) {
                        counts.merge("tests_skipped", 1L, Long::sum);
                     }
                  }
                  case "plan_finished" -> {
                     proc.plansFinished++;
                     Map<String, Object> d = (Map<String, Object>) lc.get("details");
                     counts.merge("tests_found", ((Number) d.get("tests_found")).longValue(), Long::sum);
                     counts.merge("containers_found", ((Number) d.get("containers_found")).longValue(), Long::sum);
                  }
                  default -> {
                  }
               }
            }
         }
      }

      // Maven phases: "label;pattern;reuseForks;exitCode" separated by '|'.
      List<Map<String, Object>> phases = new ArrayList<>();
      boolean mavenOk = true;
      for (String ph : env("LOGEXTRACT_PHASES", "").split("\\|")) {
         if (ph.isBlank()) {
            continue;
         }
         String[] f = ph.split(";", -1);
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("label", f[0]);
         m.put("test", f.length > 1 && !f[1].isEmpty() ? f[1] : null);
         m.put("reuse_forks", f.length > 2 ? Boolean.valueOf(f[2]) : null);
         int rc = f.length > 3 && !f[3].isEmpty() ? Integer.parseInt(f[3]) : 0;
         m.put("maven_exit_code", rc);
         mavenOk &= rc == 0;
         phases.add(m);
      }

      List<Proc> ordered = new ArrayList<>(procs.values());
      ordered.sort(Comparator.comparing(p -> (String) p.process.get("started_at")));
      boolean processesComplete = true;
      List<Map<String, Object>> processes = new ArrayList<>();
      for (Proc p : ordered) {
         processesComplete &= p.plansFinished == 1 && p.maxSeq == p.records;
         Map<String, Object> m = new LinkedHashMap<>(p.process);
         m.put("records", p.maxSeq);
         processes.add(m);
      }

      // Selection.
      List<String> requested = split(env("TEST_CLASSES", ""));
      String scope = env("TEST_SCOPE", "all");
      List<String> unmatched = new ArrayList<>();
      for (String name : requested) {
         String cls = name.contains("#") ? name.substring(0, name.indexOf('#')) : name;
         if (cls.isEmpty() || WILDCARD.matcher(cls).find()) {
            continue; // patterns are checked only through "no test ran"
         }
         boolean found = classes.stream().anyMatch(c -> cls.contains(".") ? c.equals(cls)
               : c.substring(c.lastIndexOf('.') + 1).equals(cls));
         if (!found) {
            unmatched.add(name);
         }
      }
      long ran = counts.get("tests_successful") + counts.get("tests_failed") + counts.get("tests_aborted")
            + counts.get("tests_skipped");

      boolean complete = readable && processesComplete && mavenOk;
      int exit;
      if (forced != null) {
         exit = forced;
         complete = forced != 3;
      } else if (!complete) {
         exit = 3;
      } else if (ran == 0 || !unmatched.isEmpty()) {
         exit = 2;
      } else if (counts.get("tests_failed") + counts.get("containers_failed") > 0) {
         exit = 1;
      } else {
         exit = 0;
      }

      Map<String, Object> m = new LinkedHashMap<>();
      m.put("schema_version", Recorder.SCHEMA_VERSION);
      m.put("schema_extension", Recorder.SCHEMA_EXTENSION);
      m.put("run_id", runId != null ? runId : "unknown");
      m.put("run_label", env("RUN_LABEL", null));
      m.put("project", Recorder.PROJECT);
      m.put("project_version", projectVersion(Path.of(env("WORKSPACE", "/workspace"), "pom.xml")));
      String commit = env("GIT_COMMIT", "").toLowerCase();
      m.put("git_commit", GIT_COMMIT.matcher(commit).matches() ? commit : null);
      Map<String, Object> harness = new LinkedHashMap<>();
      harness.put("name", Recorder.HARNESS_NAME);
      harness.put("version", Recorder.HARNESS_VERSION);
      m.put("harness", harness);
      Map<String, Object> selection = new LinkedHashMap<>();
      selection.put("mode", requested.isEmpty() ? "suite" : "explicit");
      selection.put("scope", List.of("all", "unit", "it").contains(scope) ? scope : "all");
      selection.put("requested", requested);
      selection.put("resolved", new ArrayList<>(classes));
      m.put("selection", selection);
      Map<String, Object> environment = new LinkedHashMap<>();
      environment.put("runtime", "java");
      environment.put("runtime_version", System.getProperty("java.version"));
      environment.put("runtime_vendor", System.getProperty("java.vendor"));
      environment.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
      environment.put("arch", System.getProperty("os.arch"));
      m.put("environment", environment);
      Map<String, Object> config = new LinkedHashMap<>();
      String level = env("LOG_LEVEL", "DEBUG").toUpperCase();
      config.put("log_level", LEVELS.contains(level) ? level : "DEBUG");
      config.put("capture_console", Boolean.parseBoolean(env("CAPTURE_CONSOLE", "true")));
      config.put("max_stack_depth", Integer.parseInt(env("MAX_STACK_DEPTH", "0")));
      config.put("runtime_opts", env("RUNTIME_OPTS", ""));
      config.put("modules", split(env("TEST_MODULES", "")));
      config.put("docker_mode", env("DOCKER_MODE", null));
      config.put("reuse_forks", env("REUSE_FORKS", "auto"));
      config.put("maven_offline", Boolean.parseBoolean(env("MAVEN_OFFLINE", "true")));
      config.put("harness_log_level", env("LOGEXTRACT_HARNESS_LEVEL", "INFO"));
      config.put("root_log_level", env("LOGEXTRACT_ROOT_LEVEL", "INFO"));
      m.put("config", config);
      m.put("started_at", env("LOGEXTRACT_STARTED_AT", Recorder.TS.format(Instant.now())));
      m.put("finished_at", env("LOGEXTRACT_FINISHED_AT", Recorder.TS.format(Instant.now())));
      m.put("complete", complete);
      m.put("exit_code", exit);
      m.put("processes", processes);
      m.put("counts", counts);
      Map<String, Object> ext = new LinkedHashMap<>();
      ext.put("phases", phases);
      ext.put("unmatched_selection", unmatched);
      m.put("ext", ext);

      Files.createDirectories(out);
      Files.writeString(out.resolve("run.json"), Json.toPrettyJson(m), StandardCharsets.UTF_8);
      System.out.println("[logextract] run.json: exit_code=" + exit + " complete=" + complete + " processes="
            + processes.size() + " counts=" + counts + (unmatched.isEmpty() ? "" : " unmatched=" + unmatched));
      return exit;
   }

   /** Project version from the root pom: the first &lt;version&gt; after &lt;/parent&gt;. */
   static String projectVersion(Path pom) {
      try {
         String s = Files.readString(pom, StandardCharsets.UTF_8);
         int from = Math.max(0, s.indexOf("</parent>"));
         Matcher mv = Pattern.compile("<version>([^<]+)</version>").matcher(s);
         return mv.find(from) ? mv.group(1).trim() : null;
      } catch (IOException e) {
         return null;
      }
   }
}
