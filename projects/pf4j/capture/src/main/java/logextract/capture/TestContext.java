package logextract.capture;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Which test-execution node (standard section 6: process, container, test) is executing right now.
 * <p>
 * The JUnit Platform runs tests sequentially here (no parallel execution is configured), so one global
 * context is correct, and it also covers threads that the code under test starts: their records get
 * {@code session.attribution = concurrent}. Writers are the JUnit listener and the phase extension; readers
 * take an immutable {@link Snapshot} per record.
 */
public final class TestContext {

    public static final String BEFORE_ALL = "before_all";
    public static final String BEFORE_EACH = "before_each";
    public static final String TEST_BODY = "test_body";
    public static final String AFTER_EACH = "after_each";
    public static final String AFTER_ALL = "after_all";

    public static final String PROCESS = "process";
    public static final String CONTAINER = "container";
    public static final String TEST = "test";

    /** Immutable view of the active node, attached to each record. */
    public static final class Snapshot {
        public final String sessionId;
        public final String key;
        public final String scope;
        public final String parentId;
        public final String classSessionId;
        public final String phase;
        /** Thread executing the node; records from other threads are {@code concurrent}. Null at process scope. */
        public final Thread nodeThread;
        /** The "test" object of the record, or null at process scope. */
        public final Map<String, Object> test;

        Snapshot(String sessionId, String key, String scope, String parentId, String classSessionId, String phase,
                 Thread nodeThread, Map<String, Object> test) {
            this.sessionId = sessionId;
            this.key = key;
            this.scope = scope;
            this.parentId = parentId;
            this.classSessionId = classSessionId;
            this.phase = phase;
            this.nodeThread = nodeThread;
            this.test = test;
        }

        /** The record's "session" object, as seen from the emitting thread. */
        public Map<String, Object> session(Thread emitting) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", sessionId);
            s.put("key", key);
            s.put("scope", scope);
            s.put("parent_id", parentId);
            s.put("class_session_id", classSessionId);
            s.put("phase", phase);
            s.put("attribution", PROCESS.equals(scope) ? "none" : emitting == nodeThread ? "test_thread" : "concurrent");
            return s;
        }
    }

    /** A container node: test class, nested class, parameterised template... */
    public static final class ContainerCtx {
        public final String key;
        public final String sessionId = UUID.randomUUID().toString();
        public final String className;
        /** method of a parameterised template, else null */
        public final String method;
        public final String displayName;
        public final Thread thread = Thread.currentThread();
        public boolean anyChildFinished;

        ContainerCtx(String key, String className, String method, String displayName) {
            this.key = key;
            this.className = className;
            this.method = method;
            this.displayName = displayName;
        }
    }

    public static final class TestCtx {
        public final String key;
        public final String method;
        public final String displayName;
        public final String sessionId = UUID.randomUUID().toString();
        public final Thread thread = Thread.currentThread();
        public String phase = BEFORE_EACH;

        TestCtx(String key, String method, String displayName) {
            this.key = key;
            this.method = method;
            this.displayName = displayName;
        }
    }

    /** Active containers, innermost first. */
    private static final Deque<ContainerCtx> containers = new ArrayDeque<>();
    private static TestCtx test;
    private static volatile Snapshot current;

    private TestContext() {
    }

    public static Snapshot current() {
        Snapshot s = current;
        if (s == null) {
            s = processSnapshot();
            current = s;
        }
        return s;
    }

    public static synchronized void containerStarted(String key, String className, String method, String displayName) {
        containers.push(new ContainerCtx(key, className, method, displayName));
        refresh();
    }

    /** @return the container that ended, or null if {@code key} is not the innermost active container */
    public static synchronized ContainerCtx containerFinished(String key) {
        ContainerCtx top = containers.peek();
        if (top == null || !top.key.equals(key)) {
            return null;
        }
        containers.pop();
        if (!containers.isEmpty()) {
            containers.peek().anyChildFinished = true;
        }
        refresh();
        return top;
    }

    public static synchronized void testStarted(String key, String method, String displayName) {
        test = new TestCtx(key, method, displayName);
        refresh();
    }

    /** @return the test that ended, or null if {@code key} is not the active test */
    public static synchronized TestCtx testFinished(String key) {
        if (test == null || !test.key.equals(key)) {
            return null;
        }
        TestCtx finished = test;
        test = null;
        if (!containers.isEmpty()) {
            containers.peek().anyChildFinished = true;
        }
        refresh();
        return finished;
    }

    /** @return true if the phase changed */
    public static synchronized boolean phase(String key, String phase) {
        if (test == null || !test.key.equals(key) || test.phase.equals(phase)) {
            return false;
        }
        test.phase = phase;
        refresh();
        return true;
    }

    /**
     * The session of a node that is skipped without running: a new session under the innermost active
     * container (or the process), holding only the {@code skipped} record.
     */
    public static synchronized Snapshot skipped(String key, boolean isTest, String className, String method,
                                                String displayName) {
        String id = UUID.randomUUID().toString();
        ContainerCtx parent = containers.peek();
        ContainerCtx outermost = containers.peekLast();
        String parentId = parent == null ? processId() : parent.sessionId;
        String classSessionId = outermost == null ? id : outermost.sessionId;
        String outerClass = outermost == null ? className : outermost.className;
        String classKey = outermost == null ? key : outermost.key;
        return new Snapshot(id, key, isTest ? TEST : CONTAINER, parentId, classSessionId,
            isTest ? BEFORE_EACH : BEFORE_ALL, Thread.currentThread(),
            testMap(engineOf(key), outerClass, classKey, method, displayName));
    }

    private static void refresh() {
        ContainerCtx inner = containers.peek();
        if (inner == null) {
            current = processSnapshot();
            return;
        }
        ContainerCtx outer = containers.peekLast();
        if (test != null) {
            current = new Snapshot(test.sessionId, test.key, TEST, inner.sessionId, outer.sessionId, test.phase,
                test.thread, testMap(engineOf(test.key), outer.className, outer.key, test.method, test.displayName));
        } else {
            String parentId = parentOf(inner);
            current = new Snapshot(inner.sessionId, inner.key, CONTAINER, parentId, outer.sessionId,
                inner.anyChildFinished ? AFTER_ALL : BEFORE_ALL, inner.thread,
                testMap(engineOf(inner.key), outer.className, outer.key, inner.method, inner.displayName));
        }
    }

    /** Session id of the node enclosing the innermost container. */
    private static String parentOf(ContainerCtx inner) {
        Iterator<ContainerCtx> it = containers.iterator();
        it.next(); // inner itself
        return it.hasNext() ? it.next().sessionId : processId();
    }

    private static Map<String, Object> testMap(String engine, String className, String classKey, String method,
                                               String displayName) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("engine", engine);
        t.put("class", className);
        t.put("class_key", classKey);
        t.put("method", method);
        t.put("display_name", displayName);
        return Collections.unmodifiableMap(t);
    }

    private static String processId() {
        return ProcessInfo.get().id;
    }

    private static Snapshot processSnapshot() {
        CaptureConfig config = CaptureConfig.get();
        return new Snapshot(processId(), "process:" + config.module, PROCESS, null, null, null, null, null);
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
