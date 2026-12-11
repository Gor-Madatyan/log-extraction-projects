package logextract.capture.junit;

import logextract.capture.TestContext;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Splits a test execution into before_each / test_body / after_each. Registered for every test class
 * through Jupiter's extension auto-detection; the callbacks run right before and right after the test
 * method, i.e. after all {@code @BeforeEach} and before all {@code @AfterEach} methods.
 */
public class PhaseTrackingExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback {

    @Override
    public void beforeTestExecution(ExtensionContext context) {
        CaptureListener.phaseChanged(context.getUniqueId(), TestContext.TEST_BODY);
    }

    @Override
    public void afterTestExecution(ExtensionContext context) {
        CaptureListener.phaseChanged(context.getUniqueId(), TestContext.AFTER_EACH);
    }

}
