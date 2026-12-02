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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import io.github.microcks.logextract.OriginClassifier.Origin;

/**
 * Process-wide singleton that owns the two JSONL output files and builds LogPath standard 1.0.0 records (see
 * projects/microcks/EXTENSION.md). It survives Logback re-configurations (Spring Boot resets the logger context when an
 * application context starts), since appenders only delegate to it.
 */
public final class Recorder {

   static final String SCHEMA_VERSION = "1.0.0";
   static final String PROJECT = "microcks";
   static final String SCHEMA_EXTENSION = PROJECT + "/1.0.0";
   static final String LIFECYCLE_LOGGER = "logpath.lifecycle";
   static final String HARNESS_NAME = "logextract";
   static final String HARNESS_VERSION = "2.0.0";
   static final String APP_FILE = "app-logs.jsonl";
   static final String HARNESS_FILE = "harness-logs.jsonl";

   static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'")
         .withZone(ZoneOffset.UTC);
   private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
   private static final char[] HEX = "0123456789abcdef".toCharArray();
   private static final ThreadLocal<MessageDigest> SHA1 = ThreadLocal.withInitial(() -> {
      try {
         return MessageDigest.getInstance("SHA-1");
      } catch (NoSuchAlgorithmException e) {
         throw new IllegalStateException(e);
      }
   });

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
   final String processId = UUID.randomUUID().toString();
   final long pid = ProcessHandle.current().pid();
   final String module;
   final Instant startedAt = Instant.now();
   /** Frames kept per throwable; 0 = no limit. */
   final int maxStackDepth;
   final boolean captureConsole;
   final String logLevel;
   final OriginClassifier classifier;

   private final Map<String, Object> process;
   private final Map<String, Object> processSession;
   private final BufferedWriter appWriter;
   private final BufferedWriter harnessWriter;
   private long seq;
   private boolean writeFailed;

   private Recorder(Path outDir) throws IOException {
      this.runId = config("runId", "RUN_ID", UUID.randomUUID().toString());
      this.maxStackDepth = Math.max(0, Integer.parseInt(config("maxStackDepth", "MAX_STACK_DEPTH", "0").trim()));
      this.captureConsole = Boolean.parseBoolean(config("captureConsole", "CAPTURE_CONSOLE", "true").trim());
      this.logLevel = config("logLevel", "LOG_LEVEL", "DEBUG").trim().toUpperCase();
      String userDir = System.getProperty("user.dir");
      this.module = OriginClassifier.readArtifactId(userDir);
      String cpFile = config("runtimeClasspathFile", "LOGEXTRACT_RUNTIME_CLASSPATH_FILE",
            Path.of(userDir, "target", "runtime-classpath.txt").toString());
      this.classifier = new OriginClassifier(Path.of(cpFile));

      Files.createDirectories(outDir);
      this.appWriter = open(outDir.resolve(APP_FILE));
      this.harnessWriter = open(outDir.resolve(HARNESS_FILE));

      Map<String, Object> p = new LinkedHashMap<>();
      p.put("id", processId);
      p.put("pid", pid);
      p.put("module", module);
      p.put("started_at", TS.format(startedAt));
      this.process = p;

      Map<String, Object> s = new LinkedHashMap<>();
      s.put("id", processId);
      s.put("key", "process:" + module);
      s.put("scope", SessionTracker.SCOPE_PROCESS);
      s.put("parent_id", null);
      s.put("class_session_id", null);
      s.put("phase", null);
      s.put("attribution", "none");
      this.processSession = s;
   }

