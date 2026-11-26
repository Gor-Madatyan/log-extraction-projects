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
 * Settings, read once from system properties ({@code logcapture.*}) with environment-variable fallbacks.
 */
public final class CaptureConfig {

    private static final CaptureConfig INSTANCE = new CaptureConfig();

    public final Path outputDir;
    public final String runId;
    public final String project;
    public final String projectVersion;
    public final String gitCommit;
    /** Code locations (dirs or jars) holding the application's main classes. */
    public final List<Path> appPaths;
    /** Code locations holding the project's test classes. */
    public final List<Path> testPaths;
    /** Minimum level that SLF4J loggers emit: 0=TRACE .. 4=ERROR. */
    public final int minLevel;
    public final String minLevelName;
    /** Also copy System.out/System.err to the container console. */
    public final boolean echo;

    private CaptureConfig() {
        outputDir = Paths.get(get("logcapture.output.dir", "LOG_OUTPUT_DIR", "logs")).toAbsolutePath();
        runId = get("logcapture.run.id", "RUN_ID", UUID.randomUUID().toString());
        project = get("logcapture.project", "PROJECT_NAME", "unknown");
        projectVersion = get("logcapture.project.version", "PROJECT_VERSION", null);
        gitCommit = get("logcapture.git.commit", "GIT_COMMIT", null);
        appPaths = paths(get("logcapture.app.paths", "APP_CODE_PATHS", ""));
        testPaths = paths(get("logcapture.test.paths", "TEST_CODE_PATHS", ""));
        minLevelName = get("logcapture.level", "LOG_LEVEL", "DEBUG").trim().toUpperCase(Locale.ROOT);
        minLevel = levelValue(minLevelName);
        echo = Boolean.parseBoolean(get("logcapture.echo", "LOG_ECHO", "false"));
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
            default: throw new IllegalArgumentException("Unknown log level '" + level + "' (use TRACE, DEBUG, INFO, WARN or ERROR)");
        }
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
