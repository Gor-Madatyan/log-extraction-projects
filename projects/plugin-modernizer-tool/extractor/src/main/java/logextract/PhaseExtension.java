/*
 * Test-log extractor for openapi-generator. Derived from the dependency-check / atlasmap / ai-git-bot
 * / microcks harnesses
 * (projects/microcks/extractor, Apache License 2.0, The Microcks Authors).
 */
package logextract;

import java.lang.reflect.Method;

import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

/**
 * Globally auto-detected Jupiter extension (junit.jupiter.extensions.autodetection.enabled=true) marking the exact
 * boundaries of the test method body, so that @BeforeEach / @AfterEach output can be told apart from the test itself.
 * Before/after-test-execution callbacks run immediately around the method invocation, after all @BeforeEach methods
 * and before all @AfterEach methods. Each transition is written as a phase_started lifecycle record (standard,
 * section 7).
 */
public class PhaseExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback, InvocationInterceptor {

   @Override
   public void beforeTestExecution(ExtensionContext context) {
      enter(context, SessionTracker.PHASE_TEST_BODY);
   }

   @Override
   public void afterTestExecution(ExtensionContext context) {
      enter(context, SessionTracker.PHASE_AFTER_EACH);
   }

   @Override
   public void interceptAfterEachMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> method,
         ExtensionContext context) throws Throwable {
      // Jupiter skips AfterTestExecutionCallback when @BeforeEach fails, but still runs @AfterEach.
      enter(context, SessionTracker.PHASE_AFTER_EACH);
      invocation.proceed();
   }

   private static void enter(ExtensionContext context, String phase) {
      Recorder rec = Recorder.get();
      SessionTracker.Node node = SessionTracker.enterPhase(context.getUniqueId(), phase);
      if (rec != null && node != null) {
         rec.emitPhaseStarted(node);
      }
   }
}
