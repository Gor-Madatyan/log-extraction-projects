/*
 * LogPath test-log extractor for Apache ZooKeeper (zookeeper-server). Derived from the LogPath openapi-generator /
 * dependency-check harnesses (projects/openapi-generator/extractor/JsonlAppender.java).
 */
package logpath.logextract;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;

/**
 * Logback appender turning every logging event of a test JVM into one JSONL record, routed to app-logs.jsonl or
 * harness-logs.jsonl depending on the code that issued the log statement (see Recorder / OriginClassifier). Compiled
 * against Logback 1.3.15 / SLF4J 2.0.13, the versions on the test classpath of zookeeper-server: events carry an
 * {@link Instant} with the clock's full precision (microseconds on Linux), the message template and its arguments.
 * Must stay synchronous (no AsyncAppender): the emitting thread and call stack are inspected at append time.
 * ZooKeeper uses neither SLF4J markers nor key-value pairs, so neither is recorded.
 */
public class LogbackJsonlAppender extends AppenderBase<ILoggingEvent> {

   @Override
   protected void append(ILoggingEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         Instant ts = event.getInstant() != null ? event.getInstant() : Instant.ofEpochMilli(event.getTimeStamp());
         rec.recordLog(ts, event.getLevel().toString(), event.getLoggerName(), event.getFormattedMessage(),
               event.getMessage(), event.getArgumentArray(), view(event.getThrowableProxy()),
               event.getMDCPropertyMap(), event.getThreadName());
      } catch (RuntimeException e) {
         addError("logextract failed to record event", e);
      }
   }

   /** Adapts a Logback throwable proxy (common frames already computed by Logback) to the stack-trace renderer. */
   static StackTraces.View view(IThrowableProxy tp) {
      if (tp == null) {
         return null;
      }
      return new StackTraces.View() {
         @Override
         public String header() {
            return tp.getMessage() != null ? tp.getClassName() + ": " + tp.getMessage() : tp.getClassName();
         }

         @Override
         public String className() {
            return tp.getClassName();
         }

         @Override
         public String message() {
            return tp.getMessage();
         }

         @Override
         public StackTraceElement[] frames() {
            StackTraceElementProxy[] st = tp.getStackTraceElementProxyArray();
            if (st == null) {
               return new StackTraceElement[0];
            }
            StackTraceElement[] out = new StackTraceElement[st.length];
            for (int i = 0; i < st.length; i++) {
               out[i] = st[i].getStackTraceElement();
            }
            return out;
         }

         @Override
         public int commonFrames() {
            return tp.getCommonFrames();
         }

         @Override
         public StackTraces.View cause() {
            return view(tp.getCause());
         }

         @Override
         public List<StackTraces.View> suppressed() {
            List<StackTraces.View> out = new ArrayList<>();
            IThrowableProxy[] sup = tp.getSuppressed();
            if (sup != null) {
               for (IThrowableProxy s : sup) {
                  out.add(view(s));
               }
            }
            return out;
         }

         @Override
         public Object identity() {
            return tp;
         }
      };
   }
}
