package logpath.capture;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes records to {@code app-logs.jsonl} and {@code harness-logs.jsonl} in the LogPath standard 1.0.0 format
 * (log-record-standard/README.md). One lock and one sequence counter cover both files, so {@code seq} gives a
 * total order across them.
 */
public final class LogSink {

    public static final String SCHEMA_VERSION = "1.0.0";
    public static final String SCHEMA_EXTENSION = "pf4j/1.0.0";
    public static final String APP_FILE = "app-logs.jsonl";
    public static final String HARNESS_FILE = "harness-logs.jsonl";
    public static final String LIFECYCLE_LOGGER = "logpath.lifecycle";

    /** Fields of one record that the producer fills in; the sink adds ids, time, thread and session. */
    public static final class Entry {
        /** origin object; see {@link CodeOrigin} */
        public Map<String, Object> origin;
        /** log, stdout, stderr or lifecycle */
        public String recordType;
        public String level;
        public String logger;
        public String message;
        public String template;
        public List<String> arguments;
        public CodeOrigin.Caller caller;
        public Throwable throwable;
        public Map<String, String> context;
        public Map<String, Object> lifecycle;
        /** session to attach instead of the active one (skipped nodes) */
        public TestContext.Snapshot session;
    }

    private static final class Holder {
        static final LogSink INSTANCE = new LogSink(CaptureConfig.get());
    }

    private final CaptureConfig config;
    private final ProcessInfo process = ProcessInfo.get();
    private final Path appFile;
    private final Path harnessFile;
    private Writer app;
    private Writer harness;
    private long seq;
    private long appCount;
    private long harnessCount;
    private boolean closed;
    private boolean closedCleanly;
    private volatile Throwable failure;

