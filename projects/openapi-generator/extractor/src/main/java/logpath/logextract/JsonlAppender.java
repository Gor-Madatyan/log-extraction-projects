/*
 * LogPath test-log extractor for openapi-generator. Derived from the LogPath dependency-check / atlasmap / ai-git-bot
 * / microcks harnesses
 * (microcks-test-extraction/log-extraction/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.Marker;

/**
 * Logback appender turning every logging event of a test JVM into one JSONL record, routed to app-logs.jsonl or
 * harness-logs.jsonl depending on the code that issued the log statement (see Recorder / OriginClassifier). Compiled
 * against Logback 1.2.13 / SLF4J 1.7.36, the versions on the test classpath of modules/openapi-generator: events carry
 * a millisecond timestamp and at most one marker. Must stay synchronous (no AsyncAppender): the emitting thread and
 * call stack are inspected at append time.
 */
public class JsonlAppender extends AppenderBase<ILoggingEvent> {

   @Override
   protected void append(ILoggingEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         rec.recordLog(Instant.ofEpochMilli(event.getTimeStamp()), event.getLevel().toString(), event.getLoggerName(),
               event.getFormattedMessage(), event.getMessage(), event.getArgumentArray(),
               view(event.getThrowableProxy()), event.getMDCPropertyMap(), event.getThreadName(),
               markers(event.getMarker()));
      } catch (RuntimeException e) {
         addError("logextract failed to record event", e);
      }
   }

   /** Marker names: each marker followed by its references. */
   private static List<String> markers(Marker m) {
      if (m == null) {
         return null;
      }
      List<String> out = new ArrayList<>();
      out.add(m.getName());
      for (java.util.Iterator<Marker> it = m.iterator(); it.hasNext();) {
         out.add(it.next().getName());
      }
      return out;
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
