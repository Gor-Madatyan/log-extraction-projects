/*
 * LogPath test-log extractor for openapi-generator.
 */
package logpath.logextract;

import org.testng.IDataProviderListener;
import org.testng.IDataProviderMethod;
import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ITestContext;
import org.testng.ITestNGMethod;
import org.testng.ITestResult;

/**
 * TestNG side of the session tracking. Most openapi-generator tests are TestNG tests, run on the JUnit Platform by
 * testng-engine, which reports each test method (or data-provider row) to {@link LogExtractListener} but offers no
 * Jupiter-style callbacks, and reports nodes later / earlier than they really run. TestNG loads this listener through
 * ServiceLoader (META-INF/services/org.testng.ITestNGListener) and calls it immediately around every invoked method,
 * configuration methods included, and around every data provider. It
 * <ul>
 * <li>moves the active test session into {@code test_body} before a test method and into {@code after_each} after it
 * (the {@code phase_started} records);</li>
 * <li>when a {@code @BeforeMethod} starts, writes the previous test's deferred finish and opens the {@link Recorder}
 * buffer: testng-engine reports the test as started only after its {@code @BeforeMethod} methods, so their output is
 * held back and written into the test's {@code before_each} phase when the test starts;</li>
 * <li>does the same when a data provider runs during the test run (not during discovery): its output is written into the
 * data-provider container that testng-engine starts afterwards.</li>
 * </ul>
 * Tests run sequentially, so the active node ({@link SessionTracker#current()}) is the node of this invocation.
 */
public class TestNgPhaseListener implements IInvokedMethodListener, IDataProviderListener {

   @Override
   public void beforeInvocation(IInvokedMethod method, ITestResult testResult) {
      if (method.isTestMethod() && skipped(testResult)) {
         return; // TestNG also notifies methods it skips (failed configuration): their body never runs
      }
      if (method.isTestMethod()) {
         Recorder rec = Recorder.get();
         if (rec != null) {
            rec.flushBuffered(null, false); // normally empty: flushed when the test started
         }
         enter(SessionTracker.PHASE_TEST_BODY);
      } else if (method.isConfigurationMethod() && method.getTestMethod().isBeforeMethodConfiguration()) {
         openBuffer(Recorder.BUFFER_BEFORE_METHOD);
      }
   }

   @Override
   public void afterInvocation(IInvokedMethod method, ITestResult testResult) {
      if (method.isTestMethod() && !skipped(testResult)) {
         enter(SessionTracker.PHASE_AFTER_EACH);
      }
   }

   @Override
   public void beforeDataProviderExecution(IDataProviderMethod dataProviderMethod, ITestNGMethod method,
         ITestContext iTestContext) {
      openBuffer(Recorder.BUFFER_DATA_PROVIDER);
   }

   private static boolean skipped(ITestResult testResult) {
      return testResult != null && testResult.getStatus() == ITestResult.SKIP;
   }

   /** Opens the record buffer, unless at process scope (test discovery, which also evaluates data providers). */
   private static void openBuffer(String kind) {
      Recorder rec = Recorder.get();
      if (rec == null || SessionTracker.current() == null) {
         return;
      }
      LogExtractListener.flushDeferred();
      if (SessionTracker.current() != null) {
         rec.openBuffer(kind);
      }
   }

   private static void enter(String phase) {
      Recorder rec = Recorder.get();
      SessionTracker.Node current = SessionTracker.current();
      if (rec == null || current == null || !SessionTracker.SCOPE_TEST.equals(current.scope)
            || current.thread != Thread.currentThread() || !current.uniqueId.startsWith("[engine:testng]")) {
         return;
      }
      SessionTracker.Node node = SessionTracker.enterPhase(current.uniqueId, phase);
      if (node != null) {
         rec.emitPhaseStarted(node);
      }
   }
}