   private static BufferedWriter open(Path p) throws IOException {
      return new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(p, StandardOpenOption.CREATE,
            StandardOpenOption.APPEND, StandardOpenOption.WRITE), StandardCharsets.UTF_8), 1 << 16);
   }

   /** System property logextract.&lt;prop&gt;, else environment variable, else default. */
   static String config(String prop, String env, String def) {
      String v = System.getProperty("logextract." + prop);
      if (v == null || v.isBlank()) {
         v = System.getenv(env);
      }
      return v != null && !v.isBlank() ? v : def;
   }

   /** @return the recorder, or null when extraction is not configured (no OUTPUT_DIR). */
   public static Recorder get() {
      Recorder r = instance;
      if (r != null || disabled) {
         return r;
      }
      synchronized (Recorder.class) {
         if (instance == null && !disabled) {
            String dir = config("outputDir", "OUTPUT_DIR", null);
            if (dir == null) {
               disabled = true;
               return null;
            }
            try {
               Recorder created = new Recorder(Path.of(dir));
               instance = created;
               Map<String, Object> details = new LinkedHashMap<>();
               details.put("runtime_version", System.getProperty("java.version"));
               details.put("runtime_vendor", System.getProperty("java.vendor"));
               details.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
               details.put("log_level", created.logLevel);
               created.emitLifecycle("process_started", "Process started for module " + created.module, "INFO",
                     null, null, null, null, null, details);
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

   /**
    * New record with every field of the standard present, in the order of README section 4. The session is the node
    * active right now (any thread), or the process session.
    */
   Map<String, Object> newRecord(String recordType, Instant ts, String level, String logger, String message,
         Thread thread, Origin origin) {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("schema_version", SCHEMA_VERSION);
      r.put("schema_extension", SCHEMA_EXTENSION);
      r.put("record_id", null);
      r.put("run_id", runId);
      r.put("project", PROJECT);
      r.put("process", process);
      r.put("seq", 0L);
      r.put("timestamp", TS.format(ts));
      r.put("stream", origin.stream());
      r.put("record_type", recordType);
      r.put("origin", origin.toMap());
      r.put("level", level);
      r.put("logger", logger);
      r.put("message", message != null ? message : "");
      r.put("message_template", null);
      r.put("message_arguments", null);
      r.put("exception", null);
      r.put("context", new LinkedHashMap<String, Object>());
      r.put("statement_id", null);
      r.put("caller", null);
      Map<String, Object> t = new LinkedHashMap<>();
      t.put("name", thread.getName());
      t.put("id", thread.threadId());
      r.put("thread", t);
      SessionTracker.Node node = SessionTracker.current();
      setSession(r, node, node == null ? null : node.thread == thread ? "test_thread" : "concurrent");
      r.put("lifecycle", null);
      Map<String, Object> ext = new LinkedHashMap<>();
      ext.put("elapsed_ms", Math.round(Duration.between(startedAt, ts).toNanos() / 1000.0) / 1000.0);
      ext.put("trace", null);
      ext.put("key_values", new LinkedHashMap<String, Object>());
      ext.put("markers", new ArrayList<String>());
      r.put("ext", ext);
      return r;
   }

   private void setSession(Map<String, Object> r, SessionTracker.Node node, String attribution) {
      if (node == null) {
         r.put("session", processSession);
         r.put("test", null);
      } else {
         r.put("session", node.toSession(attribution, processId));
         r.put("test", node.toTest());
      }
   }

   /** Compute statement_id, assign seq and record_id, and append the record to the file of its stream. */
   void write(Map<String, Object> record) {
      @SuppressWarnings("unchecked")
      Map<String, Object> caller = (Map<String, Object>) record.get("caller");
      record.put("statement_id", statementId(caller, (String) record.get("message_template")));
      boolean harness = "harness".equals(record.get("stream"));
      ConsoleCapture.IN_RECORDER.set(Boolean.TRUE);
      try {
         synchronized (this) {
            if (writeFailed) {
               return;
            }
            long n = ++seq;
            record.put("record_id", processId + ":" + n);
            record.put("seq", n);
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

   /**
    * statement_id of the standard (README section 8): first 16 hex chars of SHA-1 over
    * "&lt;class&gt;#&lt;method&gt;:&lt;line&gt;|&lt;message_template&gt;", null parts written as "".
    */
   static String statementId(Map<String, Object> caller, String template) {
      if (caller == null) {
         return null;
      }
      Object method = caller.get("method");
      Object line = caller.get("line");
      String key = caller.get("class") + "#" + (method != null ? method : "") + ":" + (line != null ? line : "") + "|"
            + (template != null ? template : "");
      MessageDigest md = SHA1.get();
      md.reset();
      byte[] h = md.digest(key.getBytes(StandardCharsets.UTF_8));
      char[] out = new char[16];
      for (int i = 0; i < 8; i++) {
         out[2 * i] = HEX[(h[i] >> 4) & 0xf];
         out[2 * i + 1] = HEX[h[i] & 0xf];
      }
      return new String(out);
   }

   /**
    * Lifecycle record emitted by the harness. node null = process scope.
    */
   void emitLifecycle(String event, String message, String level, SessionTracker.Node node, String status,
         Double durationMs, String reason, Throwable failure, Map<String, Object> details) {
      Map<String, Object> r = newRecord("lifecycle", Instant.now(), level, LIFECYCLE_LOGGER, message,
            Thread.currentThread(), OriginClassifier.HARNESS_ORIGIN);
      setSession(r, node, "test_thread");
      r.put("exception", failure != null ? StackTraces.toMap(StackTraces.of(failure), maxStackDepth) : null);
      Map<String, Object> lc = new LinkedHashMap<>();
      lc.put("event", event);
      lc.put("status", status);
      lc.put("duration_ms", durationMs);
      lc.put("reason", reason);
      lc.put("details", details != null ? details : new LinkedHashMap<String, Object>());
      r.put("lifecycle", lc);
      write(r);
   }

   /** phase_started record for a test that just entered test_body or after_each. */
   void emitPhaseStarted(SessionTracker.Node node) {
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("phase", node.phase);
      emitLifecycle("phase_started", "Phase " + node.phase + ": " + node.label(), "INFO", node, null, null, null,
            null, details);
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

   static Map<String, Object> caller(StackWalker.StackFrame f) {
      if (f == null) {
         return null;
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("class", f.getClassName());
      m.put("method", f.getMethodName());
      m.put("file", f.getFileName());
      m.put("line", f.getLineNumber() > 0 ? f.getLineNumber() : null);
      return m;
   }

   Origin originOf(Caller caller, String loggerName) {
      if (caller != null) {
         StackWalker.StackFrame f = caller.attributed() != null ? caller.attributed() : caller.frame();
         if (f != null) {
            Origin o = classifier.classify(f.getDeclaringClass());
            if (!"unresolved".equals(o.resolution())) {
               if (caller.attributed() != null && caller.attributed() != caller.frame()) {
                  return new Origin(o.category(), o.module(), o.artifact(), "platform_caller");
               }
               return o;
            }
         }
      }
      return classifier.classifyLoggerName(loggerName);
   }
}
