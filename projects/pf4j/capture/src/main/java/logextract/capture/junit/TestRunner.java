package logextract.capture.junit;

import logextract.capture.CaptureConfig;
import logextract.capture.Json;
import logextract.capture.LogSink;
import logextract.capture.ProcessInfo;
import logextract.capture.StreamCapture;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.discovery.ClassNameFilter;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Entry point of the container. Runs the test classes named in the arguments or in {@code TEST_CLASSES}
 * (comma- or space-separated; simple or fully qualified names; {@code Class#method} for a single method),
 * or the whole suite within {@code TEST_SCOPE} when none are named, with log capture active. Writes
 * {@code app-logs.jsonl}, {@code harness-logs.jsonl} and, last, {@code run.json} (standard 1.0.0).
 * <p>
 * Exit codes: 0 all tests passed, 1 a test or container failed, 2 bad selection / settings or no tests found,
 * 3 harness error (output incomplete).
 */
public final class TestRunner {

    public static final String HARNESS_NAME = "logextract-capture";
    public static final String RUN_FILE = "run.json";

    /** Surefire's default includes, as regexes over fully qualified class names. */
    static final String[] UNIT_PATTERNS = {"^(.*\\.)?Test[^.]*$", "^.*Tests?$", "^.*TestCase$"};
    /** Failsafe's default includes. */
    static final String[] IT_PATTERNS = {"^(.*\\.)?IT[^.]*$", "^.*IT$", "^.*ITCase$"};

    private TestRunner() {
    }

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (Throwable t) {
            System.err.println("harness error: " + t);
            t.printStackTrace();
            code = 3;
        }
        System.exit(code);
    }

    static int run(String[] args) {
        PrintStream err = System.err;
        CaptureConfig config;
        try {
            config = CaptureConfig.get();
        } catch (ExceptionInInitializerError e) {
            // invalid settings: nothing has been written yet
            err.println("error: " + e.getCause().getMessage());
            return 2;
        }
        ProcessInfo process = ProcessInfo.get();
        String startedAt = process.startedAt;

        String requested = args.length > 0 ? String.join(",", args) : System.getenv("TEST_CLASSES");
        List<String> tokens = requested == null ? new ArrayList<>() : Arrays.stream(requested.trim().split("[,;\\s]+"))
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());

        String selectionError = null;
        List<String> resolved = new ArrayList<>();
        try {
            resolved = resolve(tokens, config.testPaths);
        } catch (IllegalArgumentException e) {
            selectionError = e.getMessage();
        }

        // run.json is written last: a stale one must not survive a crashed run
        try {
            Files.deleteIfExists(config.outputDir.resolve(RUN_FILE));
        } catch (IOException e) {
            err.println("harness error: cannot remove old " + RUN_FILE + ": " + e);
            return 3;
        }
        LogSink sink = LogSink.get();

        Map<String, Object> processDetails = new LinkedHashMap<>();
        processDetails.put("runtime_version", System.getProperty("java.version"));
        processDetails.put("runtime_vendor", System.getProperty("java.vendor"));
        processDetails.put("os", os());
        processDetails.put("log_level", config.minLevelName);
        CaptureListener.emit("process_started", null, null, null, processDetails, null, null,
            "Process started: " + config.module + " (pid " + process.pid + ")");

        CaptureListener listener = new CaptureListener();
        Throwable launcherFailure = null;
        long start = System.nanoTime();
        List<String> suiteClasses = Collections.emptyList();
        PrintStream console = StreamCapture.console();
        if (selectionError == null) {
            LauncherDiscoveryRequest discovery = discovery(config, resolved);
            if (config.captureConsole) {
                StreamCapture.install();
                console = StreamCapture.console();
            }
            console.println("Run " + config.runId + ": " + describe(config, resolved));
            ClassCollector classes = new ClassCollector();
            try {
                Launcher launcher = LauncherFactory.create();
                launcher.execute(discovery, listener, classes);
            } catch (Throwable t) {
                launcherFailure = t;
            }
            StreamCapture.uninstall();
            suiteClasses = classes.classes;
        } else {
            err.println("error: " + selectionError);
        }

        boolean failed = listener.testsFailed > 0 || listener.containersFailed > 0;
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("tests_found", listener.testsFound);
        counts.put("tests_successful", listener.testsSuccessful);
        counts.put("tests_failed", listener.testsFailed);
        counts.put("tests_aborted", listener.testsAborted);
        counts.put("tests_skipped", listener.testsSkipped);
        counts.put("containers_found", listener.containersFound);
        counts.put("containers_failed", listener.containersFailed);
        CaptureListener.emit("plan_finished", failed || launcherFailure != null ? "FAILED" : "SUCCESSFUL",
            (System.nanoTime() - start) / 1_000_000.0, null, counts, launcherFailure, null, "Test plan finished: " + counts);
        sink.close();

        int exitCode;
        if (launcherFailure != null || sink.failure() != null) {
            exitCode = 3;
        } else if (selectionError != null || listener.testsFound == 0) {
            exitCode = 2;
        } else {
            exitCode = failed ? 1 : 0;
        }
        boolean complete = exitCode != 3 && sink.closedCleanly();

        Map<String, Object> manifest = manifest(config, process, tokens,
            resolved.isEmpty() ? suiteClasses : resolved, startedAt, complete, exitCode, sink, counts);
        try {
            Files.write(config.outputDir.resolve(RUN_FILE), Json.pretty(manifest).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            err.println("harness error: cannot write " + RUN_FILE + ": " + e);
            exitCode = 3;
        }

        if (selectionError == null) {
            console.println();
            console.printf("Tests: %d found, %d passed, %d failed, %d aborted, %d skipped%n",
                listener.testsFound, listener.testsSuccessful, listener.testsFailed,
                listener.testsAborted, listener.testsSkipped);
        }
        console.printf("Logs:  %s (%d records)%n       %s (%d records)%n       %s (exit code %d%s)%n",
            sink.appFile(), sink.appCount(), sink.harnessFile(), sink.harnessCount(),
            config.outputDir.resolve(RUN_FILE), exitCode, complete ? "" : ", incomplete");
        if (launcherFailure != null) {
            err.println("harness error: the JUnit launcher failed");
            launcherFailure.printStackTrace(err);
        }
        if (sink.failure() != null) {
            err.println("harness error: cannot write log records: " + sink.failure());
        }
        if (selectionError == null && listener.testsFound == 0 && exitCode == 2) {
            err.println("error: no tests found");
        }
        return exitCode;
    }

    private static LauncherDiscoveryRequest discovery(CaptureConfig config, List<String> resolved) {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
            .configurationParameter("junit.jupiter.extensions.autodetection.enabled", "true");
        if (resolved.isEmpty()) {
            List<String> patterns = new ArrayList<>();
            if (!"it".equals(config.testScope)) {
                patterns.addAll(Arrays.asList(UNIT_PATTERNS));
            }
            if (!"unit".equals(config.testScope)) {
                patterns.addAll(Arrays.asList(IT_PATTERNS));
            }
            request.selectors(DiscoverySelectors.selectClasspathRoots(new HashSet<>(config.testPaths)))
                .filters(ClassNameFilter.includeClassNamePatterns(patterns.toArray(new String[0])));
        } else {
            List<DiscoverySelector> selectors = new ArrayList<>();
            for (String r : resolved) {
                int hash = r.indexOf('#');
                selectors.add(hash < 0 ? DiscoverySelectors.selectClass(r)
                    : DiscoverySelectors.selectMethod(r.substring(0, hash), r.substring(hash + 1)));
            }
            request.selectors(selectors);
        }
        return request.build();
    }

    private static Map<String, Object> manifest(CaptureConfig config, ProcessInfo process, List<String> requested,
                                                List<String> resolved, String startedAt, boolean complete,
                                                int exitCode, LogSink sink, Map<String, Object> testCounts) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema_version", LogSink.SCHEMA_VERSION);
        m.put("schema_extension", LogSink.SCHEMA_EXTENSION);
        m.put("run_id", config.runId);
        m.put("run_label", config.runLabel);
        m.put("project", config.project);
        m.put("project_version", config.projectVersion);
        String commit = config.gitCommit == null ? null : config.gitCommit.trim().toLowerCase(Locale.ROOT);
        m.put("git_commit", commit != null && commit.matches("[0-9a-f]{7,64}") ? commit : null);

        Map<String, Object> harness = new LinkedHashMap<>();
        harness.put("name", HARNESS_NAME);
        harness.put("version", TestRunner.class.getPackage().getImplementationVersion());
        m.put("harness", harness);

        Map<String, Object> selection = new LinkedHashMap<>();
        selection.put("mode", requested.isEmpty() ? "suite" : "explicit");
        selection.put("scope", config.testScope);
        selection.put("requested", requested);
        selection.put("resolved", resolved);
        m.put("selection", selection);

        Map<String, Object> environment = new LinkedHashMap<>();
        environment.put("runtime", "java");
        environment.put("runtime_version", System.getProperty("java.version"));
        environment.put("runtime_vendor", System.getProperty("java.vendor"));
        environment.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        environment.put("arch", System.getProperty("os.arch"));
        m.put("environment", environment);

        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("log_level", config.minLevelName);
        settings.put("capture_console", config.captureConsole);
        settings.put("max_stack_depth", config.maxStackDepth);
        settings.put("log_echo", config.echo);
        String runtimeOpts = System.getenv("RUNTIME_OPTS");
        settings.put("runtime_opts", runtimeOpts == null || runtimeOpts.trim().isEmpty() ? null : runtimeOpts.trim());
        m.put("config", settings);

        m.put("started_at", startedAt);
        m.put("finished_at", Instant.now().toString());
        m.put("complete", complete);
        m.put("exit_code", exitCode);

        Map<String, Object> p = new LinkedHashMap<>(process.map);
        p.put("records", sink.seq());
        m.put("processes", Collections.singletonList(p));

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("app_records", sink.appCount());
        counts.put("harness_records", sink.harnessCount());
        counts.putAll(testCounts);
        m.put("counts", counts);
        m.put("ext", new LinkedHashMap<>());
        return m;
    }

    private static String describe(CaptureConfig config, List<String> resolved) {
        if (!resolved.isEmpty()) {
            return String.join(", ", resolved);
        }
        switch (config.testScope) {
            case "unit": return "unit tests (Surefire patterns)";
            case "it": return "integration tests (Failsafe patterns)";
            default: return "entire test suite";
        }
    }

    private static String os() {
        return System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch");
    }

    /** Collects the top-level test classes of the plan, for {@code run.json selection.resolved}. */
    private static final class ClassCollector implements org.junit.platform.launcher.TestExecutionListener {
        final List<String> classes = new ArrayList<>();

        @Override
        public void testPlanExecutionStarted(org.junit.platform.launcher.TestPlan plan) {
            Set<String> names = new TreeSet<>();
            for (org.junit.platform.launcher.TestIdentifier root : plan.getRoots()) {
                for (org.junit.platform.launcher.TestIdentifier child : plan.getChildren(root)) {
                    child.getSource()
                        .filter(s -> s instanceof org.junit.platform.engine.support.descriptor.ClassSource)
                        .ifPresent(s -> names.add(((org.junit.platform.engine.support.descriptor.ClassSource) s).getClassName()));
                }
            }
            classes.addAll(names);
        }
    }

    /** Maps the requested names to fully qualified ones ({@code Class} or {@code Class#method}). */
    static List<String> resolve(List<String> tokens, List<Path> testPaths) {
        if (tokens.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> known = testClassNames(testPaths);
        Map<String, Set<String>> bySimpleName = new TreeMap<>();
        for (String fqn : known) {
            bySimpleName.computeIfAbsent(fqn.substring(fqn.lastIndexOf('.') + 1), k -> new TreeSet<>()).add(fqn);
        }

        List<String> result = new ArrayList<>();
        for (String token : tokens) {
            int hash = token.indexOf('#');
            String name = hash < 0 ? token : token.substring(0, hash);
            String method = hash < 0 ? "" : token.substring(hash);
            if (name.endsWith(".java") || name.endsWith(".class")) {
                name = name.substring(0, name.lastIndexOf('.'));
            }
            String fqn;
            if (known.contains(name)) {
                fqn = name;
            } else {
                Set<String> candidates = bySimpleName.get(name);
                if (candidates == null) {
                    throw new IllegalArgumentException("unknown test class '" + name + "'");
                }
                if (candidates.size() > 1) {
                    throw new IllegalArgumentException("'" + name + "' is ambiguous, use one of " + candidates);
                }
                fqn = candidates.iterator().next();
            }
            if (!method.isEmpty() && !hasMethod(fqn, method.substring(1))) {
                // JUnit would silently select nothing
                throw new IllegalArgumentException("test class " + fqn + " has no method '" + method.substring(1) + "'");
            }
            result.add(fqn + method);
        }
        return result;
    }

    private static boolean hasMethod(String className, String method) {
        String name = method.contains("(") ? method.substring(0, method.indexOf('(')) : method;
        try {
            // initialize=false: static initializers must not run (and log) before capture starts
            Class<?> type = Class.forName(className, false, TestRunner.class.getClassLoader());
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name)) {
                        return true;
                    }
                }
            }
            return false;
        } catch (ClassNotFoundException | LinkageError e) {
            throw new IllegalArgumentException("cannot load test class " + className + ": " + e);
        }
    }

    private static Set<String> testClassNames(List<Path> roots) {
        Set<String> names = new TreeSet<>();
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(p -> p.toString().endsWith(".class") && !p.getFileName().toString().contains("$"))
                    .forEach(p -> {
                        String relative = root.relativize(p).toString();
                        names.add(relative.substring(0, relative.length() - ".class".length())
                            .replace(root.getFileSystem().getSeparator(), "."));
                    });
            } catch (IOException e) {
                throw new IllegalStateException("Cannot scan " + root, e);
            }
        }
        return names;
    }

}
