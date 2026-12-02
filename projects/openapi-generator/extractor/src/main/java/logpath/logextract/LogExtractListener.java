/*
 * LogPath test-log extractor for openapi-generator. Derived from the LogPath dependency-check / atlasmap / ai-git-bot
 * / microcks harnesses
 * (microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JUnit Platform listener (auto-registered through ServiceLoader) that maintains the current test session and writes
 * lifecycle records to harness-logs.jsonl.
 *
 * <p>TestNG nodes need two corrections, because testng-engine reports a TestNG test as started only after its
 * {@code @BeforeMethod} methods ran, as finished before its {@code @AfterMethod} methods run, and a test class as
 * finished before its {@code @AfterClass} methods run:
 * <ul>
 * <li>records emitted during a {@code @BeforeMethod} (or the data provider that precedes a data-provider method) are held
 * back by the {@link Recorder} and written into the node when it starts ({@link TestNgPhaseListener} opens the buffer);</li>
 * <li>{@code test_finished} of a TestNG test and {@code container_finished} of a TestNG test class are deferred until the
 * next event of the run ({@link #flushDeferred()}), so {@code @AfterMethod} output stays in the test's
 * {@code after_each} phase and {@code @AfterClass} output in the class's {@code after_all} phase.</li>
 * </ul>
 */
public class LogExtractListener implements TestExecutionListener {

   /** A TestNG finish reported by testng-engine and not yet written. */
   private record Deferred(TestIdentifier id, TestExecutionResult result) {
   }

   private static final Object LOCK = new Object();
   private static Deferred deferredTest;
   private static Deferred deferredContainer;
   private static LogExtractListener active;

   private final Map<String, Integer> counts = new LinkedHashMap<>();
   private long testsFound;
   private long containersFound;
   private long planStartNanos;

