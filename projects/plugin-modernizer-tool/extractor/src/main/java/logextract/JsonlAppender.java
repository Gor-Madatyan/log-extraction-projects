/*
 * Test-log extractor for openapi-generator. Derived from the dependency-check / atlasmap / ai-git-bot
 * / microcks harnesses
 * (projects/microcks/extractor, Apache License 2.0, The Microcks Authors).
 */
package logextract;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.Marker;

/**
 * Logback appender turning every logging event of a test JVM into one JSONL record, routed to app-logs.jsonl or
 * harness-logs.jsonl depending on the code that issued the log statement. It runs synchronously so it can inspect
 * the call stack of the emitting thread.
 */
public class JsonlAppender extends AppenderBase<ILoggingEvent> {

   @Override
   protected void append(ILoggingEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         rec.recordLog("logback", event.getInstant(), event.getLevel().toString(), event.getLoggerName(),
               event.getFormattedMessage(), event.getMessage(), event.getArgumentArray(),
               view(event.getThrowableProxy()), event.getMDCPropertyMap(), event.getThreadName(),
               markers(event.getMarkerList()));
      } catch (RuntimeException e) {
         addError("logextract failed to record event", e);
      }
   }

   /** Marker names: each marker followed by its references. */
   private static List<String> markers(List<Marker> markers) {
      Set<String> names = new LinkedHashSet<>();
      if (markers != null) {
         for (Marker marker : markers) {
            collectMarkerNames(marker, names);
         }
      }
      return List.copyOf(names);
   }

   private static void collectMarkerNames(Marker marker, Set<String> names) {
      if (names.add(marker.getName())) {
         marker.iterator().forEachRemaining(reference -> collectMarkerNames(reference, names));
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
