/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.microcks.logextract;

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
 */
public class LogExtractListener implements TestExecutionListener {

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
      if (rec == null || id.getParentId().isEmpty()) {
         return; // engine root: stays at process scope
      }
      SessionTracker.Node node = SessionTracker.start(id.getUniqueId(), id.getParentId().orElse(null), scope(id),
            testClass(id), testMethod(id), id.getDisplayName());
      rec.emitLifecycle(id.isTest() ? "test_started" : "container_started",
            (id.isTest() ? "Test started: " : "Container started: ") + node.label(), "INFO", node, null, null, null,
            null, null);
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
      SessionTracker.Node node = SessionTracker.skipped(id.getUniqueId(), id.getParentId().orElse(null), scope(id),
            testClass(id), testMethod(id), id.getDisplayName());
      count((id.isTest() ? "tests_" : "containers_") + "skipped");
      rec.emitLifecycle("skipped", "Skipped: " + node.label() + (reason != null ? " - " + reason : ""), "WARN", node,
            "SKIPPED", null, reason, null, null);
   }

   @Override
   public void executionFinished(TestIdentifier id, TestExecutionResult result) {
      Recorder rec = Recorder.get();
      if (rec == null || id.getParentId().isEmpty()) {
         return;
      }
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
