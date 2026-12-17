/*
 * Test-log extractor for super-fields. Derived from the hakunapi harness (projects/hakunapi/extractor), itself derived
 * from the dm-ai / metastore2 / microcks harnesses (projects/microcks/extractor, Apache License 2.0, The Microcks
 * Authors).
 */
package logextract;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatchers;

/**
 * Java agent ({@code -javaagent:logextract.jar}) that gives JUnit 4 tests the phase boundaries the JUnit Jupiter
 * extension gives Jupiter tests in the other harnesses. The vintage engine has no callback around the test
 * method, so the agent adds advice to {@code org.junit.runners.model.FrameworkMethod#invokeExplosively}, through which
 * JUnit 4 invokes every {@code @Before}, {@code @Test}, {@code @After}, {@code @BeforeClass} and {@code @AfterClass}
 * method:
 * <ul>
 * <li>entering a {@code @Test} method: phase {@code test_body};</li>
 * <li>leaving it (normally or by an exception): phase {@code after_each}; {@code @After} methods run after it;</li>
 * <li>entering an {@code @After} method (only reached without a body, e.g. after a failing {@code @Before}):
 * {@code after_each}.</li>
 * </ul>
 * Each transition writes a phase_started lifecycle record (standard, section 7). Only the thread executing
 * the current test changes its phase. Without the agent, vintage tests are recorded entirely in test_body.
 */
public final class Junit4PhaseAgent {

   private static final String FRAMEWORK_METHOD = "org.junit.runners.model.FrameworkMethod";
   private static volatile boolean active;

   private Junit4PhaseAgent() {
   }

   static boolean active() {
      return active;
   }

   public static void premain(String args, Instrumentation inst) {
      new AgentBuilder.Default()
            .disableClassFormatChanges()
            .with(AgentBuilder.TypeStrategy.Default.DECORATE)
            .ignore(ElementMatchers.not(ElementMatchers.named(FRAMEWORK_METHOD)))
            .type(ElementMatchers.named(FRAMEWORK_METHOD))
            .transform((builder, type, loader, module, domain) -> builder
                  .visit(Advice.to(InvokeAdvice.class).on(ElementMatchers.named("invokeExplosively"))))
            .installOn(inst);
      active = true;
   }

   /** Inlined into FrameworkMethod#invokeExplosively. */
   public static final class InvokeAdvice {

      private InvokeAdvice() {
      }

      @Advice.OnMethodEnter
      static void enter(@Advice.This Object frameworkMethod) {
         Junit4PhaseAgent.onEnter(frameworkMethod);
      }

      @Advice.OnMethodExit(onThrowable = Throwable.class)
      static void exit(@Advice.This Object frameworkMethod) {
         Junit4PhaseAgent.onExit(frameworkMethod);
      }
   }

   public static void onEnter(Object frameworkMethod) {
      Method m = method(frameworkMethod);
      if (m == null) {
         return;
      }
      if (m.isAnnotationPresent(org.junit.Test.class)) {
         enter(SessionTracker.PHASE_TEST_BODY);
      } else if (m.isAnnotationPresent(org.junit.After.class)) {
         enter(SessionTracker.PHASE_AFTER_EACH);
      }
   }

   public static void onExit(Object frameworkMethod) {
      Method m = method(frameworkMethod);
      if (m != null && m.isAnnotationPresent(org.junit.Test.class)) {
         enter(SessionTracker.PHASE_AFTER_EACH);
      }
   }

   private static Method method(Object frameworkMethod) {
      try {
         return ((org.junit.runners.model.FrameworkMethod) frameworkMethod).getMethod();
      } catch (Throwable t) {
         return null;
      }
   }

   private static void enter(String phase) {
      try {
         Recorder rec = Recorder.get();
         SessionTracker.Node node = SessionTracker.enterPhaseOfCurrentTest(phase);
         if (rec != null && node != null) {
            rec.emitPhaseStarted(node);
         }
      } catch (Throwable ignored) {
         // Never let the harness change a test's outcome.
      }
   }
}
