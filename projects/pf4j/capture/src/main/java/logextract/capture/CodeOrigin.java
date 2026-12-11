package logextract.capture;

import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the statement that produced a record and decides whose code it is ({@code origin}, standard section 5).
 * <p>
 * The category is decided from where the emitting class was loaded from, never from its package name: pf4j's
 * main and test classes share the {@code org.pf4j} packages, so only the code location tells them apart.
 */
public final class CodeOrigin {

    public static final String APP = "app";
    public static final String APP_LIBRARY = "app_library";
    public static final String PLATFORM = "platform";
    public static final String TEST = "test";
    public static final String TEST_LIBRARY = "test_library";
    public static final String HARNESS = "harness";
    public static final String UNKNOWN = "unknown";

    public static final String CODE_SOURCE = "code_source";
    public static final String PLATFORM_CALLER = "platform_caller";
    public static final String RESOLUTION_HARNESS = "harness";
    public static final String UNRESOLVED = "unresolved";

    /** Frames to step over to reach the caller of an SLF4J logger. */
    public static final String[] LOGGING_FRAMES = {"org.slf4j.", "logextract.capture."};

    /** Frames to step over to reach the code that wrote to System.out/System.err. */
    static final String[] STREAM_FRAMES = {
        "logextract.capture.", "java.io.", "java.nio.", "sun.nio.cs.", "jdk.internal.",
        "java.lang.Throwable", "java.lang.ThreadGroup", "java.util.logging.",
        "org.slf4j.",
    };

    /** Where one class was loaded from, classified. */
    static final class Location {
        final String category;
        final String module;
        final String artifact;

        Location(String category, String module, String artifact) {
            this.category = category;
            this.module = module;
            this.artifact = artifact;
        }
    }

    /** The calling statement, and the code that the record is attributed to. */
    public static final class Caller {
        public final String className;
        public final String method;
        public final String file;
        public final Integer line;
        /** origin object of the record */
        public final Map<String, Object> origin;

        Caller(StackWalker.StackFrame frame, Map<String, Object> origin) {
            className = frame.getClassName();
            method = frame.getMethodName();
            file = frame.getFileName();
            line = frame.getLineNumber() > 0 ? frame.getLineNumber() : null;
            this.origin = origin;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("class", className);
            map.put("method", method);
            map.put("file", file);
            map.put("line", line);
            return map;
        }
    }

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static final Path OWN_LOCATION = location(CodeOrigin.class);

    private static final ClassValue<Location> LOCATIONS = new ClassValue<Location>() {
        @Override
        protected Location computeValue(Class<?> type) {
            return classify(type);
        }
    };

    private CodeOrigin() {
    }

    /**
     * First stack frame whose class does not start with one of {@code skipPrefixes}, with its origin. If that
     * frame is platform (JDK) code, the origin is the one of the first non-platform frame above it.
     */
    public static Caller findCaller(String[] skipPrefixes) {
        return WALKER.walk(frames -> {
            StackWalker.StackFrame caller = null;
            for (StackWalker.StackFrame frame : (Iterable<StackWalker.StackFrame>) frames::iterator) {
                if (caller == null) {
                    if (startsWithAny(frame.getClassName(), skipPrefixes)) {
                        continue;
                    }
                    caller = frame;
                    Location loc = LOCATIONS.get(frame.getDeclaringClass());
                    if (!PLATFORM.equals(loc.category)) {
                        return new Caller(caller, origin(loc, CODE_SOURCE));
                    }
                    continue;
                }
                Location loc = LOCATIONS.get(frame.getDeclaringClass());
                if (!PLATFORM.equals(loc.category)) {
                    return new Caller(caller, origin(loc, PLATFORM_CALLER));
                }
            }
            return caller == null ? null : new Caller(caller, origin(new Location(PLATFORM, null, null), CODE_SOURCE));
        });
    }

    /** origin of a record whose emitting code could not be located. */
    public static Map<String, Object> unresolved() {
        return origin(new Location(UNKNOWN, null, null), UNRESOLVED);
    }

    /** origin of a lifecycle record. */
    public static Map<String, Object> harness() {
        return origin(new Location(HARNESS, null, null), RESOLUTION_HARNESS);
    }

    public static boolean isApp(Map<String, Object> origin) {
        Object category = origin.get("category");
        return APP.equals(category) || APP_LIBRARY.equals(category);
    }

    private static Map<String, Object> origin(Location loc, String resolution) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("category", loc.category);
        map.put("module", loc.module);
        map.put("artifact", loc.artifact);
        map.put("resolution", resolution);
        return map;
    }

    private static Location classify(Class<?> type) {
        ClassLoader loader = type.getClassLoader();
        if (loader == null || loader == ClassLoader.getPlatformClassLoader()) {
            return new Location(PLATFORM, null, null);
        }

        CaptureConfig config = CaptureConfig.get();
        Path location = location(type);
        if (location == null) {
            // defined at run time without a code source (Mockito mocks, classes compiled in memory by tests):
            // attribute it to whoever owns the defining class loader
            Location owner = LOCATIONS.get(loader.getClass());
            switch (owner.category) {
                case APP:
                case TEST:
                    // pf4j's PluginClassLoader or a test's loader: plugin fixtures built by the tests
                    return new Location(TEST, config.module, null);
                case APP_LIBRARY:
                case TEST_LIBRARY:
                case HARNESS:
                    return new Location(owner.category, null, null);
                default:
                    return new Location(UNKNOWN, null, null);
            }
        }
        String artifact = location.getFileName() == null ? null : location.getFileName().toString();
        if (under(location, config.appPaths)) {
            return new Location(APP, config.module, artifact);
        }
        if (under(location, config.testPaths)) {
            return new Location(TEST, config.module, artifact);
        }
        if (location.equals(OWN_LOCATION)) {
            return new Location(HARNESS, null, artifact);
        }
        if (under(location, config.appLibraryPaths)) {
            return new Location(APP_LIBRARY, null, artifact);
        }
        if (under(location, config.testLibraryPaths)) {
            return new Location(TEST_LIBRARY, null, artifact);
        }
        String loaderCategory = LOCATIONS.get(loader.getClass()).category;
        if (APP.equals(loaderCategory)) {
            // loaded by pf4j's PluginClassLoader from somewhere else: in a test run these are the plugin
            // fixtures the tests build in temporary directories (their path changes every run: no artifact)
            return new Location(TEST, config.module, null);
        }
        // on the classpath but in none of the configured locations: only test tooling gets here
        return new Location(TEST_LIBRARY, null, artifact);
    }

    private static boolean under(Path location, List<Path> roots) {
        for (Path root : roots) {
            if (location.startsWith(root)) {
                return true;
            }
        }
        return false;
    }

    private static Path location(Class<?> type) {
        try {
            CodeSource source = type.getProtectionDomain().getCodeSource();
            URL url = source == null ? null : source.getLocation();
            if (url == null || !"file".equals(url.getProtocol())) {
                return null;
            }
            return Paths.get(url.toURI()).toAbsolutePath().normalize();
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    private static boolean startsWithAny(String value, String[] prefixes) {
        for (String prefix : prefixes) {
            if (value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

}
