/*
 * LogPath test-log extractor for dm.ai (dmtools-core). Derived from the LogPath metastore2 / javarosa / atlasmap / ai-git-bot /
 * microcks harnesses
 * (microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps track of the JUnit node (test or container) currently executing in this JVM. Gradle's single test worker runs
 * the JUnit 4 (vintage engine) and JUnit Jupiter tests sequentially (dmtools-core configures no parallel execution), so the
 * innermost active node is the session every log record belongs to, whatever thread emits it (LogPath standard, section 6).
 */
final class SessionTracker {

   static final String SCOPE_PROCESS = "process";
   static final String SCOPE_TEST = "test";
   static final String SCOPE_CONTAINER = "container";

   static final String PHASE_BEFORE_ALL = "before_all";
   static final String PHASE_BEFORE_EACH = "before_each";
   static final String PHASE_TEST_BODY = "test_body";
   static final String PHASE_AFTER_EACH = "after_each";
   static final String PHASE_AFTER_ALL = "after_all";

   private static final Pattern ENGINE = Pattern.compile("^\\[engine:([^\\]]+)\\]");

   /** One JUnit node being executed (or skipped). */
   static final class Node {
      final String uniqueId;
      final String sessionId = UUID.randomUUID().toString();
      final String scope;
      final Node parent;
      /** Outermost container of the node (itself for a top-level container). */
      final Node top;
      final String testClass;
      final String testMethod;
      final String displayName;
      final Thread thread;
      final long startNanos = System.nanoTime();
      volatile String phase;

      Node(String uniqueId, String scope, Node parent, String testClass, String testMethod, String displayName,
            Thread thread, boolean skipped) {
         this.uniqueId = uniqueId;
         this.scope = scope;
         this.parent = parent;
         this.top = parent != null ? parent.top : this;
         // JUnit 4 Parameterized rows are containers without a class source: they belong to the enclosing class.
         this.testClass = testClass != null ? testClass : parent != null ? parent.testClass : null;
         // Dynamic tests have no method source: name the @TestFactory method of the enclosing container.
         this.testMethod = testMethod != null ? testMethod
               : SCOPE_TEST.equals(scope) && parent != null && parent.testMethod != null ? parent.testMethod
               : SCOPE_TEST.equals(scope) ? displayName : null;
         this.displayName = displayName;
         this.thread = thread;
         if (SCOPE_CONTAINER.equals(scope)) {
            this.phase = PHASE_BEFORE_ALL;
         } else {
            // JUnit 4 tests (vintage engine) start in before_each when the phase agent (Junit4PhaseAgent) is active:
            // it marks test_body / after_each around the @Test method. Without the agent, and for dynamic tests, the
            // whole execution is the body.
            boolean vintage = uniqueId.startsWith("[engine:junit-vintage]");
            this.phase = !skipped && (uniqueId.contains("[dynamic-test:") || vintage && !Junit4PhaseAgent.active())
                  ? PHASE_TEST_BODY
                  : PHASE_BEFORE_EACH;
         }
      }

      /** True when the node starts directly in test_body, so test_started must be followed by phase_started. */
      boolean startsInBody() {
         return PHASE_TEST_BODY.equals(phase);
      }

      /** Readable name for lifecycle messages. */
      String label() {
         String cls = testClass != null ? testClass : "?";
         if (testMethod != null) {
            return cls + "#" + testMethod + " [" + displayName + "]";
         }
         return cls + " [" + displayName + "]";
      }

      Map<String, Object> toSession(String attribution, String processId) {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("id", sessionId);
         m.put("key", uniqueId);
         m.put("scope", scope);
         m.put("parent_id", parent != null ? parent.sessionId : processId);
         m.put("class_session_id", top.sessionId);
         m.put("phase", phase);
         m.put("attribution", attribution);
         return m;
      }

      Map<String, Object> toTest() {
         Map<String, Object> m = new LinkedHashMap<>();
         Matcher e = ENGINE.matcher(uniqueId);
         m.put("engine", e.find() ? e.group(1) : "unknown");
         m.put("class", top.testClass != null ? top.testClass : top.displayName);
         m.put("class_key", top.uniqueId);
         m.put("method", testMethod);
         m.put("display_name", displayName);
         return m;
      }
   }

   private static final Map<String, Node> NODES = new ConcurrentHashMap<>();
   private static volatile Node current;

   private SessionTracker() {
   }

   static Node start(String uniqueId, String parentUniqueId, String scope, String testClass, String testMethod,
         String displayName) {
      Node parent = parentUniqueId != null ? NODES.get(parentUniqueId) : null;
      Node node = new Node(uniqueId, scope, parent, testClass, testMethod, displayName, Thread.currentThread(),
            false);
      NODES.put(uniqueId, node);
      current = node;
      return node;
   }

   /** Build a node for something that was skipped without being started: own session, never becomes current. */
   static Node skipped(String uniqueId, String parentUniqueId, String scope, String testClass, String testMethod,
         String displayName) {
      Node parent = parentUniqueId != null ? NODES.get(parentUniqueId) : null;
      return new Node(uniqueId, scope, parent, testClass, testMethod, displayName, Thread.currentThread(), true);
   }

   static Node get(String uniqueId) {
      return NODES.get(uniqueId);
   }

   static Node finish(String uniqueId) {
      Node node = NODES.remove(uniqueId);
      if (node != null) {
         Node parent = node.parent;
         if (parent != null) {
            parent.phase = PHASE_AFTER_ALL;
         }
         current = parent;
      }
      return node;
   }

   /** @return the node if it entered the given phase now, null if unknown or already in it. */
   static Node enterPhase(String uniqueId, String phase) {
      Node node = NODES.get(uniqueId);
      if (node == null || phase.equals(node.phase)) {
         return null;
      }
      node.phase = phase;
      return node;
   }

   /**
    * Enters a phase of the current test node, if the calling thread is the one executing it.
    * @return the node if it entered the given phase now, null otherwise.
    */
   static Node enterPhaseOfCurrentTest(String phase) {
      Node node = current;
      if (node == null || !SCOPE_TEST.equals(node.scope) || node.thread != Thread.currentThread()
            || phase.equals(node.phase)) {
         return null;
      }
      node.phase = phase;
      return node;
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
