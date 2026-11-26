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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes records to {@code app-logs.jsonl} and {@code harness-logs.jsonl}. One lock and one sequence counter
 * cover both files, so {@code seq} gives a total order across them.
 */
public final class LogSink {

    public static final String SCHEMA_VERSION = "1.0.0";
    public static final String APP_FILE = "app-logs.jsonl";
    public static final String HARNESS_FILE = "harness-logs.jsonl";

    /** Fields of one record that the producer fills in; the sink adds ids, time, thread and context. */
    public static final class Entry {
        public String origin;
        public String sourceType;
        public String level;
        public String logger;
        public String message;
        public String template;
        public List<String> params;
        public CodeOrigin.Caller caller;
        public Throwable throwable;
        public Map<String, String> mdc;
        public Map<String, Object> lifecycle;
    }

    private static final class Holder {
        static final LogSink INSTANCE = new LogSink(CaptureConfig.get());
    }

    private final CaptureConfig config;
    private final Path appFile;
    private final Path harnessFile;
    private Writer app;
    private Writer harness;
    private long seq;
    private long appCount;
    private long harnessCount;
    private boolean closed;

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
        TestContext.Snapshot ctx = TestContext.current();
        Thread thread = Thread.currentThread();
        boolean toApp = CodeOrigin.APP.equals(entry.origin);

        // build everything that may call into foreign code (toString, stack traces) outside the lock
        Map<String, Object> caller = entry.caller == null ? null : entry.caller.toMap();
        String statementId = entry.caller == null ? null : statementId(entry.caller, entry.template);
        Map<String, Object> exception = exception(entry.throwable);
        Map<String, Object> threadMap = new LinkedHashMap<>();
        threadMap.put("name", thread.getName());
        threadMap.put("id", thread.getId());
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("session_id", ctx.sessionId);
        session.put("scope", ctx.scope);

        synchronized (this) {
            if (closed) {
                return;
            }
            long n = ++seq;
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("schema_version", SCHEMA_VERSION);
            record.put("record_id", config.runId + ":" + n);
            record.put("seq", n);
            record.put("timestamp", Instant.now().toString());
            record.put("run_id", config.runId);
            record.put("project", config.project);
            record.put("stream", toApp ? "app" : "harness");
            record.put("origin", entry.origin);
            record.put("source_type", entry.sourceType);
            record.put("level", entry.level);
            record.put("logger", entry.logger);
            record.put("message", entry.message == null ? "" : entry.message);
            record.put("template", entry.template);
            record.put("params", entry.params);
            record.put("statement_id", statementId);
            record.put("caller", caller);
            record.put("thread", threadMap);
            record.put("exception", exception);
            record.put("mdc", entry.mdc == null ? Collections.emptyMap() : entry.mdc);
            record.put("session", session);
            record.put("test", ctx.test);
            record.put("lifecycle", entry.lifecycle);
            try {
                Writer out = toApp ? app : harness;
                out.write(Json.write(record));
                out.write('\n');
                if (toApp) {
                    appCount++;
                } else {
                    harnessCount++;
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot write log record", e);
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
            throw new IllegalStateException(e);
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
        } catch (IOException e) {
            // nothing more to do during shutdown
        }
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

    static Map<String, Object> exception(Throwable t) {
        if (t == null) {
            return null;
        }
        StringWriter trace = new StringWriter();
        try (PrintWriter pw = new PrintWriter(trace)) {
            t.printStackTrace(pw);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("class", t.getClass().getName());
        map.put("message", t.getMessage());
        map.put("stack_trace", trace.toString());
        return map;
    }

    private static String statementId(CodeOrigin.Caller caller, String template) {
        String key = caller.className + '#' + caller.method + ':' + caller.line + '|' + (template == null ? "" : template);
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

    private static Writer open(Path file) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8), 1 << 16);
    }

}
