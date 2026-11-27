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

import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Globally auto-detected Jupiter extension (junit.jupiter.extensions.autodetection.enabled=true) marking the exact
 * boundaries of the test method body, so that @BeforeEach / @AfterEach output can be told apart from the test itself.
 * Before/after-test-execution callbacks run immediately around the method invocation, after all @BeforeEach methods
 * and before all @AfterEach methods. Each transition is written as a phase_started lifecycle record (LogPath standard,
 * section 7).
 */
public class PhaseExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback {

   @Override
   public void beforeTestExecution(ExtensionContext context) {
      enter(context, SessionTracker.PHASE_TEST_BODY);
   }

   @Override
   public void afterTestExecution(ExtensionContext context) {
      enter(context, SessionTracker.PHASE_AFTER_EACH);
   }

   private static void enter(ExtensionContext context, String phase) {
      Recorder rec = Recorder.get();
      SessionTracker.Node node = SessionTracker.enterPhase(context.getUniqueId(), phase);
      if (rec != null && node != null) {
         rec.emitPhaseStarted(node);
      }
   }
}