   @Override
   public void testPlanExecutionStarted(TestPlan testPlan) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      installJulBridge();
      synchronized (LOCK) {
         active = this;
         deferredTest = null;
         deferredContainer = null;
      }
      counts.clear();
      SessionTracker.reset();
      planStartNanos = System.nanoTime();
      testsFound = testPlan.countTestIdentifiers(TestIdentifier::isTest);
      containersFound = testPlan.countTestIdentifiers(id -> id.isContainer() && id.getParentId().isPresent());
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("tests_found", testsFound);
      rec.emitLifecycle("plan_started", "Test plan started (" + testsFound + " tests)", "INFO", null, null, null, null,
            null, details);
   }

   @Override
   public void dynamicTestRegistered(TestIdentifier id) {
      if (id.isTest()) {
         testsFound++;
      } else if (id.isContainer()) {
         containersFound++;
      }
   }

   @Override
   public void executionStarted(TestIdentifier id) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      flushDeferred();
      if (id.getParentId().isEmpty()) {
         rec.flushBuffered(null, false);
         return; // engine root: stays at process scope
      }
      SessionTracker.Node node = SessionTracker.start(id.getUniqueId(), id.getParentId().orElse(null), scope(id),
            testClass(id), testMethod(id), id.getDisplayName());
      rec.emitLifecycle(id.isTest() ? "test_started" : "container_started",
            (id.isTest() ? "Test started: " : "Container started: ") + node.label(), "INFO", node, null, null, null,
            null, null);
      // Held-back TestNG output: a data provider belongs to the data-provider container that starts now; @BeforeMethod
      // output belongs to the test (it stays held back while only the container has started).
      rec.flushBuffered(node, !id.isTest());
      if (node.startsInBody()) {
         rec.emitPhaseStarted(node); // dynamic test: no PhaseExtension callbacks, the whole execution is the body
      }
   }

   @Override
   public void executionSkipped(TestIdentifier id, String reason) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      flushDeferred();
      rec.flushBuffered(null, false);
      SessionTracker.Node node = SessionTracker.skipped(id.getUniqueId(), id.getParentId().orElse(null), scope(id),
            testClass(id), testMethod(id), id.getDisplayName());
      count((id.isTest() ? "tests_" : "containers_") + "skipped");
      rec.emitLifecycle("skipped", "Skipped: " + node.label() + (reason != null ? " - " + reason : ""), "WARN", node,
            "SKIPPED", null, reason, null, null);
   }

   @Override
   public void executionFinished(TestIdentifier id, TestExecutionResult result) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      flushDeferred();
      rec.flushBuffered(null, false);
      if (id.getParentId().isEmpty() || SessionTracker.get(id.getUniqueId()) == null) {
         return;
      }
      if (id.getUniqueId().startsWith("[engine:testng]")) {
         SessionTracker.Node node = SessionTracker.get(id.getUniqueId());
         boolean testClass = node.parent == null;
         if (id.isTest() || testClass) {
            synchronized (LOCK) {
               if (id.isTest()) {
                  deferredTest = new Deferred(id, result);
               } else {
                  deferredContainer = new Deferred(id, result);
               }
            }
            return;
         }
      }
      finish(rec, id, result);
   }

   /**
    * Writes the deferred TestNG finishes (test first, then test class). Called at every event of the run, and by
    * {@link TestNgPhaseListener} when the next @BeforeMethod or data provider starts.
    */
   static void flushDeferred() {
      Recorder rec = Recorder.get();
      Deferred test;
      Deferred container;
      LogExtractListener listener;
      synchronized (LOCK) {
         test = deferredTest;
         container = deferredContainer;
         listener = active;
         deferredTest = null;
         deferredContainer = null;
      }
      if (rec == null || listener == null) {
         return;
      }
      if (test != null || container != null) {
         rec.flushBuffered(null, false);
      }
      if (test != null) {
         listener.finish(rec, test.id(), test.result());
      }
      if (container != null) {
         listener.finish(rec, container.id(), container.result());
      }
   }

   private void finish(Recorder rec, TestIdentifier id, TestExecutionResult result) {
      SessionTracker.Node node = SessionTracker.get(id.getUniqueId());
      if (node == null) {
         return;
      }
      double durationMs = Math.round((System.nanoTime() - node.startNanos) / 1000.0) / 1000.0;
      String status = result.getStatus().name();
      count((id.isTest() ? "tests_" : "containers_") + status.toLowerCase());
      String level = switch (result.getStatus()) {
         case SUCCESSFUL -> "INFO";
         case ABORTED -> "WARN";
         case FAILED -> "ERROR";
      };
      Throwable failure = result.getThrowable().orElse(null);
      String reason = result.getStatus() == TestExecutionResult.Status.ABORTED && failure != null
            ? failure.getMessage()
            : null;
      rec.emitLifecycle(id.isTest() ? "test_finished" : "container_finished",
            (id.isTest() ? "Test finished: " : "Container finished: ") + node.label() + " -> " + status, level, node,
            status, durationMs, reason, failure, null);
      SessionTracker.finish(id.getUniqueId());
   }

   @Override
   public void reportingEntryPublished(TestIdentifier id, ReportEntry entry) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      rec.flushBuffered(null, false);
      SessionTracker.Node node = SessionTracker.get(id.getUniqueId());
      Map<String, Object> details = new LinkedHashMap<>(entry.getKeyValuePairs());
      rec.emitLifecycle("reporting_entry", "Report entry: " + entry.getKeyValuePairs(), "INFO", node, null, null,
            null, null, details);
   }

   @Override
   public void testPlanExecutionFinished(TestPlan testPlan) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      flushDeferred();
      rec.flushBuffered(null, false);
      synchronized (LOCK) {
         active = null;
      }
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("tests_found", testsFound);
      details.put("tests_successful", counts.getOrDefault("tests_successful", 0));
      details.put("tests_failed", counts.getOrDefault("tests_failed", 0));
      details.put("tests_aborted", counts.getOrDefault("tests_aborted", 0));
      details.put("tests_skipped", counts.getOrDefault("tests_skipped", 0));
      details.put("containers_found", containersFound);
      details.put("containers_failed", counts.getOrDefault("containers_failed", 0));
      boolean failed = counts.getOrDefault("tests_failed", 0) + counts.getOrDefault("containers_failed", 0) > 0;
      double durationMs = Math.round((System.nanoTime() - planStartNanos) / 1000.0) / 1000.0;
      SessionTracker.reset();
      rec.emitLifecycle("plan_finished", "Test plan finished " + details, failed ? "ERROR" : "INFO", null,
            failed ? "FAILED" : "SUCCESSFUL", durationMs, null, null, details);
   }

   // ------------------------------------------------------------------ helpers

   private void count(String key) {
      counts.merge(key, 1, Integer::sum);
   }

   private static String scope(TestIdentifier id) {
      return id.isTest() ? SessionTracker.SCOPE_TEST : SessionTracker.SCOPE_CONTAINER;
   }

   private static String testClass(TestIdentifier id) {
      TestSource src = id.getSource().orElse(null);
      if (src instanceof MethodSource ms) {
         return ms.getClassName();
      }
      if (src instanceof ClassSource cs) {
         return cs.getClassName();
      }
      return null;
   }

   private static String testMethod(TestIdentifier id) {
      TestSource src = id.getSource().orElse(null);
      if (src instanceof MethodSource ms) {
         return ms.getMethodName();
      }
      return null;
   }

   /** Route java.util.logging to SLF4J as Spring Boot would (gRPC and some JDK internals use JUL). */
   private static void installJulBridge() {
      try {
         Class<?> bridge = Class.forName("org.slf4j.bridge.SLF4JBridgeHandler");
         boolean installed = (Boolean) bridge.getMethod("isInstalled").invoke(null);
         if (!installed) {
            bridge.getMethod("removeHandlersForRootLogger").invoke(null);
            bridge.getMethod("install").invoke(null);
         }
      } catch (Throwable ignored) {
         // jul-to-slf4j not on the classpath of this module.
      }
   }
}
