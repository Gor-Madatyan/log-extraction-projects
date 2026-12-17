/*
 * Test-log extractor for sonar-delphi. Derived from the super-fields harness (projects/super-fields/extractor), itself
 * derived from the hakunapi / dm-ai / metastore2 / microcks harnesses (projects/microcks/extractor, Apache License 2.0,
 * The Microcks Authors).
 */
package logextract;

import java.io.Serializable;
import java.time.Instant;
import java.util.Map;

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
 * Log4j 2 appender turning every logging event of the sonar-delphi test JVM (SLF4J 1.7 calls bridged by log4j-slf4j-impl, Log4j 2
 * API and Log4j 1.2 API calls) into one JSONL record, routed to app-logs.jsonl or harness-logs.jsonl depending on the code that issued the log statement. Must
 * stay synchronous (no AsyncAppender / async loggers): the emitting thread and call stack are inspected at append
 * time.
 */
@Plugin(name = "LogExtractJsonl", category = Core.CATEGORY_NAME, elementType = Appender.ELEMENT_TYPE, printObject = true)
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
         rec.recordLog("log4j2", ts, level(event.getLevel()), event.getLoggerName(), formatted,
               template, args, StackTraces.of(event.getThrown()), mdc, event.getThreadName());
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
}
