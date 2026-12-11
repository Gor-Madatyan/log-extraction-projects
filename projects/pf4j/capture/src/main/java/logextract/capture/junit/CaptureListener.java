package logextract.capture.junit;

import logextract.capture.CodeOrigin;
import logextract.capture.LogSink;
import logextract.capture.StreamCapture;
import logextract.capture.TestContext;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps {@link TestContext} in step with the JUnit Platform and writes the lifecycle records (standard section
 * 7: container and test start/finish, phase changes, skips) that delimit sessions and carry test outcomes.
 * <p>
 * Containers are every node below the engine root: test classes, nested classes, parameterised templates.
 */
public class CaptureListener implements TestExecutionListener {

    private final Map<String, Long> startNanos = new ConcurrentHashMap<>();

    public int testsFound;
    public int containersFound;
    public int testsSuccessful;
    public int testsFailed;
    public int testsAborted;
    public int testsSkipped;
    public int containersFailed;

    @Override
    public void testPlanExecutionStarted(TestPlan plan) {
        for (TestIdentifier root : plan.getRoots()) {
            count(plan, root);
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("tests_found", testsFound);
        emit("plan_started", null, null, null, details, null, null,
            "Test plan started: " + testsFound + " tests in " + containersFound + " containers");
    }

    private void count(TestPlan plan, TestIdentifier node) {
        for (TestIdentifier child : plan.getChildren(node)) {
            if (child.isTest()) {
                testsFound++;
            }
            if (child.isContainer()) {
                containersFound++;
            }
            count(plan, child);
        }
    }

    @Override
    public void executionStarted(TestIdentifier id) {
        if (!tracked(id)) {
            return;
        }
        startNanos.put(id.getUniqueId(), System.nanoTime());
        TestSource source = id.getSource().orElse(null);
        if (id.isTest()) {
            TestContext.testStarted(id.getUniqueId(), methodName(id), id.getDisplayName());
            emit("test_started", null, null, null, null, null, null, "Test started: " + describe(id));
        } else {
            TestContext.containerStarted(id.getUniqueId(), className(id), templateMethod(id), id.getDisplayName());
            emit("container_started", null, null, null, null, null, null, "Container started: " + describe(id));
            if (source instanceof ClassSource) {
                console().println("[CLASS] " + ((ClassSource) source).getClassName());
            }
        }
    }

    @Override
    public void executionFinished(TestIdentifier id, TestExecutionResult result) {
        if (!tracked(id)) {
            return;
        }
        Long start = startNanos.remove(id.getUniqueId());
        double durationMs = start == null ? 0.0 : (System.nanoTime() - start) / 1_000_000.0;
        String status = result.getStatus().name();
        Throwable failure = result.getThrowable().orElse(null);
        String reason = result.getStatus() == TestExecutionResult.Status.ABORTED && failure != null
            ? String.valueOf(failure.getMessage()) : null;

        if (id.isTest()) {
            switch (result.getStatus()) {
                case SUCCESSFUL: testsSuccessful++; break;
                case FAILED: testsFailed++; break;
                default: testsAborted++; break;
            }
            emit("test_finished", status, durationMs, reason, null, failure, null,
                "Test finished: " + describe(id) + " " + status);
            TestContext.testFinished(id.getUniqueId());
            console().printf("  [%s] %s (%.0f ms)%n", label(status), id.getDisplayName(), durationMs);
            if (failure != null) {
                console().println("      " + failure);
            }
            LogSink.get().flush();
        } else {
            if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                containersFailed++;
                console().println("  [CONTAINER FAILED] " + id.getDisplayName() + ": " + failure);
            }
            emit("container_finished", status, durationMs, reason, null, failure, null,
                "Container finished: " + describe(id) + " " + status);
            TestContext.containerFinished(id.getUniqueId());
        }
    }

    @Override
    public void executionSkipped(TestIdentifier id, String reason) {
        if (!tracked(id)) {
            return;
        }
        if (id.isTest()) {
            testsSkipped++;
        }
        TestContext.Snapshot session = TestContext.skipped(id.getUniqueId(), id.isTest(), className(id),
            id.isTest() ? methodName(id) : templateMethod(id), id.getDisplayName());
        emit("skipped", "SKIPPED", null, reason, null, null, session, "Skipped: " + describe(id) + " (" + reason + ")");
        console().println("  [SKIP] " + id.getDisplayName() + " - " + reason);
    }

    /** Called by {@link PhaseTrackingExtension}. */
    static void phaseChanged(String uniqueId, String phase) {
        if (TestContext.phase(uniqueId, phase)) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("phase", phase);
            emit("phase_started", null, null, null, details, null, null, "Phase started: " + phase);
        }
    }

    /** Writes one lifecycle record to harness-logs.jsonl. */
    public static void emit(String event, String status, Double durationMs, String reason, Map<String, Object> details,
                            Throwable failure, TestContext.Snapshot session, String message) {
        Map<String, Object> lifecycle = new LinkedHashMap<>();
        lifecycle.put("event", event);
        lifecycle.put("status", status);
        lifecycle.put("duration_ms", durationMs);
        lifecycle.put("reason", reason);
        lifecycle.put("details", details == null ? new LinkedHashMap<>() : details);

        LogSink.Entry entry = new LogSink.Entry();
        entry.origin = CodeOrigin.harness();
        entry.recordType = "lifecycle";
        entry.level = "FAILED".equals(status) ? "ERROR"
            : "ABORTED".equals(status) || "SKIPPED".equals(status) ? "WARN" : "INFO";
        entry.logger = LogSink.LIFECYCLE_LOGGER;
        entry.message = message;
        entry.throwable = failure;
        entry.lifecycle = lifecycle;
        entry.session = session;
        LogSink.get().emit(entry);
    }

    /** Everything but the engine root is a session. */
    private static boolean tracked(TestIdentifier id) {
        return id.isTest() || id.getParentId().isPresent();
    }

    private static String className(TestIdentifier id) {
        TestSource source = id.getSource().orElse(null);
        if (source instanceof ClassSource) {
            return ((ClassSource) source).getClassName();
        }
        if (source instanceof MethodSource) {
            return ((MethodSource) source).getClassName();
        }
        return id.getDisplayName();
    }

    private static String methodName(TestIdentifier id) {
        TestSource source = id.getSource().orElse(null);
        return source instanceof MethodSource ? ((MethodSource) source).getMethodName() : id.getDisplayName();
    }

    /** Method of a container that has one (parameterised / repeated test template), else null. */
    private static String templateMethod(TestIdentifier id) {
        TestSource source = id.getSource().orElse(null);
        return source instanceof MethodSource ? ((MethodSource) source).getMethodName() : null;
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
