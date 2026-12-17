/*
 * Test-log extractor for plugin-modernizer-tool, adapted from the super-fields and
 * openapi-generator harnesses in this repository (original Microcks authors, Apache License 2.0).
 */
package logextract;

import java.util.List;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

/**
 * Routes each JUL event to the stream of its emitting class. Installed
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
               template, args, StackTraces.of(record.getThrown()), null, null, List.of());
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
