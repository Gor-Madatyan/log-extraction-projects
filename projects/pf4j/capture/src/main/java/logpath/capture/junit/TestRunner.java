package logpath.capture.junit;

import logpath.capture.CaptureConfig;
import logpath.capture.LogSink;
import logpath.capture.StreamCapture;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.discovery.ClassNameFilter;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Entry point of the container. Runs the test classes named in the arguments or in {@code TEST_CLASSES}
 * (comma- or space-separated; simple or fully qualified names; {@code Class#method} for a single method),
 * or the whole suite when none are named, with log capture active.
 * <p>
 * Exit codes: 0 all tests passed, 1 a test or class failed, 2 bad selection or no tests found.
 */
public final class TestRunner {

    /** Surefire's and Failsafe's default includes, as regexes over fully qualified class names. */
    static final String[] SUITE_PATTERNS = {
        "^(.*\\.)?Test[^.]*$", "^.*Tests?$", "^.*TestCase$",
        "^(.*\\.)?IT[^.]*$", "^.*IT$", "^.*ITCase$",
    };

    private TestRunner() {
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        CaptureConfig config = CaptureConfig.get();
        String requested = args.length > 0 ? String.join(",", args) : System.getenv("TEST_CLASSES");
        List<String> tokens = requested == null ? new ArrayList<>() : Arrays.stream(requested.trim().split("[,;\\s]+"))
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());

        List<String> resolved;
        try {
            resolved = resolve(tokens, config.testPaths);
        } catch (IllegalArgumentException e) {
            System.err.println("error: " + e.getMessage());
            return 2;
        }

        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
            .configurationParameter("junit.jupiter.extensions.autodetection.enabled", "true");
        if (resolved.isEmpty()) {
            request.selectors(DiscoverySelectors.selectClasspathRoots(new HashSet<>(config.testPaths)))
                .filters(ClassNameFilter.includeClassNamePatterns(SUITE_PATTERNS));
        } else {
            List<DiscoverySelector> selectors = new ArrayList<>();
            for (String r : resolved) {
                int hash = r.indexOf('#');
                selectors.add(hash < 0 ? DiscoverySelectors.selectClass(r)
                    : DiscoverySelectors.selectMethod(r.substring(0, hash), r.substring(hash + 1)));
            }
            request.selectors(selectors);
        }
        LauncherDiscoveryRequest discovery = request.build();

        LogSink sink = LogSink.get();
        StreamCapture.install();
        PrintStream console = StreamCapture.console();

        Map<String, Object> selection = new LinkedHashMap<>();
        selection.put("mode", resolved.isEmpty() ? "all" : "explicit");
        selection.put("requested", tokens);
        selection.put("resolved", resolved);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("selection", selection);
        details.put("project_version", config.projectVersion);
        details.put("git_commit", config.gitCommit);
        details.put("java_version", System.getProperty("java.version"));
        details.put("java_vendor", System.getProperty("java.vendor"));
        details.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        details.put("log_level", config.minLevelName);
        CaptureListener.emit("run_started", null, null, null, details, null, "Run started: "
            + (resolved.isEmpty() ? "entire test suite" : String.join(", ", resolved)));
        console.println("Run " + config.runId + ": " + (resolved.isEmpty() ? "entire test suite" : String.join(", ", resolved)));

        long start = System.nanoTime();
        CaptureListener listener = new CaptureListener();
        SummaryGeneratingListener summaryListener = new SummaryGeneratingListener();
        Throwable launcherFailure = null;
        try {
            Launcher launcher = LauncherFactory.create();
            launcher.execute(discovery, listener, summaryListener);
        } catch (Throwable t) {
            launcherFailure = t;
        }
        StreamCapture.uninstall();

        TestExecutionSummary summary = summaryListener.getSummary();
        boolean failed = launcherFailure != null || listener.testsFailed > 0 || listener.testsAborted > 0
            || listener.classesFailed > 0 || summary.getTotalFailureCount() > 0;
        boolean empty = summary.getTestsFoundCount() == 0;

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("tests_found", summary.getTestsFoundCount());
        counts.put("tests_succeeded", listener.testsSucceeded);
        counts.put("tests_failed", listener.testsFailed);
        counts.put("tests_aborted", listener.testsAborted);
        counts.put("tests_skipped", listener.testsSkipped);
        counts.put("classes_failed", listener.classesFailed);
        counts.put("containers_found", summary.getContainersFoundCount());
        CaptureListener.emit("run_finished", failed || empty ? "FAILED" : "SUCCESSFUL",
            (System.nanoTime() - start) / 1_000_000.0, null, counts, launcherFailure, "Run finished: " + counts);
        sink.close();

        console.println();
        console.printf("Tests: %d found, %d passed, %d failed, %d aborted, %d skipped%n",
            summary.getTestsFoundCount(), listener.testsSucceeded, listener.testsFailed,
            listener.testsAborted, listener.testsSkipped);
        console.printf("Logs:  %s (%d records)%n       %s (%d records)%n",
            sink.appFile(), sink.appCount(), sink.harnessFile(), sink.harnessCount());
        if (launcherFailure != null) {
            launcherFailure.printStackTrace(console);
        }
        if (empty) {
            console.println("error: no tests found");
            return 2;
        }
        return failed ? 1 : 0;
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
