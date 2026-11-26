package logpath.capture.junit;

import logpath.capture.CodeOrigin;
import logpath.capture.LogSink;
import logpath.capture.StreamCapture;
import logpath.capture.TestContext;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;

import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps {@link TestContext} in step with the JUnit Platform and writes the lifecycle records (class and test
 * start/finish, phase changes, skips) that delimit sessions and carry test outcomes.
 */
public class CaptureListener implements TestExecutionListener {

    private final Map<String, Long> startNanos = new ConcurrentHashMap<>();

    public int testsSucceeded;
    public int testsFailed;
    public int testsAborted;
    public int testsSkipped;
    public int classesFailed;

    @Override
    public void executionStarted(TestIdentifier id) {
        startNanos.put(id.getUniqueId(), System.nanoTime());
        TestSource source = id.getSource().orElse(null);
        if (id.isTest()) {
            MethodSource method = source instanceof MethodSource ? (MethodSource) source : null;
            TestContext.testStarted(id.getUniqueId(),
                method == null ? null : method.getClassName(),
                method == null ? id.getDisplayName() : method.getMethodName(),
                id.getDisplayName());
            lifecycle("test_started", null, null, null, null, "Test started: " + describe(id));
        } else if (source instanceof ClassSource) {
            TestContext.classStarted(((ClassSource) source).getClassName(), id.getUniqueId());
            lifecycle("class_started", null, null, null, null, "Class started: " + ((ClassSource) source).getClassName());
            console().println("[CLASS] " + ((ClassSource) source).getClassName());
        }
    }

    @Override
    public void executionFinished(TestIdentifier id, TestExecutionResult result) {
        Long start = startNanos.remove(id.getUniqueId());
        Double durationMs = start == null ? null : (System.nanoTime() - start) / 1_000_000.0;
        String status = result.getStatus().name();
        Throwable failure = result.getThrowable().orElse(null);
        TestSource source = id.getSource().orElse(null);

        if (id.isTest()) {
            switch (result.getStatus()) {
                case SUCCESSFUL: testsSucceeded++; break;
                case FAILED: testsFailed++; break;
                default: testsAborted++; break;
            }
            lifecycle("test_finished", status, durationMs, null, failure,
                "Test finished: " + describe(id) + " " + status);
            TestContext.testFinished(id.getUniqueId());
            console().printf("  [%s] %s (%.0f ms)%n", label(status), id.getDisplayName(), durationMs == null ? 0.0 : durationMs);
            if (failure != null) {
                console().println("      " + failure);
            }
            LogSink.get().flush();
        } else if (source instanceof ClassSource) {
            if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                classesFailed++;
                console().println("  [CLASS FAILED] " + failure);
            }
            lifecycle("class_finished", status, durationMs, null, failure,
                "Class finished: " + ((ClassSource) source).getClassName() + " " + status);
            TestContext.classFinished(id.getUniqueId());
        }
    }

    @Override
    public void executionSkipped(TestIdentifier id, String reason) {
        TestSource source = id.getSource().orElse(null);
        if (!id.isTest() && !(source instanceof ClassSource)) {
            return;
        }
        if (id.isTest()) {
            testsSkipped++;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("kind", id.isTest() ? "test" : "class");
        details.put("unique_id", id.getUniqueId());
        details.put("display_name", id.getDisplayName());
        if (source instanceof MethodSource) {
            details.put("class", ((MethodSource) source).getClassName());
            details.put("method", ((MethodSource) source).getMethodName());
        } else if (source instanceof ClassSource) {
            details.put("class", ((ClassSource) source).getClassName());
        }
        emit("test_skipped", "SKIPPED", null, reason, details, null, "Skipped: " + describe(id) + " (" + reason + ")");
        console().println("  [SKIP] " + id.getDisplayName() + " - " + reason);
    }

    /** Called by {@link PhaseTrackingExtension}. */
    static void phaseChanged(String uniqueId, String phase) {
        if (TestContext.phase(uniqueId, phase)) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("phase", phase);
            emit("phase_started", null, null, null, details, null, "Phase started: " + phase);
        }
    }

    private static void lifecycle(String event, String status, Double durationMs, String reason, Throwable failure, String message) {
        emit(event, status, durationMs, reason, null, failure, message);
    }

    /** Writes one lifecycle record to harness-logs.jsonl. */
    public static void emit(String event, String status, Double durationMs, String reason,
                            Map<String, Object> details, Throwable failure, String message) {
        Map<String, Object> lifecycle = new LinkedHashMap<>();
        lifecycle.put("event", event);
        lifecycle.put("status", status);
        lifecycle.put("duration_ms", durationMs);
        lifecycle.put("reason", reason);
        lifecycle.put("details", details);

        LogSink.Entry entry = new LogSink.Entry();
        entry.origin = CodeOrigin.HARNESS;
        entry.sourceType = "lifecycle";
        entry.level = "FAILED".equals(status) ? "ERROR" : "ABORTED".equals(status) ? "WARN" : "INFO";
        entry.logger = "harness.lifecycle";
        entry.message = message;
        entry.throwable = failure;
        entry.lifecycle = lifecycle;
        LogSink.get().emit(entry);
    }

    private static String describe(TestIdentifier id) {
        TestSource source = id.getSource().orElse(null);
        if (source instanceof MethodSource) {
            MethodSource method = (MethodSource) source;
            return method.getClassName() + "#" + method.getMethodName() + "(" + method.getMethodParameterTypes() + ")";
        }
        if (source instanceof ClassSource) {
            return ((ClassSource) source).getClassName();
        }
        return id.getUniqueId();
    }

    private static String label(String status) {
        switch (status) {
            case "SUCCESSFUL": return "PASS";
            case "FAILED": return "FAIL";
            default: return "ABORT";
        }
    }

    private static PrintStream console() {
        return StreamCapture.console();
    }

}
