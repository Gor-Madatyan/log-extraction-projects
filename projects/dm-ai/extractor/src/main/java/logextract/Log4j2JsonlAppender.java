/*
 * LogPath test-log extractor for dm.ai (dmtools-core). Derived from the LogPath atlasmap harness.
 */
package logpath.logextract;

import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Core;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.config.plugins.Plugin;
import org.apache.logging.log4j.core.config.plugins.PluginAttribute;
import org.apache.logging.log4j.core.config.plugins.PluginFactory;
import org.apache.logging.log4j.message.Message;

/**
 * Log4j 2 appender turning every logging event of the dmtools-core test JVM (Log4j 2 API calls and SLF4J calls bridged
 * by log4j-slf4j2-impl) into one JSONL record, routed to app-logs.jsonl or harness-logs.jsonl depending on the code that issued the log statement. Must
 * stay synchronous (no AsyncAppender / async loggers): the emitting thread and call stack are inspected at append
 * time.
 */
@Plugin(name = "LogPathJsonl", category = Core.CATEGORY_NAME, elementType = Appender.ELEMENT_TYPE, printObject = true)
public final class Log4j2JsonlAppender extends AbstractAppender {

   private Log4j2JsonlAppender(String name, Filter filter, Layout<? extends Serializable> layout) {
      super(name, filter, layout, true, Property.EMPTY_ARRAY);
   }

   @PluginFactory
   public static Log4j2JsonlAppender createAppender(@PluginAttribute("name") String name) {
      return new Log4j2JsonlAppender(name != null ? name : "JSONL", null, null);
   }

   @Override
   public void append(LogEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         Message msg = event.getMessage();
         String formatted = msg != null ? msg.getFormattedMessage() : "";
         String template = msg != null ? msg.getFormat() : null;
         Object[] args = msg != null ? msg.getParameters() : null;
         if (template == null) {
            template = formatted;
         }
         if (!template.contains("{}") && !template.contains("%") && args != null && args.length > 0
               && template.equals(formatted)) {
            // e.g. ObjectMessage: format is the rendered object, its "parameter" is the object itself.
            args = null;
         }
         org.apache.logging.log4j.core.time.Instant i = event.getInstant();
         Instant ts = Instant.ofEpochSecond(i.getEpochSecond(), i.getNanoOfSecond());
         Map<String, String> mdc = event.getContextData() != null ? event.getContextData().toMap() : null;
         rec.recordLog(ts, level(event.getLevel()), event.getLoggerName(), formatted,
               template, args, StackTraces.of(event.getThrown()), mdc, event.getThreadName(), markers(event));
      } catch (RuntimeException e) {
         error("logextract failed to record event", event, e);
      }
   }

   private static String level(org.apache.logging.log4j.Level l) {
      if (l == null) {
         return "INFO";
      }
      switch (l.getStandardLevel()) {
         case FATAL:
            return "FATAL";
         case ERROR:
            return "ERROR";
         case WARN:
            return "WARN";
         case INFO:
            return "INFO";
         case DEBUG:
            return "DEBUG";
         default:
            return "TRACE";
      }
   }

   private static List<String> markers(LogEvent event) {
      Marker m = event.getMarker();
      if (m == null) {
         return null;
      }
      List<String> out = new ArrayList<>();
      out.add(m.getName());
      return out;
   }
}