    private LogSink(CaptureConfig config) {
        this.config = config;
        this.appFile = config.outputDir.resolve(APP_FILE);
        this.harnessFile = config.outputDir.resolve(HARNESS_FILE);
        try {
            Files.createDirectories(config.outputDir);
            app = open(appFile);
            harness = open(harnessFile);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot open log output files in " + config.outputDir, e);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(this::close, "log-capture-shutdown"));
    }

    public static LogSink get() {
        return Holder.INSTANCE;
    }

    public void emit(Entry entry) {
        TestContext.Snapshot ctx = entry.session != null ? entry.session : TestContext.current();
        Thread thread = Thread.currentThread();
        boolean toApp = CodeOrigin.isApp(entry.origin);

        // build everything that may call into foreign code (toString, stack traces) outside the lock
        Map<String, Object> caller = entry.caller == null ? null : entry.caller.toMap();
        String statementId = entry.caller == null ? null : statementId(entry.caller, entry.template);
        Map<String, Object> exception = exception(entry.throwable, config.maxStackDepth);
        Map<String, Object> threadMap = new LinkedHashMap<>();
        threadMap.put("name", thread.getName());
        threadMap.put("id", thread.getId());
        Map<String, Object> session = ctx.session(thread);
        Map<String, ?> context = entry.context == null ? Collections.emptyMap() : entry.context;

        synchronized (this) {
            if (closed) {
                return;
            }
            long n = ++seq;
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("schema_version", SCHEMA_VERSION);
            record.put("schema_extension", SCHEMA_EXTENSION);
            record.put("record_id", process.id + ":" + n);
            record.put("run_id", config.runId);
            record.put("project", config.project);
            record.put("process", process.map);
            record.put("seq", n);
            record.put("timestamp", Instant.now().toString());
            record.put("stream", toApp ? "app" : "harness");
            record.put("record_type", entry.recordType);
            record.put("origin", entry.origin);
            record.put("level", entry.level);
            record.put("logger", entry.logger);
            record.put("message", entry.message == null ? "" : entry.message);
            record.put("message_template", entry.template);
            record.put("message_arguments", entry.template == null ? null : entry.arguments == null ? Collections.emptyList() : entry.arguments);
            record.put("exception", exception);
            record.put("context", context);
            record.put("statement_id", statementId);
            record.put("caller", caller);
            record.put("thread", threadMap);
            record.put("session", session);
            record.put("test", ctx.test);
            record.put("lifecycle", entry.lifecycle);
            record.put("ext", Collections.emptyMap());
            try {
                Writer out = toApp ? app : harness;
                out.write(Json.write(record));
                out.write('\n');
                if (toApp) {
                    appCount++;
                } else {
                    harnessCount++;
                }
            } catch (IOException | RuntimeException e) {
                // never break the code under test; the run ends with exit code 3
                if (failure == null) {
                    failure = e;
                }
            }
        }
    }

    public synchronized void flush() {
        try {
            if (!closed) {
                app.flush();
                harness.flush();
            }
        } catch (IOException e) {
            if (failure == null) {
                failure = e;
            }
        }
    }

    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            app.close();
            harness.close();
            closedCleanly = failure == null;
        } catch (IOException e) {
            if (failure == null) {
                failure = e;
            }
        }
    }

    /** True once both files were closed without any write error. */
    public synchronized boolean closedCleanly() {
        return closedCleanly;
    }

    /** First write error, or null. */
    public Throwable failure() {
        return failure;
    }

    public synchronized long seq() {
        return seq;
    }

    public synchronized long appCount() {
        return appCount;
    }

    public synchronized long harnessCount() {
        return harnessCount;
    }

    public Path appFile() {
        return appFile;
    }

    public Path harnessFile() {
        return harnessFile;
    }

    static Map<String, Object> exception(Throwable t, int maxDepth) {
        if (t == null) {
            return null;
        }
        StringWriter trace = new StringWriter();
        int omitted = 0;
        try (PrintWriter pw = new PrintWriter(trace)) {
            if (maxDepth <= 0) {
                t.printStackTrace(pw);
            } else {
                omitted = render(pw, t, new StackTraceElement[0], "", "", maxDepth,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
            }
        } catch (RuntimeException e) {
            trace.write("[FAILED to render stack trace: " + e + "]");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("class", t.getClass().getName());
        map.put("message", safeMessage(t));
        map.put("stack_trace", trace.toString());
        map.put("frames_omitted", omitted);
        return map;
    }

    /**
     * {@link Throwable#printStackTrace()} format with at most {@code maxDepth} frames per throwable.
     *
     * @return the number of frames left out
     */
    private static int render(PrintWriter pw, Throwable t, StackTraceElement[] enclosing, String caption,
                              String prefix, int maxDepth, Set<Throwable> seen) {
        if (!seen.add(t)) {
            pw.println(prefix + caption + "[CIRCULAR REFERENCE: " + t + "]");
            return 0;
        }
        StackTraceElement[] trace = t.getStackTrace();
        int m = trace.length - 1;
        int n = enclosing.length - 1;
        while (m >= 0 && n >= 0 && trace[m].equals(enclosing[n])) {
            m--;
            n--;
        }
        int inCommon = trace.length - 1 - m;
        pw.println(prefix + caption + t);
        int shown = Math.min(m + 1, maxDepth);
        for (int i = 0; i < shown; i++) {
            pw.println(prefix + "\tat " + trace[i]);
        }
        int omitted = m + 1 - shown;
        if (omitted > 0) {
            pw.println(prefix + "\t... " + omitted + " frames omitted (MAX_STACK_DEPTH)");
        }
        if (inCommon != 0) {
            pw.println(prefix + "\t... " + inCommon + " more");
        }
        for (Throwable s : t.getSuppressed()) {
            omitted += render(pw, s, trace, "Suppressed: ", prefix + "\t", maxDepth, seen);
        }
        Throwable cause = t.getCause();
        if (cause != null) {
            omitted += render(pw, cause, trace, "Caused by: ", prefix, maxDepth, seen);
        }
        return omitted;
    }

    private static String safeMessage(Throwable t) {
        try {
            return t.getMessage();
        } catch (RuntimeException e) {
            return "[FAILED getMessage(): " + e + "]";
        }
    }

    /** Standard section 8: first 16 hex chars of SHA-1 over "class#method:line|template", null parts as "". */
    static String statementId(CodeOrigin.Caller caller, String template) {
        String key = caller.className + '#' + nz(caller.method) + ':' + (caller.line == null ? "" : caller.line)
            + '|' + nz(template);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static Writer open(Path file) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8), 1 << 16);
    }

}
