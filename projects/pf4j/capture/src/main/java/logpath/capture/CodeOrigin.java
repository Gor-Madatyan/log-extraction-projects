package logpath.capture;

import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Finds the statement that produced a record and decides whose code it is.
 * <p>
 * The origin is decided from where the calling class was loaded from, not from its package name: pf4j's main
 * and test classes share the {@code org.pf4j} packages, so only the code location tells them apart.
 */
public final class CodeOrigin {

    public static final String APP = "app";
    public static final String TEST = "test";
    public static final String HARNESS = "harness";
    public static final String THIRD_PARTY = "third_party";
    public static final String JVM = "jvm";

    /** Frames to step over to reach the caller of an SLF4J logger. */
    public static final String[] LOGGING_FRAMES = {"org.slf4j.", "logpath.capture."};

    /** Frames to step over to reach the code that wrote to System.out/System.err. */
    static final String[] STREAM_FRAMES = {
        "logpath.capture.", "java.io.", "java.nio.", "sun.nio.cs.", "jdk.internal.",
        "java.lang.Throwable", "java.lang.ThreadGroup", "java.util.logging.",
        "org.slf4j.",
    };

    /** The calling statement. */
    public static final class Caller {
        public final Class<?> declaringClass;
        public final String className;
        public final String method;
        public final String file;
        public final Integer line;

        Caller(StackWalker.StackFrame frame) {
            declaringClass = frame.getDeclaringClass();
            className = frame.getClassName();
            method = frame.getMethodName();
            file = frame.getFileName();
            line = frame.getLineNumber() >= 0 ? frame.getLineNumber() : null;
        }

        public String origin() {
            return CodeOrigin.of(declaringClass);
        }

        Map<String, Object> toMap() {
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

    private static final String[] HARNESS_JARS = {"junit-", "opentest4j-", "apiguardian-", "log-capture"};

    private static final ClassValue<String> ORIGINS = new ClassValue<String>() {
        @Override
        protected String computeValue(Class<?> type) {
            return classify(type);
        }
    };

    private CodeOrigin() {
    }

    /** First stack frame whose class does not start with one of {@code skipPrefixes}. */
    public static Caller findCaller(String[] skipPrefixes) {
        Optional<StackWalker.StackFrame> frame = WALKER.walk(frames -> frames
            .filter(f -> !startsWithAny(f.getClassName(), skipPrefixes))
            .findFirst());
        return frame.map(Caller::new).orElse(null);
    }

    public static String of(Class<?> type) {
        return type == null ? JVM : ORIGINS.get(type);
    }

    private static String classify(Class<?> type) {
        ClassLoader loader = type.getClassLoader();
        if (loader == null || loader == ClassLoader.getPlatformClassLoader()) {
            return JVM;
        }

        CaptureConfig config = CaptureConfig.get();
        Path location = location(type);
        if (location == null) {
            // defined at runtime without a code source (generated mocks, classes compiled in memory by tests):
            // attribute it to whoever owns the defining class loader
            String loaderOrigin = of(loader.getClass());
            return TEST.equals(loaderOrigin) ? TEST : THIRD_PARTY;
        }
        if (under(location, config.appPaths)) {
            return APP;
        }
        if (under(location, config.testPaths)) {
            return TEST;
        }
        if (location.equals(OWN_LOCATION)) {
            return HARNESS;
        }
        Path fileName = location.getFileName();
        if (fileName != null && startsWithAny(fileName.toString(), HARNESS_JARS)) {
            return HARNESS;
        }
        if (APP.equals(of(loader.getClass()))) {
            // loaded by an application class loader (pf4j's PluginClassLoader) from somewhere else: in a test run
            // these are the plugin fixtures the tests build in temporary directories
            return TEST;
        }
        return THIRD_PARTY;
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
