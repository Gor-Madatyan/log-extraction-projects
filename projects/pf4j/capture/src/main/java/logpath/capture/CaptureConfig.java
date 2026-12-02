package logpath.capture;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Settings, read once from system properties ({@code logcapture.*}) with environment-variable fallbacks. The
 * environment variables are the ones of the LogPath standard (README section 11) plus the pf4j-specific ones
 * documented in log-extraction/README.md.
 */
public final class CaptureConfig {

    private static final CaptureConfig INSTANCE = new CaptureConfig();

    public final Path outputDir;
    public final String runId;
    public final String runLabel;
    public final String project;
    /** Build module whose tests this JVM runs ({@code process.module}). */
    public final String module;
    public final String projectVersion;
    public final String gitCommit;
    /** Code locations (dirs or jars) holding the application's main classes. */
    public final List<Path> appPaths;
    /** Code locations holding the project's test classes. */
    public final List<Path> testPaths;
    /** Code locations (dirs or jars) of third-party code on the project's runtime classpath. */
    public final List<Path> appLibraryPaths;
    /** Code locations of third-party code that is only on the test classpath. */
    public final List<Path> testLibraryPaths;
    /** Minimum level that SLF4J loggers emit: 0=TRACE .. 4=ERROR. */
    public final int minLevel;
    public final String minLevelName;
    /** Capture System.out / System.err lines as records. */
    public final boolean captureConsole;
    /** Frames kept per throwable; 0 = no limit. */
    public final int maxStackDepth;
    /** TEST_SCOPE: all, unit or it. */
    public final String testScope;
    /** Also copy System.out/System.err to the container console (pf4j-specific). */
    public final boolean echo;

    private CaptureConfig() {
        outputDir = Paths.get(get("logcapture.output.dir", "OUTPUT_DIR", "output")).toAbsolutePath();
        runId = get("logcapture.run.id", "RUN_ID", UUID.randomUUID().toString());
        runLabel = get("logcapture.run.label", "RUN_LABEL", null);
        project = get("logcapture.project", "PROJECT_NAME", "unknown");
        module = get("logcapture.module", "PROJECT_MODULE", project);
        projectVersion = get("logcapture.project.version", "PROJECT_VERSION", null);
        gitCommit = get("logcapture.git.commit", "GIT_COMMIT", null);
        appPaths = paths(get("logcapture.app.paths", "APP_CODE_PATHS", ""));
        testPaths = paths(get("logcapture.test.paths", "TEST_CODE_PATHS", ""));
        appLibraryPaths = paths(get("logcapture.app.library.paths", "APP_LIBRARY_PATHS", ""));
        testLibraryPaths = paths(get("logcapture.test.library.paths", "TEST_LIBRARY_PATHS", ""));
        minLevelName = get("logcapture.level", "LOG_LEVEL", "DEBUG").trim().toUpperCase(Locale.ROOT);
        minLevel = levelValue(minLevelName);
        captureConsole = bool(get("logcapture.capture.console", "CAPTURE_CONSOLE", "true"), "CAPTURE_CONSOLE");
        maxStackDepth = nonNegative(get("logcapture.max.stack.depth", "MAX_STACK_DEPTH", "0"), "MAX_STACK_DEPTH");
        testScope = get("logcapture.test.scope", "TEST_SCOPE", "all").trim().toLowerCase(Locale.ROOT);
        if (!testScope.equals("all") && !testScope.equals("unit") && !testScope.equals("it")) {
            throw new IllegalArgumentException("TEST_SCOPE must be all, unit or it, not '" + testScope + "'");
        }
        echo = bool(get("logcapture.echo", "LOG_ECHO", "false"), "LOG_ECHO");
    }

    public static CaptureConfig get() {
        return INSTANCE;
    }

    static int levelValue(String level) {
        switch (level) {
            case "TRACE": return 0;
            case "DEBUG": return 1;
            case "INFO": return 2;
            case "WARN": return 3;
            case "ERROR": return 4;
            default: throw new IllegalArgumentException("unknown LOG_LEVEL '" + level + "' (use TRACE, DEBUG, INFO, WARN or ERROR)");
        }
    }

    private static boolean bool(String value, String name) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("true") || v.equals("1") || v.equals("yes")) {
            return true;
        }
        if (v.equals("false") || v.equals("0") || v.equals("no")) {
            return false;
        }
        throw new IllegalArgumentException(name + " must be true or false, not '" + value + "'");
    }

    private static int nonNegative(String value, String name) {
        try {
            int n = Integer.parseInt(value.trim());
            if (n >= 0) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new IllegalArgumentException(name + " must be a number >= 0, not '" + value + "'");
    }

    private static String get(String property, String env, String defaultValue) {
        String value = System.getProperty(property);
        if (value == null || value.isEmpty()) {
            value = System.getenv(env);
        }
        return (value == null || value.isEmpty()) ? defaultValue : value;
    }

    private static List<Path> paths(String value) {
        List<Path> result = new ArrayList<>();
        for (String part : value.split(File.pathSeparator)) {
            if (!part.trim().isEmpty()) {
                result.add(Paths.get(part.trim()).toAbsolutePath().normalize());
            }
        }
        return Collections.unmodifiableList(result);
    }

}
