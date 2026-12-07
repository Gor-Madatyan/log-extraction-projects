/*
 * LogPath test-log extractor for Apache Hadoop (HDFS).
 */
package logpath.logextract;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.log4j.AppenderSkeleton;
import org.apache.log4j.Level;
import org.apache.log4j.spi.LoggingEvent;
import org.apache.log4j.spi.ThrowableInformation;

/**
 * reload4j (log4j 1.2 API) appender turning every logging event into one JSONL record, routed to app-logs.jsonl or
 * harness-logs.jsonl depending on the code that issued the log statement. Configured in log4j-extract.properties on the
 * root logger and on Hadoop's non-additive audit / metrics loggers. log4j 1.x calls appenders synchronously on the
 * logging thread, which the caller resolution (stack walk) and the template hand-over ({@link TemplateCapture}) need.
 */
public final class Reload4jJsonlAppender extends AppenderSkeleton {

   @Override
   protected void append(LoggingEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         Object msg = event.getMessage();
         String rendered = event.getRenderedMessage();
         TemplateCapture.Pending p = TemplateCapture.take(msg);
         String template;
         Object[] args;
         if (p != null) {
            template = p.template();
            args = p.args();
         } else {
            // A ready-made string (SLF4J call without arguments, commons-logging, log4j API, string concatenation):
            // the template is that string (LogPath standard 4.3).
            template = rendered;
            args = null;
         }
         ThrowableInformation ti = event.getThrowableInformation();
         Throwable thrown = ti != null ? ti.getThrowable() : null;
         rec.recordLog(Instant.ofEpochMilli(event.getTimeStamp()), level(event.getLevel()), event.getLoggerName(),
               rendered, template, args, StackTraces.of(thrown), mdc(event), event.getThreadName());
      } catch (RuntimeException e) {
         errorHandler.error("logextract failed to record event: " + e);
      }
   }

   @SuppressWarnings("unchecked")
   private static Map<String, String> mdc(LoggingEvent event) {
      Map<?, ?> props = event.getProperties();
      if (props == null || props.isEmpty()) {
         return null;
      }
      Map<String, String> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : props.entrySet()) {
         out.put(String.valueOf(e.getKey()), Recorder.safeToString(e.getValue()));
      }
      return out;
   }

   private static String level(Level l) {
      if (l == null) {
         return "INFO";
      }
      int v = l.toInt();
      if (v >= Level.FATAL_INT) {
         return "FATAL";
      }
      if (v >= Level.ERROR_INT) {
         return "ERROR";
      }
      if (v >= Level.WARN_INT) {
         return "WARN";
      }
      if (v >= Level.INFO_INT) {
         return "INFO";
      }
      if (v >= Level.DEBUG_INT) {
         return "DEBUG";
      }
      return "TRACE";
   }

   @Override
   public boolean requiresLayout() {
      return false;
   }

   @Override
   public void close() {
      closed = true;
   }
}
