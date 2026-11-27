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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps track of the JUnit node (test or container) currently executing in this JVM. Surefire / JUnit Jupiter execute
 * nodes sequentially (no parallel execution is configured in Microcks), so the innermost active node is the session
 * every log record belongs to, whatever thread emits it.
 */
final class SessionTracker {

   static final String TYPE_TEST = "test";
   static final String TYPE_CONTAINER = "container";

   static final String PHASE_CLASS_SETUP = "class_setup";
   static final String PHASE_BEFORE_EACH = "before_each";
   static final String PHASE_TEST = "test";
   static final String PHASE_AFTER_EACH = "after_each";
   static final String PHASE_CLASS_TEARDOWN = "class_teardown";

   /** One JUnit node being executed. */
   static final class Node {
      final String uniqueId;
      final String sessionId = UUID.randomUUID().toString();
      final String type;
      final Node parent;
      final String classSessionId;
      final String testClass;
      final String testMethod;
      final String displayName;
      final Thread thread;
      final long startNanos = System.nanoTime();
      volatile String phase;

      Node(String uniqueId, String type, Node parent, String testClass, String testMethod, String displayName,
            boolean classContainer, Thread thread) {
         this.uniqueId = uniqueId;
         this.type = type;
         this.parent = parent;
         this.testClass = testClass;
         this.testMethod = testMethod;
         this.displayName = displayName;
         this.thread = thread;
         if (parent != null && parent.classSessionId != null) {
            this.classSessionId = parent.classSessionId;
         } else {
            this.classSessionId = classContainer ? sessionId : null;
         }
         if (TYPE_CONTAINER.equals(type)) {
            this.phase = PHASE_CLASS_SETUP;
         } else {
            this.phase = uniqueId.contains("[dynamic-test:") ? PHASE_TEST : PHASE_BEFORE_EACH;
         }
      }

      Map<String, Object> toSession(String attribution) {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("id", sessionId);
         m.put("key", uniqueId);
         m.put("type", type);
         m.put("parent_id", parent != null ? parent.sessionId : null);
         m.put("class_session_id", classSessionId);
         m.put("test_class", testClass);
         m.put("test_method", testMethod);
         m.put("display_name", displayName);
         m.put("phase", phase);
         m.put("attribution", attribution);
         return m;
      }
   }

   private static final Map<String, Node> NODES = new ConcurrentHashMap<>();
   private static volatile Node current;

   private SessionTracker() {
   }

   static Node start(String uniqueId, String parentUniqueId, String type, String testClass, String testMethod,
         String displayName, boolean classContainer) {
      Node parent = parentUniqueId != null ? NODES.get(parentUniqueId) : null;
      Node node = new Node(uniqueId, type, parent, testClass, testMethod, displayName, classContainer,
            Thread.currentThread());
      NODES.put(uniqueId, node);
      current = node;
      return node;
   }

   /** Build a node for something that was skipped without being started (never becomes current). */
   static Node skipped(String uniqueId, String parentUniqueId, String type, String testClass, String testMethod,
         String displayName, boolean classContainer) {
      Node parent = parentUniqueId != null ? NODES.get(parentUniqueId) : null;
      return new Node(uniqueId, type, parent, testClass, testMethod, displayName, classContainer,
            Thread.currentThread());
   }

   static Node get(String uniqueId) {
      return NODES.get(uniqueId);
   }

   static Node finish(String uniqueId) {
      Node node = NODES.remove(uniqueId);
      if (node != null) {
         Node parent = node.parent;
         if (parent != null) {
            parent.phase = PHASE_CLASS_TEARDOWN;
         }
         current = parent;
      }
      return node;
   }

   static void setPhase(String uniqueId, String phase) {
      Node node = NODES.get(uniqueId);
      if (node != null) {
         node.phase = phase;
      }
   }

   static void reset() {
      NODES.clear();
      current = null;
   }

   /** Session description for a record emitted right now by the given thread. */
   static Map<String, Object> sessionFor(Thread thread, String forkSessionId, String module) {
      Node node = current;
      if (node == null) {
         Map<String, Object> m = new LinkedHashMap<>();
         m.put("id", forkSessionId);
         m.put("key", "fork:" + module);
         m.put("type", "fork");
         m.put("parent_id", null);
         m.put("class_session_id", null);
         m.put("test_class", null);
         m.put("test_method", null);
         m.put("display_name", null);
         m.put("phase", "fork");
         m.put("attribution", "none");
         return m;
      }
      return node.toSession(node.thread == thread ? "test_thread" : "concurrent");
   }
}
