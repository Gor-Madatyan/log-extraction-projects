/*
 * Test-log extractor for swagger-core, adapted from the plugin-modernizer-tool and openapi-generator harnesses in
 * this repository (original Microcks authors, Apache License 2.0).
 */
package logextract;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps track of the TestNG node (test class, data-provider method or test invocation) currently executing in this JVM.
 * Surefire runs the TestNG tests of a module sequentially, so the innermost active node is the session every log record
 * belongs to, whatever thread emits it (standard, docs/sessions-and-lifecycle.md). Nodes are driven by
 * {@link TestNgListener}.
 */
final class SessionTracker {

   static final String ENGINE = "testng";

   static final String SCOPE_PROCESS = "process";
   static final String SCOPE_TEST = "test";
   static final String SCOPE_CONTAINER = "container";

   static final String PHASE_BEFORE_ALL = "before_all";
   static final String PHASE_BEFORE_EACH = "before_each";
   static final String PHASE_TEST_BODY = "test_body";
   static final String PHASE_AFTER_EACH = "after_each";
   static final String PHASE_AFTER_ALL = "after_all";

   /** One node being executed (or skipped). */
   static final class Node {
      final String key;
      final String sessionId = UUID.randomUUID().toString();
      final String scope;
      final Node parent;
      /** Outermost container of the node (itself for a test class). */
      final Node top;
      final String testClass;
      final String testMethod;
      final String displayName;
      final Thread thread;
      final long startNanos = System.nanoTime();
      volatile String phase;

      Node(String key, String scope, Node parent, String testClass, String testMethod, String displayName,
            Thread thread) {
         this.key = key;
         this.scope = scope;
         this.parent = parent;
         this.top = parent != null ? parent.top : this;
         this.testClass = testClass;
         this.testMethod = testMethod;
         this.displayName = displayName;
         this.thread = thread;
         this.phase = SCOPE_CONTAINER.equals(scope) ? PHASE_BEFORE_ALL : PHASE_BEFORE_EACH;
      }

      /** Readable name for lifecycle messages. */
      String label() {
         if (testMethod != null) {
            return testClass + "#" + testMethod + " [" + displayName + "]";
         }
         return testClass + " [" + displayName + "]";
      }

      Map<String, Object> toSession(String attribution, String processId) {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("id", sessionId);
         m.put("key", key);
         m.put("scope", scope);
         m.put("parent_id", parent != null ? parent.sessionId : processId);
         m.put("class_session_id", top.sessionId);
         m.put("phase", phase);
         m.put("attribution", attribution);
         return m;
      }

      Map<String, Object> toTest() {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("engine", ENGINE);
         m.put("class", top.testClass);
         m.put("class_key", top.key);
         m.put("method", testMethod);
         m.put("display_name", displayName);
         return m;
      }
   }

   private static final Map<String, Node> NODES = new ConcurrentHashMap<>();
   private static volatile Node current;

   private SessionTracker() {
   }

   /** Starts a node below {@code parent} (null for a test class) and makes it the current node. */
   static Node start(String key, String scope, Node parent, String testClass, String testMethod, String displayName) {
      Node node = new Node(key, scope, parent, testClass, testMethod, displayName, Thread.currentThread());
      NODES.put(key, node);
      current = node;
      return node;
   }

   /** A node that was skipped without being started: own session, never becomes current. */
   static Node skipped(String key, String scope, Node parent, String testClass, String testMethod,
         String displayName) {
      return new Node(key, scope, parent, testClass, testMethod, displayName, Thread.currentThread());
   }

   static Node get(String key) {
      return NODES.get(key);
   }

   /** Ends a node: its parent becomes current and enters after_all. */
   static void finish(Node node) {
      if (NODES.remove(node.key) == null) {
         return;
      }
      if (node.parent != null) {
         node.parent.phase = PHASE_AFTER_ALL;
      }
      current = node.parent;
   }

   /** @return true if the node entered the given phase now, false if it already was in it. */
   static boolean enterPhase(Node node, String phase) {
      if (phase.equals(node.phase)) {
         return false;
      }
      node.phase = phase;
      return true;
   }

   static void reset() {
      NODES.clear();
      current = null;
   }

   /** Innermost active node, or null at process scope. */
   static Node current() {
      return current;
   }
}
