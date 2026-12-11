package logextract.capture;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The JVM this capture runs in: the record's {@code process} object (standard section 4.1). pf4j runs its whole
 * suite in one JVM, so a run has exactly one process.
 */
public final class ProcessInfo {

    private static final ProcessInfo INSTANCE = new ProcessInfo();

    public final String id = UUID.randomUUID().toString();
    public final Long pid = pid();
    public final String module = CaptureConfig.get().module;
    public final String startedAt = Instant.now().toString();
    /** The record's "process" object. */
    public final Map<String, Object> map;

    private ProcessInfo() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("pid", pid);
        m.put("module", module);
        m.put("started_at", startedAt);
        map = Collections.unmodifiableMap(m);
    }

    public static ProcessInfo get() {
        return INSTANCE;
    }

    private static Long pid() {
        try {
            return ProcessHandle.current().pid();
        } catch (UnsupportedOperationException | SecurityException e) {
            return null;
        }
    }

}
