/*
 * Test-log extractor for swagger-core. Session mapping for TestNG run natively by Surefire's TestNG provider.
 */
package logextract;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.testng.IClassListener;
import org.testng.IConfigurationListener;
import org.testng.IDataProviderListener;
import org.testng.IDataProviderMethod;
import org.testng.IExecutionListener;
import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ISuite;
import org.testng.ISuiteListener;
import org.testng.ITestClass;
import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.ITestNGMethod;
import org.testng.ITestResult;
import org.testng.annotations.Ignore;

/**
 * TestNG listener (loaded by TestNG through ServiceLoader, META-INF/services/org.testng.ITestNGListener) that maps a
 * TestNG run onto the sessions and lifecycle events of the standard (SCHEMA.md, "Sessions"):
 * <ul>
 * <li>a test class is a container ({@code [engine:testng]/[class:FQN]}) from {@link #onBeforeClass} to the next
 * boundary after its {@code @AfterClass} methods (TestNG calls {@link #onAfterClass} before them): its
 * {@code @BeforeClass} methods run in {@code before_all}, its {@code @AfterClass} methods in {@code after_all}. The
 * class is the one TestNG runs the methods for, also for configuration methods inherited from a base class;</li>
 * <li>a data-driven test method is a container ({@code …/[method:m(types)]}) opened when its data provider runs, with
 * one test per row ({@code …/[method:m(types)]/[invoc:N]}, N from 0);</li>
 * <li>any other test method is a test ({@code …/[method:m(types)]}). A test starts when its first {@code @BeforeMethod}
 * is invoked (or the test method itself when it has none; TestNG announces skipped methods too, so announcements do
 * not start a test), enters {@code test_body} when the method is invoked and
 * {@code after_each} when it returns, and is reported finished at the next boundary of the run (next test, data
 * provider, class end, class- or suite-level configuration): TestNG reports the result before the
 * {@code @AfterMethod} methods run, and their output stays inside the test;</li>
 * <li>{@code @BeforeSuite}, {@code @BeforeTest}, {@code @AfterTest}, {@code @AfterSuite} and the instantiation of the
 * test classes run outside any class: process scope.</li>
 * </ul>
 * Outcomes: TestNG success → SUCCESSFUL; failure → FAILED; a started test that TestNG reports skipped → FAILED with the
 * configuration failure when one of its {@code @BeforeMethod} / {@code @AfterMethod} failed, else ABORTED with the
 * skip reason (SkipException); a successful test whose {@code @AfterMethod} failed → FAILED. A test TestNG skips without
 * running any of its code gets only a {@code skipped} record. So does a disabled test method (TestNG's {@code @Ignore}
 * or {@code @Test(enabled = false)}), which TestNG removes before the run and reports to no listener: the disabled
 * methods are taken from {@link ITestContext#getExcludedMethods()} when the {@code <test>} starts, and each gets its
 * {@code skipped} record when its class's container starts; a class whose methods are all disabled never starts, so it
 * gets a {@code skipped} container record when the {@code <test>} ends. A class container is FAILED when one of its
 * {@code @BeforeClass} / {@code @AfterClass} methods failed. Surefire runs the tests of a module sequentially on one
 * thread, so all callbacks come from that thread, one after the other.
 */
