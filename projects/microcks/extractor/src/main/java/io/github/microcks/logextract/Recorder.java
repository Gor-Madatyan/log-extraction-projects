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

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.microcks.logextract.OriginClassifier.Origin;

/**
 * Process-wide singleton that owns the two JSONL output files and builds records. It survives Logback
 * re-configurations (Spring Boot resets the logger context when an application context starts), since appenders only
 * delegate to it.
 */
public final class Recorder {

   static final String SCHEMA_VERSION = "1.0";
   static final String LIFECYCLE_LOGGER = "logextract.lifecycle";

   private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'")
         .withZone(ZoneOffset.UTC);
   private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

   /** Frames belonging to logging plumbing: the emitting statement is the first frame not matching these. */
   private static final String[] LOGGING_PLUMBING = { "io.github.microcks.logextract.", "ch.qos.logback.",
         "org.slf4j.", "java.util.logging.", "sun.util.logging.", "jdk.internal.", "java.lang.reflect.",
         "java.lang.invoke.", "java.lang.System$", "org.apache.commons.logging.", "org.springframework.core.log.",
         "org.springframework.boot.logging.", "org.apache.logging.", "org.jboss.logging.",
         "io.netty.util.internal.logging.", "io.grpc.netty.shaded.io.netty.util.internal.logging.",
         "com.mongodb.internal.diagnostics.logging.", "org.codehaus.groovy.", "groovy.lang.", "groovy.util.logging." };
   /** Frames belonging to console plumbing. */
   private static final String[] CONSOLE_PLUMBING = { "io.github.microcks.logextract.", "java.io.", "sun.nio.",
         "jdk.internal.", "java.lang.reflect.", "java.lang.invoke.", "java.lang.Throwable", "java.lang.ThreadGroup",
         "java.lang.Thread", "java.util.Formatter", "org.codehaus.groovy.", "groovy.lang." };

   private static volatile Recorder instance;
   private static volatile boolean disabled;
   private static final PrintStream ORIGINAL_ERR = System.err;

   final String runId;
   final String runLabel;
   final String forkId = UUID.randomUUID().toString();
   final String forkSessionId = "fork-" + forkId;
   final long pid = ProcessHandle.current().pid();
   final String module;
   final Instant startedAt = Instant.now();
   final int maxStackDepth;
   final boolean captureConsole;
   final OriginClassifier classifier;

   private final Map<String, Object> jvm;
   private final BufferedWriter appWriter;
   private final BufferedWriter harnessWriter;
   private long seq;
   private boolean writeFailed;

   private Recorder(Path outDir) throws IOException {
      this.runId = config("runId", "RUN_ID", UUID.randomUUID().toString());
      String label = config("runLabel", "RUN_LABEL", null);
      this.runLabel = label == null || label.isBlank() ? null : label;
      this.maxStackDepth = Integer.parseInt(config("maxStackDepth", "LOGEXTRACT_MAX_STACK_DEPTH", "64"));
      this.captureConsole = Boolean.parseBoolean(config("captureConsole", "LOGEXTRACT_CAPTURE_CONSOLE", "true"));
      String userDir = System.getProperty("user.dir");
      this.module = OriginClassifier.readArtifactId(userDir);
      String cpFile = config("runtimeClasspathFile", "LOGEXTRACT_RUNTIME_CLASSPATH_FILE",
            Path.of(userDir, "target", "runtime-classpath.txt").toString());
      this.classifier = new OriginClassifier(Path.of(cpFile));

      Files.createDirectories(outDir);
      this.appWriter = open(outDir.resolve(config("appFile", "LOGEXTRACT_APP_FILE", "app-logs.jsonl")));
      this.harnessWriter = open(
            outDir.resolve(config("harnessFile", "LOGEXTRACT_HARNESS_FILE", "harness-logs.jsonl")));

      Map<String, Object> j = new LinkedHashMap<>();
      j.put("fork_id", forkId);
      j.put("pid", pid);
      j.put("module", module);
      j.put("started_at", TS.format(startedAt));
      this.jvm = j;
   }

