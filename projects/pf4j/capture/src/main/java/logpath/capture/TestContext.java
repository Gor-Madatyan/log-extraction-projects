package logpath.capture;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Which test class / test / phase is executing right now.
 * <p>
 * The JUnit Platform runs tests sequentially here (no parallel execution is configured), so one global
 * context is correct, and it also covers threads that the code under test starts. Writers are the JUnit
 * listener and the phase extension; readers take an immutable {@link Snapshot} per log record.
 */
public final class TestContext {

    public static final String BEFORE_ALL = "before_all";
    public static final String BEFORE_EACH = "before_each";
    public static final String TEST_BODY = "test_body";
    public static final String AFTER_EACH = "after_each";
    public static final String AFTER_ALL = "after_all";

    /** Immutable view of the context, attached to each record. */
    public static final class Snapshot {
        public final String scope;
        public final String sessionId;
        /** The "test" object of the record, or null in run scope. */
        public final Map<String, Object> test;

        Snapshot(String scope, String sessionId, Map<String, Object> test) {
            this.scope = scope;
            this.sessionId = sessionId;
            this.test = test;
        }
    }

    public static final class ClassCtx {
        public final String engine;
        public final String className;
        public final String uniqueId;
        public final String executionId = UUID.randomUUID().toString();
        public final long startNanos = System.nanoTime();
        public boolean anyTestFinished;

        ClassCtx(String engine, String className, String uniqueId) {
            this.engine = engine;
            this.className = className;
            this.uniqueId = uniqueId;
        }
    }

    public static final class TestCtx {
        public final String uniqueId;
        public final String method;
        public final String displayName;
        public final String executionId = UUID.randomUUID().toString();
        public final long startNanos = System.nanoTime();
        public String phase = BEFORE_EACH;

        TestCtx(String uniqueId, String method, String displayName) {
            this.uniqueId = uniqueId;
            this.method = method;
            this.displayName = displayName;
        }
    }

    private static final Deque<ClassCtx> classes = new ArrayDeque<>();
    private static TestCtx test;
    private static volatile Snapshot current = runSnapshot();

    private TestContext() {
    }

    public static Snapshot current() {
        return current;
    }

    public static synchronized void classStarted(String className, String uniqueId) {
        classes.push(new ClassCtx(engineOf(uniqueId), className, uniqueId));
        refresh();
    }

    /** @return the class context that ended, or null if {@code uniqueId} is not the innermost active class */
    public static synchronized ClassCtx classFinished(String uniqueId) {
        ClassCtx top = classes.peek();
        if (top == null || !top.uniqueId.equals(uniqueId)) {
            return null;
        }
        classes.pop();
        refresh();
        return top;
    }

    public static synchronized void testStarted(String uniqueId, String className, String method, String displayName) {
        if (classes.isEmpty() || (className != null && !className.equals(classes.peek().className))) {
            // a test without an enclosing class container; give it one so the hierarchy stays complete
            classes.push(new ClassCtx(engineOf(uniqueId), className == null ? "<unknown>" : className, uniqueId));
        }
        test = new TestCtx(uniqueId, method, displayName);
        refresh();
    }

    /** @return the test context that ended, or null if {@code uniqueId} is not the active test */
    public static synchronized TestCtx testFinished(String uniqueId) {
        if (test == null || !test.uniqueId.equals(uniqueId)) {
            return null;
        }
        TestCtx finished = test;
        test = null;
        if (!classes.isEmpty()) {
            classes.peek().anyTestFinished = true;
        }
        refresh();
        return finished;
    }

    /** @return true if the phase changed */
    public static synchronized boolean phase(String uniqueId, String phase) {
        if (test == null || !test.uniqueId.equals(uniqueId) || test.phase.equals(phase)) {
            return false;
        }
        test.phase = phase;
        refresh();
        return true;
    }

    private static void refresh() {
        ClassCtx cls = classes.peek();
        if (cls == null) {
            current = runSnapshot();
            return;
        }
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("engine", cls.engine);
        t.put("class", cls.className);
        t.put("class_execution_id", cls.executionId);
        t.put("class_unique_id", cls.uniqueId);
        if (test != null) {
            t.put("method", test.method);
            t.put("display_name", test.displayName);
            t.put("unique_id", test.uniqueId);
            t.put("test_execution_id", test.executionId);
            t.put("phase", test.phase);
            current = new Snapshot("test", test.executionId, Collections.unmodifiableMap(t));
        } else {
            t.put("method", null);
            t.put("display_name", null);
            t.put("unique_id", null);
            t.put("test_execution_id", null);
            t.put("phase", cls.anyTestFinished ? AFTER_ALL : BEFORE_ALL);
            current = new Snapshot("class", cls.executionId, Collections.unmodifiableMap(t));
        }
    }

    private static Snapshot runSnapshot() {
        return new Snapshot("run", CaptureConfig.get().runId, null);
    }

    private static String engineOf(String uniqueId) {
        String marker = "[engine:";
        int start = uniqueId.indexOf(marker);
        if (start < 0) {
            return "unknown";
        }
        int end = uniqueId.indexOf(']', start);
        return end < 0 ? "unknown" : uniqueId.substring(start + marker.length(), end);
    }

}
