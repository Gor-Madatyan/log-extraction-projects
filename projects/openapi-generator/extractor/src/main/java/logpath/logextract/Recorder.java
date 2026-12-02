/*
 * LogPath test-log extractor for openapi-generator. Derived from the LogPath dependency-check / atlasmap / ai-git-bot
 * / microcks harnesses
 * (microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import logpath.logextract.OriginClassifier.Origin;

/**
 * Process-wide singleton that owns the two JSONL output files and builds LogPath standard 1.0.0 records with the
 * openapi-generator extension 1.0.0 (see log-extraction/SCHEMA.md). One instance per test JVM (one Surefire fork of
 * modules/openapi-generator). The Logback appender and the console capture only delegate to it, so it survives Logback
 * re-configurations.
 */
public final class Recorder {

   static final String SCHEMA_VERSION = "1.0.0";
   static final String PROJECT = "openapi-generator";
   static final String SCHEMA_EXTENSION = PROJECT + "/1.0.0";
   static final String LIFECYCLE_LOGGER = "logpath.lifecycle";
   static final String HARNESS_NAME = "logextract";
   static final String HARNESS_VERSION = "1.0.0";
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
   private static final String[] LOGGING_PLUMBING = { "logpath.logextract.", "ch.qos.logback.", "org.slf4j.",
         "org.apache.logging.", "org.apache.log4j.", "org.apache.commons.logging.", "java.util.logging.",
         "sun.util.logging.", "jdk.internal.", "java.lang.reflect.", "java.lang.invoke.", "java.lang.System$",
         "org.springframework.core.log.", "org.springframework.boot.logging.", "org.jboss.logging.",
         "io.netty.util.internal.logging.", "org.eclipse.jetty.util.log.", "org.apache.kafka.common.utils.LogContext", "com.typesafe.scalalogging.",
         "org.codehaus.groovy.", "groovy.lang.",
         // openapi-generator's own wrapper (an SLF4J LoggerWrapper that drops repeated messages): the statement is
         // the frame that called OnceLogger, not OnceLogger itself.
         "org.openapitools.codegen.utils.OnceLogger" };
   /** Frames belonging to console plumbing (System.out / System.err writes). */
   private static final String[] CONSOLE_PLUMBING = { "logpath.logextract.", "java.io.", "sun.nio.",
         "org.springframework.boot.test.system.", "org.apache.maven.surefire.", "jdk.internal.", "java.lang.reflect.",
         "java.lang.invoke.", "java.lang.Throwable", "java.lang.ThreadGroup", "java.lang.Thread", "java.util.Formatter",
         "org.codehaus.groovy.", "groovy.lang." };
   /** Console output written by these frames comes from a logging framework appender and is already recorded. */
   private static final String[] LOGGING_FRAMEWORK_OUTPUT = { "ch.qos.logback.", "org.slf4j.",
         "org.apache.logging.log4j.", "org.apache.log4j." };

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
   /**
    * Records held back while TestNG runs a @BeforeMethod or a data provider: testng-engine reports the node those belong
    * to only afterwards (see TestNgPhaseListener). Kind of the open buffer, or null when records are written directly.
    */
   private String bufferKind;
   private final List<Buffered> buffered = new ArrayList<>();

   /** A held-back record and the thread that emitted it (for session.attribution at flush time). */
   private record Buffered(Map<String, Object> record, Thread thread, String kind) {
   }

   static final String BUFFER_DATA_PROVIDER = "data_provider";
   static final String BUFFER_BEFORE_METHOD = "before_method";