public class TestNgListener implements IExecutionListener, ISuiteListener, ITestListener, IClassListener,
      IInvokedMethodListener, IConfigurationListener, IDataProviderListener {

   private static final String ENGINE_KEY = "[engine:" + SessionTracker.ENGINE + "]";

   // State of the run. TestNG instantiates the listener once per interface in some versions: keep it static.
   private static final Object LOCK = new Object();
   private static boolean planStarted;
   private static boolean planFinished;
   private static long planStartNanos;
   private static long testsFound;
   private static long containersFound;
   private static final Map<String, Long> COUNTS = new LinkedHashMap<>();

   private static SessionTracker.Node classNode;
   private static Throwable classFailure;
   /** onAfterClass was called for the open class: its @AfterClass methods may still run. */
   private static boolean classEnded;
   /** Test method of the @BeforeMethod announced by beforeConfiguration, until it is invoked. */
   private static ITestNGMethod beforeMethodFor;
   private static SessionTracker.Node dpNode;
   private static ITestNGMethod dpMethod;
   private static Throwable dpFailure;
   private static int dpInvocation;

   private static SessionTracker.Node testNode;
   private static ITestNGMethod testMethod;
   private static boolean testBodyEntered;
   private static ITestResult testResult;
   private static Throwable testConfigFailure;
   /** Disabled test methods not yet reported, by test class name, then by key (deterministic order). */
   private static final Map<String, Map<String, ITestNGMethod>> DISABLED = new TreeMap<>();

   // ------------------------------------------------------------------ plan

   @Override
   public void onStart(ISuite suite) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      synchronized (LOCK) {
         if (planStarted) {
            return;
         }
         planStarted = true;
         planStartNanos = System.nanoTime();
         Map<String, Object> details = new LinkedHashMap<>();
         details.put("tests_found", (long) suite.getAllMethods().size());
         rec.emitLifecycle("plan_started", "Test plan started (" + suite.getAllMethods().size() + " test methods)",
               "INFO", null, null, null, null, null, details);
      }
   }

   @Override
   public void onFinish(ISuite suite) {
      synchronized (LOCK) {
         closeClass();
      }
   }

   @Override
   public void onExecutionFinish() {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      synchronized (LOCK) {
         if (!planStarted || planFinished) {
            return;
         }
         closeClass();
         reportDisabledClasses();
         planFinished = true;
         Map<String, Object> details = new LinkedHashMap<>();
         details.put("tests_found", testsFound);
         details.put("tests_successful", COUNTS.getOrDefault("tests_successful", 0L));
         details.put("tests_failed", COUNTS.getOrDefault("tests_failed", 0L));
         details.put("tests_aborted", COUNTS.getOrDefault("tests_aborted", 0L));
         details.put("tests_skipped", COUNTS.getOrDefault("tests_skipped", 0L));
         details.put("containers_found", containersFound);
         details.put("containers_failed", COUNTS.getOrDefault("containers_failed", 0L));
         boolean failed = COUNTS.getOrDefault("tests_failed", 0L) + COUNTS.getOrDefault("containers_failed", 0L) > 0;
         SessionTracker.reset();
         rec.emitLifecycle("plan_finished", "Test plan finished " + details, failed ? "ERROR" : "INFO", null,
               failed ? "FAILED" : "SUCCESSFUL", millisSince(planStartNanos), null, null, details);
      }
   }

   @Override
   public void onStart(ITestContext context) {
      synchronized (LOCK) {
         // Methods excluded by groups or by the selection stay enabled; only the disabled ones are skipped tests, and
         // only those the selection would have run.
         List<String[]> filter = selection();
         for (ITestNGMethod m : context.getExcludedMethods()) {
            if (!m.getEnabled() && selected(filter, classOf(m).getName(), m.getMethodName())) {
               DISABLED.computeIfAbsent(classOf(m).getName(), k -> new TreeMap<>()).putIfAbsent(methodKey(m), m);
            }
         }
      }
   }

   /**
    * The -Dtest filter of this module as run-tests.sh resolved it (LOGEXTRACT_TEST_FILTER: fully-qualified class names,
    * each with an optional Surefire method part {@code #m1+m2}, wildcards allowed there; {@code !} entries exclude):
    * {class, method pattern or null} per include entry. Empty = suite mode, every class and method is selected.
    */
   private static List<String[]> selection() {
      List<String[]> out = new ArrayList<>();
      String f = System.getenv("LOGEXTRACT_TEST_FILTER");
      if (f == null || f.isBlank()) {
         return out;
      }
      for (String e : f.split(",")) {
         e = e.strip();
         if (e.isEmpty() || e.startsWith("!")) {
            continue;
         }
         int hash = e.indexOf('#');
         out.add(hash < 0 ? new String[] { e, null } : new String[] { e.substring(0, hash), e.substring(hash + 1) });
      }
      return out;
   }

   private static boolean selected(List<String[]> filter, String className, String methodName) {
      if (filter.isEmpty()) {
         return true;
      }
      for (String[] e : filter) {
         if (!e[0].equals(className)) {
            continue;
         }
         if (e[1] == null) {
            return true;
         }
         for (String p : e[1].split("\\+")) {
            String regex = Pattern.quote(p).replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q");
            if (methodName.matches(regex)) {
               return true;
            }
         }
      }
      return false;
   }

   @Override
   public void onFinish(ITestContext context) {
      synchronized (LOCK) {
         closeClass();
         reportDisabledClasses();
      }
   }

   // ------------------------------------------------------------------ classes

   @Override
   public void onBeforeClass(ITestClass testClass) {
      synchronized (LOCK) {
         ensureClass(testClass.getRealClass());
      }
   }

   @Override
   public void onAfterClass(ITestClass testClass) {
      synchronized (LOCK) {
         // TestNG calls this before the class's @AfterClass methods: the class stays open (after_all) until the next
         // boundary, so their output stays in it.
         if (classNode != null && classNode.testClass.equals(testClass.getRealClass().getName())) {
            closeDataProvider();
            classEnded = true;
         }
      }
   }

   // ------------------------------------------------------------------ configuration methods

   @Override
   public void beforeConfiguration(ITestResult tr, ITestNGMethod tm) {
      synchronized (LOCK) {
         ITestNGMethod config = tr.getMethod();
         if (config.isBeforeMethodConfiguration()) {
            // The test starts when the @BeforeMethod is invoked (beforeInvocation): TestNG also announces the
            // configuration methods it then skips.
            beforeMethodFor = tm;
         } else if (config.isAfterMethodConfiguration()) {
            // after_each, also when the test body never ran (a failed @BeforeMethod). An @AfterMethod of a test
            // TestNG skipped without starting it stays in the enclosing container.
            if (testNode != null && same(testMethod, tm)) {
               enterPhase(SessionTracker.PHASE_AFTER_EACH);
            }
         } else if (config.isBeforeClassConfiguration()) {
            ensureClass(classOf(config));
         } else if (config.isAfterClassConfiguration()) {
            closeDataProvider();
            ensureClass(classOf(config));
            // after_all, also when no test of the class ran (a failed @BeforeClass)
            if (classNode != null) {
               SessionTracker.enterPhase(classNode, SessionTracker.PHASE_AFTER_ALL);
            }
         } else {
            // @BeforeSuite / @BeforeTest / @AfterTest / @AfterSuite / groups: outside any class
            closeClass();
         }
      }
   }

   @Override
   public void onConfigurationFailure(ITestResult tr, ITestNGMethod tm) {
      synchronized (LOCK) {
         ITestNGMethod config = tr.getMethod();
         if ((config.isBeforeMethodConfiguration() || config.isAfterMethodConfiguration()) && testNode != null) {
            if (testConfigFailure == null) {
               testConfigFailure = tr.getThrowable();
            }
         } else if ((config.isBeforeClassConfiguration() || config.isAfterClassConfiguration()) && classNode != null) {
            if (classFailure == null) {
               classFailure = tr.getThrowable();
            }
         }
      }
   }

   // ------------------------------------------------------------------ data providers

   @Override
   public void beforeDataProviderExecution(IDataProviderMethod dataProviderMethod, ITestNGMethod method,
         ITestContext context) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      synchronized (LOCK) {
         closeDataProvider();
         ensureClass(classOf(method));
         dpMethod = method;
         dpFailure = null;
         dpInvocation = 0;
         dpNode = SessionTracker.start(methodKey(method), SessionTracker.SCOPE_CONTAINER, classNode,
               classOf(method).getName(), method.getMethodName(), displayName(method));
         containersFound++;
         rec.emitLifecycle("container_started", "Container started: " + dpNode.label(), "INFO", dpNode, null, null,
               null, null, null);
      }
   }

   @Override
   public void onDataProviderFailure(ITestNGMethod method, ITestContext context, RuntimeException exception) {
      synchronized (LOCK) {
         if (dpNode != null && same(dpMethod, method) && dpFailure == null) {
            dpFailure = exception;
         }
      }
   }

   // ------------------------------------------------------------------ tests

   @Override
   public void beforeInvocation(IInvokedMethod method, ITestResult result) {
      if (result.getStatus() == ITestResult.SKIP) {
         return; // TestNG also notifies the methods it skips: they never run
      }
      if (method.isConfigurationMethod()) {
         synchronized (LOCK) {
            if (method.getTestMethod().isBeforeMethodConfiguration() && beforeMethodFor != null) {
               ensureTest(beforeMethodFor);
            }
         }
         return;
      }
      if (!method.isTestMethod()) {
         return;
      }
      synchronized (LOCK) {
         ensureTest(method.getTestMethod());
         testBodyEntered = true;
         enterPhase(SessionTracker.PHASE_TEST_BODY);
      }
   }

   @Override
   public void afterInvocation(IInvokedMethod method, ITestResult result) {
      if (!method.isTestMethod()) {
         return;
      }
      synchronized (LOCK) {
         if (testNode != null && testBodyEntered && same(testMethod, method.getTestMethod())) {
            enterPhase(SessionTracker.PHASE_AFTER_EACH);
         }
      }
   }

   @Override
   public void onTestSuccess(ITestResult result) {
      result(result);
   }

   @Override
   public void onTestFailure(ITestResult result) {
      result(result);
   }

   @Override
   public void onTestFailedButWithinSuccessPercentage(ITestResult result) {
      result(result);
   }

   @Override
   public void onTestFailedWithTimeout(ITestResult result) {
      result(result);
   }

   @Override
   public void onTestSkipped(ITestResult result) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      synchronized (LOCK) {
         ITestNGMethod method = result.getMethod();
         if (testNode != null && testResult == null && same(testMethod, method)) {
            testResult = result; // started (a @BeforeMethod ran or the body threw SkipException)
            return;
         }
         // Skipped without running any of its code (a configuration failed, a dependency failed...).
         finishTest();
         ensureClass(classOf(method));
         if (!(method.isDataDriven() && dpNode != null && same(dpMethod, method))) {
            closeDataProvider();
         }
         SessionTracker.Node parent = dpNode != null && same(dpMethod, method) ? dpNode : classNode;
         String key = parent == dpNode ? dpNode.key + "/[invoc:" + dpInvocation++ + "]" : methodKey(method);
         String display = parent == dpNode ? displayName(method) + "[" + (dpInvocation - 1) + "]" : displayName(method);
         SessionTracker.Node node = SessionTracker.skipped(key, SessionTracker.SCOPE_TEST, parent,
               classOf(method).getName(), method.getMethodName(), display);
         testsFound++;
         count("tests_skipped");
         Throwable t = result.getThrowable();
         String reason = t != null ? t.getMessage() != null ? t.getMessage() : t.getClass().getName() : null;
         rec.emitLifecycle("skipped", "Skipped: " + node.label() + (reason != null ? " - " + reason : ""), "WARN",
               node, "SKIPPED", null, reason, null, null);
      }
   }

   private static void result(ITestResult result) {
      synchronized (LOCK) {
         ITestNGMethod method = result.getMethod();
         if (testNode == null || testResult != null || testMethod != method) {
            ensureTest(method); // reported without any earlier callback (data provider failure...)
         }
         testResult = result;
      }
   }

   // ------------------------------------------------------------------ node management (LOCK held)

   private static void ensureClass(Class<?> type) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      String name = type.getName();
      if (classNode != null && classNode.testClass.equals(name)) {
         return;
      }
      if (classNode != null && !classEnded) {
         Recorder.originalErr().println("[logextract] WARNING: class " + name + " started while "
               + classNode.testClass + " was still running (TestNG interleaves classes); closing the earlier one");
      }
      closeClass();
      classFailure = null;
      classEnded = false;
      classNode = SessionTracker.start(ENGINE_KEY + "/[class:" + name + "]", SessionTracker.SCOPE_CONTAINER, null,
            name, null, type.getSimpleName());
      containersFound++;
      rec.emitLifecycle("container_started", "Container started: " + classNode.label(), "INFO", classNode, null,
            null, null, null, null);
      Map<String, ITestNGMethod> disabled = DISABLED.remove(name);
      if (disabled != null) {
         for (ITestNGMethod m : disabled.values()) {
            SessionTracker.Node node = SessionTracker.skipped(methodKey(m), SessionTracker.SCOPE_TEST, classNode, name,
                  m.getMethodName(), displayName(m));
            testsFound++;
            count("tests_skipped");
            String reason = disabledReason(m);
            rec.emitLifecycle("skipped", "Skipped: " + node.label() + " - " + reason, "WARN", node, "SKIPPED", null,
                  reason, null, null);
         }
      }
   }

   /**
    * skipped container records for the test classes whose methods are all disabled: TestNG never starts them. Their
    * methods are not reported one by one.
    */
   private static void reportDisabledClasses() {
      Recorder rec = Recorder.get();
      if (rec == null || DISABLED.isEmpty()) {
         DISABLED.clear();
         return;
      }
      for (Map<String, ITestNGMethod> methods : new ArrayList<>(DISABLED.values())) {
         ITestNGMethod first = methods.values().iterator().next();
         Class<?> type = classOf(first);
         SessionTracker.Node node = SessionTracker.skipped(ENGINE_KEY + "/[class:" + type.getName() + "]",
               SessionTracker.SCOPE_CONTAINER, null, type.getName(), null, type.getSimpleName());
         containersFound++;
         String reason = disabledReason(first);
         rec.emitLifecycle("skipped", "Skipped: " + node.label() + " - " + reason, "WARN", node, "SKIPPED", null,
               reason, null, null);
      }
      DISABLED.clear();
   }

   /** The text of the @Ignore that disables the method (on it, its class or its package), else @Test(enabled = false). */
   private static String disabledReason(ITestNGMethod m) {
      Method method = m.getConstructorOrMethod().getMethod();
      Class<?> type = classOf(m);
      Ignore ignore = method != null ? method.getAnnotation(Ignore.class) : null;
      if (ignore == null) {
         ignore = type.getAnnotation(Ignore.class);
      }
      if (ignore == null && type.getPackage() != null) {
         ignore = type.getPackage().getAnnotation(Ignore.class);
      }
      if (ignore != null) {
         return ignore.value().isEmpty() ? "@Ignore" : ignore.value();
      }
      return "@Test(enabled = false)";
   }

   /** Makes the test invocation of {@code method} the active test, starting it if it is not active yet. */
   private static void ensureTest(ITestNGMethod method) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      if (testNode != null && testResult == null && same(testMethod, method)) {
         return;
      }
      finishTest();
      ensureClass(classOf(method));
      SessionTracker.Node parent = classNode;
      String key;
      String display;
      if (method.isDataDriven() && dpNode != null && same(dpMethod, method)) {
         parent = dpNode;
         key = dpNode.key + "/[invoc:" + dpInvocation + "]";
         display = displayName(method) + "[" + dpInvocation + "]";
         dpInvocation++;
      } else {
         closeDataProvider();
         key = methodKey(method);
         display = displayName(method);
      }
      testNode = SessionTracker.start(key, SessionTracker.SCOPE_TEST, parent, classOf(method).getName(),
            method.getMethodName(), display);
      testMethod = method;
      testBodyEntered = false;
      testResult = null;
      testConfigFailure = null;
      testsFound++;
      rec.emitLifecycle("test_started", "Test started: " + testNode.label(), "INFO", testNode, null, null, null, null,
            null);
   }

   private static void enterPhase(String phase) {
      Recorder rec = Recorder.get();
      if (rec != null && testNode != null && SessionTracker.enterPhase(testNode, phase)) {
         rec.emitPhaseStarted(testNode);
      }
   }

   /** Writes test_finished for the active test, if any. */
   private static void finishTest() {
      Recorder rec = Recorder.get();
      if (rec == null || testNode == null) {
         return;
      }
      SessionTracker.Node node = testNode;
      ITestResult result = testResult;
      String status;
      Throwable failure = null;
      String reason = null;
      if (result == null) {
         status = "ABORTED";
         reason = "TestNG reported no result for this invocation";
      } else {
         switch (result.getStatus()) {
            case ITestResult.SUCCESS -> {
               status = testConfigFailure != null ? "FAILED" : "SUCCESSFUL";
               failure = testConfigFailure;
            }
            case ITestResult.SKIP -> {
               if (testConfigFailure != null) {
                  status = "FAILED";
                  failure = testConfigFailure;
               } else {
                  status = "ABORTED";
                  Throwable t = result.getThrowable();
                  reason = t != null ? t.getMessage() != null ? t.getMessage() : t.getClass().getName() : null;
               }
            }
            default -> {
               status = "FAILED";
               failure = result.getThrowable() != null ? result.getThrowable() : testConfigFailure;
            }
         }
      }
      count("tests_" + status.toLowerCase());
      String level = switch (status) {
         case "SUCCESSFUL" -> "INFO";
         case "ABORTED" -> "WARN";
         default -> "ERROR";
      };
      rec.emitLifecycle("test_finished", "Test finished: " + node.label() + " -> " + status, level, node, status,
            millisSince(node.startNanos), reason, failure, null);
      SessionTracker.finish(node);
      testNode = null;
      testMethod = null;
      testResult = null;
      testConfigFailure = null;
      testBodyEntered = false;
   }

   private static void closeDataProvider() {
      finishTest();
      Recorder rec = Recorder.get();
      if (rec == null || dpNode == null) {
         return;
      }
      SessionTracker.Node node = dpNode;
      finishContainer(rec, node, dpFailure);
      dpNode = null;
      dpMethod = null;
      dpFailure = null;
   }

   private static void closeClass() {
      closeDataProvider();
      Recorder rec = Recorder.get();
      if (rec == null || classNode == null) {
         return;
      }
      finishContainer(rec, classNode, classFailure);
      classNode = null;
      classFailure = null;
      classEnded = false;
   }

   private static void finishContainer(Recorder rec, SessionTracker.Node node, Throwable failure) {
      String status = failure != null ? "FAILED" : "SUCCESSFUL";
      if (failure != null) {
         count("containers_failed");
      }
      rec.emitLifecycle("container_finished", "Container finished: " + node.label() + " -> " + status,
            failure != null ? "ERROR" : "INFO", node, status, millisSince(node.startNanos), null, failure, null);
      SessionTracker.finish(node);
   }

   // ------------------------------------------------------------------ helpers

   private static String methodKey(ITestNGMethod method) {
      String types = Arrays.stream(method.getConstructorOrMethod().getParameterTypes()).map(Class::getName)
            .collect(Collectors.joining(", "));
      return ENGINE_KEY + "/[class:" + classOf(method).getName() + "]/[method:" + method.getMethodName() + "("
            + types + ")]";
   }

   private static String displayName(ITestNGMethod method) {
      String types = Arrays.stream(method.getConstructorOrMethod().getParameterTypes()).map(Class::getSimpleName)
            .collect(Collectors.joining(", "));
      return method.getMethodName() + "(" + types + ")";
   }

   /**
    * The test class a method runs for. For a configuration or test method inherited from a base class (Arquillian's
    * {@code @BeforeClass}...), {@link ITestNGMethod#getRealClass()} can name the base class; the test class is the one
    * TestNG instantiated.
    */
   private static Class<?> classOf(ITestNGMethod method) {
      return method.getTestClass() != null ? method.getTestClass().getRealClass() : method.getRealClass();
   }

   /** Same test method; TestNG may hand out clones of one ITestNGMethod to different callbacks. */
   private static boolean same(ITestNGMethod a, ITestNGMethod b) {
      if (a == b) {
         return true;
      }
      if (a == null || b == null) {
         return false;
      }
      return classOf(a) == classOf(b)
            && a.getConstructorOrMethod().getMethod().equals(b.getConstructorOrMethod().getMethod());
   }

   private static void count(String key) {
      COUNTS.merge(key, 1L, Long::sum);
   }

   private static Double millisSince(long startNanos) {
      return Math.round((System.nanoTime() - startNanos) / 1000.0) / 1000.0;
   }
}
