package logextract.capture.slf4j;

import logextract.capture.CaptureConfig;
import logextract.capture.CodeOrigin;
import logextract.capture.LogSink;
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;
import org.slf4j.spi.MDCAdapter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Keeps the message pattern and its arguments apart (message_template + message_arguments) as well as the rendered message, and
 * records the source location of the log statement.
 */
class CaptureLogger extends LegacyAbstractLogger {

    private static final long serialVersionUID = 1L;

    private final transient MDCAdapter mdc;
    private final int minLevel = CaptureConfig.get().minLevel;

    CaptureLogger(String name, MDCAdapter mdc) {
        this.name = name;
        this.mdc = mdc;
    }

    @Override
    public boolean isTraceEnabled() {
        return minLevel <= 0;
    }

    @Override
    public boolean isDebugEnabled() {
        return minLevel <= 1;
    }

    @Override
    public boolean isInfoEnabled() {
        return minLevel <= 2;
    }

    @Override
    public boolean isWarnEnabled() {
        return minLevel <= 3;
    }

    @Override
    public boolean isErrorEnabled() {
        return minLevel <= 4;
    }

    @Override
    protected String getFullyQualifiedCallerName() {
        return null;
    }

    @Override
    protected void handleNormalizedLoggingCall(Level level, Marker marker, String pattern, Object[] arguments, Throwable throwable) {
        CodeOrigin.Caller caller = CodeOrigin.findCaller(CodeOrigin.LOGGING_FRAMES);

        LogSink.Entry entry = new LogSink.Entry();
        entry.origin = caller == null ? CodeOrigin.unresolved() : caller.origin;
        entry.recordType = "log";
        entry.level = level.name();
        entry.logger = name;
        entry.template = pattern;
        entry.arguments = pattern == null ? null : arguments(arguments);
        entry.message = pattern == null ? "" : MessageFormatter.basicArrayFormat(pattern, arguments);
        entry.caller = caller;
        entry.throwable = throwable;
        Map<String, String> context = mdc.getCopyOfContextMap();
        entry.context = context;
        LogSink.get().emit(entry);
    }

    private static List<String> arguments(Object[] arguments) {
        if (arguments == null) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>(arguments.length);
        for (Object argument : arguments) {
            result.add(render(argument));
        }
        return result;
    }

    private static String render(Object value) {
        if (value == null) {
            return null;
        }
        try {
            if (value instanceof Object[]) {
                return Arrays.deepToString((Object[]) value);
            }
            if (value.getClass().isArray()) {
                return Arrays.deepToString(new Object[] {value}).replaceAll("^\\[|\\]$", "");
            }
            return String.valueOf(value);
        } catch (RuntimeException e) {
            return "[FAILED toString(): " + e + "]";
        }
    }

}