   private static BufferedWriter open(Path p) throws IOException {
      return new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(p, StandardOpenOption.CREATE,
            StandardOpenOption.APPEND, StandardOpenOption.WRITE), StandardCharsets.UTF_8), 1 << 16);
   }

   static String config(String prop, String env, String def) {
      String v = System.getProperty("logextract." + prop);
      if (v == null) {
         v = System.getenv(env);
      }
      return v != null ? v : def;
   }

   /** @return the recorder, or null when extraction is not configured (no output directory). */
   public static Recorder get() {
      Recorder r = instance;
      if (r != null || disabled) {
         return r;
      }
      synchronized (Recorder.class) {
         if (instance == null && !disabled) {
            String dir = config("outputDir", "LOGEXTRACT_OUTPUT_DIR", null);
            if (dir == null || dir.isBlank()) {
               disabled = true;
               return null;
            }
            try {
               Recorder created = new Recorder(Path.of(dir));
               instance = created;
               created.emitLifecycle("fork_started", "Fork started for module " + created.module, "INFO", null, null,
                     null, null, null, null);
               if (created.captureConsole) {
                  ConsoleCapture.install();
               }
            } catch (Exception e) {
               disabled = true;
               ORIGINAL_ERR.println("[logextract] disabled: " + e);
            }
         }
         return instance;
      }
   }

   // ------------------------------------------------------------------ record building

   Map<String, Object> newRecord(String recordType, Instant ts, String level, String logger, String message,
         Thread thread, Origin origin) {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("schema_version", SCHEMA_VERSION);
      r.put("record_type", recordType);
      r.put("stream", origin.stream());
      r.put("run_id", runId);
      r.put("run_label", runLabel);
      r.put("seq", 0L);
      r.put("timestamp", TS.format(ts));
      r.put("elapsed_ms", Math.round(Duration.between(startedAt, ts).toNanos() / 1000.0) / 1000.0);
      r.put("level", level);
      r.put("logger", logger);
      r.put("message", message);
      r.put("message_template", null);
      r.put("arguments", null);
      r.put("throwable", null);
      Map<String, Object> t = new LinkedHashMap<>();
      t.put("name", thread.getName());
      t.put("id", thread.threadId());
      r.put("thread", t);
      r.put("source", null);
      r.put("origin", origin.toMap());
      r.put("jvm", jvm);
      r.put("session", SessionTracker.sessionFor(thread, forkSessionId, module));
      r.put("trace", null);
      r.put("mdc", null);
      r.put("key_values", null);
      r.put("markers", null);
      r.put("lifecycle", null);
      return r;
   }

   /** Assign the sequence number and append the record to the right file. */
   void write(Map<String, Object> record) {
      boolean harness = "harness".equals(record.get("stream"));
      ConsoleCapture.IN_RECORDER.set(Boolean.TRUE);
      try {
         synchronized (this) {
            if (writeFailed) {
               return;
            }
            record.put("seq", ++seq);
            BufferedWriter w = harness ? harnessWriter : appWriter;
            try {
               w.write(Json.toJson(record));
               w.write('\n');
               w.flush();
            } catch (IOException e) {
               writeFailed = true;
               ORIGINAL_ERR.println("[logextract] write failed, capture stopped: " + e);
            }
         }
      } finally {
         ConsoleCapture.IN_RECORDER.remove();
      }
   }

   /** Lifecycle record emitted by the harness listener. */
   void emitLifecycle(String event, String message, String level, SessionTracker.Node node, String status,
         Double durationMs, String reason, Throwable failure, Map<String, Object> extra) {
      Map<String, Object> r = newRecord("lifecycle", Instant.now(), level, LIFECYCLE_LOGGER, message,
            Thread.currentThread(), OriginClassifier.HARNESS_ORIGIN);
      if (node != null) {
         r.put("session", node.toSession("test_thread"));
      }
      r.put("throwable", failure != null ? throwable(failure, 0) : null);
      Map<String, Object> lc = new LinkedHashMap<>();
      lc.put("event", event);
      lc.put("status", status);
      lc.put("duration_ms", durationMs);
      lc.put("reason", reason);
      if (extra != null) {
         lc.putAll(extra);
      }
      r.put("lifecycle", lc);
      write(r);
   }

   // ------------------------------------------------------------------ caller resolution

   /**
    * Result of a stack walk. frame = the statement that logged / printed (first frame outside the plumbing);
    * attributed = first non-JDK frame at or below it, used to classify output that a JDK class emits on behalf of
    * its caller (JUL loggers of the HTTP client, JVM agent warnings...); fromLoggingFramework = console output
    * written by a logging framework appender (already captured as a log record).
    */
   record Caller(StackWalker.StackFrame frame, StackWalker.StackFrame attributed, boolean fromLoggingFramework) {
   }

   static Caller findLogCaller() {
      return walk(LOGGING_PLUMBING, false);
   }

   static Caller findConsoleCaller() {
      return walk(CONSOLE_PLUMBING, true);
   }

   private static Caller walk(String[] plumbing, boolean detectLoggingFramework) {
      return WALKER.walk(s -> {
         StackWalker.StackFrame source = null;
         for (StackWalker.StackFrame f : (Iterable<StackWalker.StackFrame>) s::iterator) {
            String cn = f.getClassName();
            if (source == null) {
               if (detectLoggingFramework && (cn.startsWith("ch.qos.logback.") || cn.startsWith("org.slf4j."))) {
                  return new Caller(null, null, true);
               }
               if (startsWithAny(cn, plumbing)) {
                  continue;
               }
               source = f;
               if (!isJdk(cn)) {
                  return new Caller(f, f, false);
               }
            } else if (!isJdk(cn) && !startsWithAny(cn, plumbing)) {
               return new Caller(source, f, false);
            }
         }
         return new Caller(source, null, false);
      });
   }

   private static boolean isJdk(String cn) {
      return cn.startsWith("java.") || cn.startsWith("jdk.") || cn.startsWith("sun.") || cn.startsWith("com.sun.");
   }

   private static boolean startsWithAny(String s, String[] prefixes) {
      for (String p : prefixes) {
         if (s.startsWith(p)) {
            return true;
         }
      }
      return false;
   }

   static Map<String, Object> source(StackWalker.StackFrame f) {
      if (f == null) {
         return null;
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("class", f.getClassName());
      m.put("method", f.getMethodName());
      m.put("file", f.getFileName());
      m.put("line", f.getLineNumber() >= 0 ? f.getLineNumber() : null);
      return m;
   }

   Origin originOf(Caller caller, String loggerName) {
      if (caller != null) {
         StackWalker.StackFrame f = caller.attributed() != null ? caller.attributed() : caller.frame();
         if (f != null) {
            Origin o = classifier.classify(f.getDeclaringClass());
            if (!"unresolved".equals(o.resolution())) {
               if (caller.attributed() != null && caller.attributed() != caller.frame()) {
                  return new Origin(o.category(), o.module(), o.artifact(), "jdk_caller");
               }
               return o;
            }
         }
      }
      return classifier.classifyLoggerName(loggerName);
   }

   // ------------------------------------------------------------------ throwables

   Map<String, Object> throwable(Throwable t, int depth) {
      if (t == null || depth > 8) {
         return null;
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("class", t.getClass().getName());
      m.put("message", t.getMessage());
      StackTraceElement[] st = t.getStackTrace();
      int n = Math.min(st.length, maxStackDepth);
      List<String> frames = new ArrayList<>(n);
      for (int i = 0; i < n; i++) {
         frames.add(st[i].toString());
      }
      m.put("stack", frames);
      m.put("frames_omitted", st.length - n);
      m.put("cause", t.getCause() != t ? throwable(t.getCause(), depth + 1) : null);
      return m;
   }
}