   private Recorder(Path outDir) throws IOException {
      this.runId = config("runId", "RUN_ID", UUID.randomUUID().toString());
      this.maxStackDepth = Math.max(0, Integer.parseInt(config("maxStackDepth", "MAX_STACK_DEPTH", "0").trim()));
      this.captureConsole = Boolean.parseBoolean(config("captureConsole", "CAPTURE_CONSOLE", "true").trim());
      this.logLevel = config("logLevel", "LOG_LEVEL", "DEBUG").trim().toUpperCase();
      // Surefire starts each fork in the module directory.
      String userDir = System.getProperty("user.dir");
      this.module = OriginClassifier.readArtifactId(userDir);
      String appCp = config("appClasspathFile", "LOGEXTRACT_APP_CLASSPATH_FILE", "/opt/logextract/app-classpath.txt");
      this.classifier = new OriginClassifier(Path.of(appCp), Path.of(userDir));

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
      t.put("id", thread.getId()); // JDK 17: Thread.threadId() needs 19+
      r.put("thread", t);
      SessionTracker.Node node = SessionTracker.current();
      setSession(r, node, node == null ? null : node.thread == thread ? "test_thread" : "concurrent");
      r.put("lifecycle", null);
      Map<String, Object> ext = new LinkedHashMap<>();
      ext.put("elapsed_ms", Math.round(Duration.between(startedAt, ts).toNanos() / 1000.0) / 1000.0);
      ext.put("markers", new ArrayList<String>());
      ext.put("location_id", null);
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

   /**
    * One logging-framework event, whatever the backend. Must be called synchronously on the thread that issued the
    * log statement: the caller is found by walking the current stack.
    *
    * @param threadName name reported by the framework (differs from the current thread only for replayed events)
    */
   void recordLog(Instant ts, String level, String logger, String message, String template,
         Object[] args, StackTraces.View throwable, Map<String, String> mdc, String threadName,
         List<String> markers) {
      Caller caller = findLogCaller();
      Origin origin = originOf(caller, logger);
      Thread thread = Thread.currentThread();
      Map<String, Object> r = newRecord("log", ts, level, logger, message, thread, origin);
      if (threadName != null && !thread.getName().equals(threadName)) {
         @SuppressWarnings("unchecked")
         Map<String, Object> t = (Map<String, Object>) r.get("thread");
         t.put("name", threadName);
         t.put("id", null);
      }
      r.put("message_template", template);
      if (template != null) {
         List<String> a = new ArrayList<>(args != null ? args.length : 0);
         if (args != null) {
            for (Object o : args) {
               a.add(safeToString(o));
            }
         }
         r.put("message_arguments", a);
      }
      r.put("exception", StackTraces.toMap(throwable, maxStackDepth));
      if (mdc != null && !mdc.isEmpty()) {
         r.put("context", new LinkedHashMap<String, Object>(mdc));
      }
      r.put("caller", caller(caller.frame()));
      if (markers != null && !markers.isEmpty()) {
         @SuppressWarnings("unchecked")
         Map<String, Object> ext = (Map<String, Object>) r.get("ext");
         ext.put("markers", new ArrayList<>(markers));
      }
      write(r);
   }

   static String safeToString(Object o) {
      if (o == null) {
         return null;
      }
      try {
         return String.valueOf(o);
      } catch (RuntimeException e) {
         return o.getClass().getName() + "@<toString failed>";
      }
   }

   /**
    * Compute statement_id, assign seq and record_id, and append the record to the file of its stream. While a buffer is
    * open (TestNG @BeforeMethod / data provider), every record except lifecycle records is held back instead, in
    * emission order, until {@link #flushBuffered} assigns it its session.
    */
   void write(Map<String, Object> record) {
      @SuppressWarnings("unchecked")
      Map<String, Object> caller = (Map<String, Object>) record.get("caller");
      record.put("statement_id", statementId(caller, (String) record.get("message_template")));
      @SuppressWarnings("unchecked")
      Map<String, Object> ext = (Map<String, Object>) record.get("ext");
      ext.put("location_id", locationId(caller));
      ConsoleCapture.IN_RECORDER.set(Boolean.TRUE);
      try {
         synchronized (this) {
            if (bufferKind != null && !"lifecycle".equals(record.get("record_type"))) {
               buffered.add(new Buffered(record, Thread.currentThread(), bufferKind));
               return;
            }
            writeNow(record);
         }
      } finally {
         ConsoleCapture.IN_RECORDER.remove();
      }
   }

   /** Opens (or switches) the buffer; records written from now on are held back. */
   synchronized void openBuffer(String kind) {
      bufferKind = kind;
   }

   /**
    * Writes held-back records into the given session (null = the current one), in emission order. With
    * {@code dataProviderOnly}, only the leading data-provider records are written (they belong to the data-provider
    * container that just started) and a @BeforeMethod buffer stays open for the test that follows; otherwise every
    * held-back record is written and the buffer is closed.
    */
   void flushBuffered(SessionTracker.Node node, boolean dataProviderOnly) {
      ConsoleCapture.IN_RECORDER.set(Boolean.TRUE);
      try {
         synchronized (this) {
            int n = 0;
            while (n < buffered.size() && (!dataProviderOnly || BUFFER_DATA_PROVIDER.equals(buffered.get(n).kind()))) {
               n++;
            }
            SessionTracker.Node target = node != null ? node : SessionTracker.current();
            for (Buffered b : buffered.subList(0, n)) {
               setSession(b.record(), target, target == null ? null : target.thread == b.thread() ? "test_thread"
                     : "concurrent");
               writeNow(b.record());
            }
            buffered.subList(0, n).clear();
            // A data-provider-only flush leaves a @BeforeMethod buffer open for the test that follows.
            if (!dataProviderOnly || BUFFER_DATA_PROVIDER.equals(bufferKind)) {
               bufferKind = null;
            }
         }
      } finally {
         ConsoleCapture.IN_RECORDER.remove();
      }
   }

   /** Assigns seq and record_id and appends the record to its file. Caller holds the monitor. */
   private void writeNow(Map<String, Object> record) {
      if (writeFailed) {
         return;
      }
      long n = ++seq;
      record.put("record_id", processId + ":" + n);
      record.put("seq", n);
      BufferedWriter w = "harness".equals(record.get("stream")) ? harnessWriter : appWriter;
      try {
         w.write(Json.toJson(record));
         w.write('\n');
         w.flush();
      } catch (IOException e) {
         writeFailed = true;
         ORIGINAL_ERR.println("[logextract] write failed, capture stopped: " + e);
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
      return sha16(caller.get("class") + "#" + (method != null ? method : "") + ":" + (line != null ? line : "") + "|"
            + (template != null ? template : ""));
   }

   /**
    * ext.location_id: first 16 hex chars of SHA-1 over "&lt;class&gt;#&lt;method&gt;:&lt;line&gt;" (statement_id
    * without the template). Stable across runs also for statements that build their message by string concatenation,
    * whose "template" carries run-specific values. null iff caller is null.
    */
   static String locationId(Map<String, Object> caller) {
      if (caller == null) {
         return null;
      }
      Object method = caller.get("method");
      Object line = caller.get("line");
      return sha16(caller.get("class") + "#" + (method != null ? method : "") + ":" + (line != null ? line : ""));
   }

   private static String sha16(String key) {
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
    * its caller (JUL loggers, uncaught-exception handlers...); fromLoggingFramework = console output written by a
    * logging framework appender (already captured as a log record).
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
               if (detectLoggingFramework && startsWithAny(cn, LOGGING_FRAMEWORK_OUTPUT)) {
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
