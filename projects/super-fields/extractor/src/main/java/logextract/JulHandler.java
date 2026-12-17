/*
 * Test-log extractor for super-fields. Derived from the hakunapi harness (projects/hakunapi/extractor), itself derived
 * from the dm-ai / metastore2 / microcks harnesses (projects/microcks/extractor, Apache License 2.0, The Microcks
 * Authors).
 */
package logextract;

import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

/**
 * java.util.logging handler turning every JUL record of the super-fields test JVM (Commons Logging 1.2, which falls back to JUL) into one JSONL
 * record, routed to app-logs.jsonl or harness-logs.jsonl depending on the code that issued the log statement. Installed
 * on the root logger next to the JDK's ConsoleHandler by the harness logging.properties
 * (java.util.logging.config.file), which otherwise reproduces the JDK's default JUL configuration, so the levels that
 * decide what is logged stay upstream's. JUL calls the handler synchronously on the logging thread, so the caller is
 * found by walking the current stack.
 *
 * <p>message_template is the raw JUL message ({0}-style placeholders) and message_arguments its parameters; the message
 * is the text JUL's own formatters print (resource bundle and MessageFormat applied).
 */
public final class JulHandler extends Handler {

   private final Formatter formatter = new SimpleFormatter();

   public JulHandler() {
      setLevel(Level.ALL);
   }

   @Override
   public void publish(LogRecord record) {
      if (record == null || !isLoggable(record)) {
         return;
      }
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         String formatted = formatter.formatMessage(record);
         String raw = record.getMessage();
         Object[] params = record.getParameters();
         String template = raw != null ? raw : formatted;
         Object[] args = params != null && params.length > 0 ? params : null;
         rec.recordLog("jul", record.getInstant(), level(record.getLevel()), record.getLoggerName(), formatted,
               template, args, StackTraces.of(record.getThrown()), null, null);
      } catch (RuntimeException e) {
         reportError("logextract failed to record JUL record", e, 0);
      }
   }

   /** JUL levels on the standard's scale (record.md, level). */
   static String level(Level l) {
      if (l == null) {
         return "INFO";
      }
      int v = l.intValue();
      if (v >= Level.SEVERE.intValue()) {
         return "ERROR";
      }
      if (v >= Level.WARNING.intValue()) {
         return "WARN";
      }
      if (v >= Level.INFO.intValue()) {
         return "INFO";
      }
      if (v >= Level.FINE.intValue()) {
         return "DEBUG"; // CONFIG and FINE
      }
      return "TRACE";
   }

   @Override
   public void flush() {
   }

   @Override
   public void close() {
   }
}
