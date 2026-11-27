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
import java.util.TreeMap;

/**
 * JUnit Platform listener (auto-registered through ServiceLoader) that maintains the current test session and writes
 * lifecycle records to harness-logs.jsonl.
 */
public class LogExtractListener implements TestExecutionListener {

   private final Map<String, Integer> counts = new TreeMap<>();

   @Override
   public void testPlanExecutionStarted(TestPlan testPlan) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      installJulBridge();
      counts.clear();
      SessionTracker.reset();
      long tests = testPlan.countTestIdentifiers(TestIdentifier::isTest);
      Map<String, Object> extra = new LinkedHashMap<>();
      extra.put("tests_found", tests);
      rec.emitLifecycle("plan_started", "Test plan started (" + tests + " tests)", "INFO", null, null, null, null, null,
            extra);
   }

   @Override
   public void executionStarted(TestIdentifier id) {
      Recorder rec = Recorder.get();
      if (rec == null || id.getParentId().isEmpty()) {
         return; // engine root: stays at fork scope
      }
      SessionTracker.Node node = SessionTracker.start(id.getUniqueId(), id.getParentId().orElse(null), type(id),
            testClass(id), testMethod(id), id.getDisplayName(), isClass(id));
      rec.emitLifecycle(id.isTest() ? "test_started" : "container_started",
            (id.isTest() ? "Test started: " : "Container started: ") + label(node), "INFO", node, null, null, null,
            null, null);
   }

   @Override
   public void executionSkipped(TestIdentifier id, String reason) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      SessionTracker.Node node = SessionTracker.skipped(id.getUniqueId(), id.getParentId().orElse(null), type(id),
            testClass(id), testMethod(id), id.getDisplayName(), isClass(id));
      count((id.isTest() ? "tests_" : "containers_") + "skipped");
      rec.emitLifecycle("skipped", "Skipped: " + label(node) + (reason != null ? " - " + reason : ""), "WARN", node,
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
      rec.emitLifecycle(id.isTest() ? "test_finished" : "container_finished",
            (id.isTest() ? "Test finished: " : "Container finished: ") + label(node) + " -> " + status, level, node,
            status, durationMs, null, result.getThrowable().orElse(null), null);
      SessionTracker.finish(id.getUniqueId());
   }

   @Override
   public void reportingEntryPublished(TestIdentifier id, ReportEntry entry) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      SessionTracker.Node node = SessionTracker.get(id.getUniqueId());
      rec.emitLifecycle("reporting_entry", "Report entry: " + entry.getKeyValuePairs(), "INFO", node, null, null,
            entry.getKeyValuePairs().toString(), null, null);
   }

   @Override
   public void testPlanExecutionFinished(TestPlan testPlan) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      Map<String, Object> extra = new LinkedHashMap<>();
      extra.put("counts", new TreeMap<>(counts));
      SessionTracker.reset();
      rec.emitLifecycle("plan_finished", "Test plan finished " + counts, "INFO", null, null, null, null, null, extra);
   }

   // ------------------------------------------------------------------ helpers

   private void count(String key) {
      counts.merge(key, 1, Integer::sum);
   }

   private static String type(TestIdentifier id) {
      return id.isTest() ? SessionTracker.TYPE_TEST : SessionTracker.TYPE_CONTAINER;
   }

   private static boolean isClass(TestIdentifier id) {
      return id.isContainer() && id.getSource().map(s -> s instanceof ClassSource).orElse(false);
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

   private static String label(SessionTracker.Node node) {
      String cls = node.testClass != null ? node.testClass : "?";
      if (node.testMethod != null) {
         return cls + "#" + node.testMethod + " [" + node.displayName + "]";
      }
      return cls + " [" + node.displayName + "]";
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
