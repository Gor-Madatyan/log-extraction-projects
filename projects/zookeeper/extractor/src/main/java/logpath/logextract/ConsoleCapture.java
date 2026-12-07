/*
 * LogPath test-log extractor for Apache ZooKeeper (zookeeper-server). Derived from the LogPath dependency-check / atlasmap /
 * ai-git-bot / microcks harnesses (projects/microcks/extractor, Apache License 2.0, The Microcks Authors).
 */
package logpath.logextract;

import logpath.logextract.OriginClassifier.Origin;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

/**
 * Tees System.out / System.err: everything still reaches the original stream (Surefire), and each complete line is
 * also recorded as a stdout / stderr record attributed to the class that printed it. Output produced by
 * Logback console appenders is ignored (it is already captured as a log record).
 */
final class ConsoleCapture extends OutputStream {

   static final ThreadLocal<Boolean> IN_RECORDER = new ThreadLocal<>();
   private static volatile boolean installed;

   private final PrintStream original;
   private final boolean stderr;
   private final ThreadLocal<ByteArrayOutputStream> buffer = ThreadLocal.withInitial(ByteArrayOutputStream::new);

   private ConsoleCapture(PrintStream original, boolean stderr) {
      this.original = original;
      this.stderr = stderr;
   }

   static synchronized void install() {
      if (installed) {
         return;
      }
      installed = true;
      System.setOut(new PrintStream(new ConsoleCapture(System.out, false), true, StandardCharsets.UTF_8));
      System.setErr(new PrintStream(new ConsoleCapture(System.err, true), true, StandardCharsets.UTF_8));
   }

   @Override
   public void write(int b) {
      original.write(b);
      if (b == '\n') {
         flushLine();
      } else {
         buffer.get().write(b);
      }
   }

   @Override
   public void write(byte[] b, int off, int len) {
      original.write(b, off, len);
      int start = off;
      for (int i = off; i < off + len; i++) {
         if (b[i] == '\n') {
            buffer.get().write(b, start, i - start);
            flushLine();
            start = i + 1;
         }
      }
      if (start < off + len) {
         buffer.get().write(b, start, off + len - start);
      }
   }

   @Override
   public void flush() {
      original.flush();
   }

   private void flushLine() {
      ByteArrayOutputStream buf = buffer.get();
      String line = buf.toString(StandardCharsets.UTF_8);
      buf.reset();
      if (line.endsWith("\r")) {
         line = line.substring(0, line.length() - 1);
      }
      if (IN_RECORDER.get() != null || line.isEmpty()) {
         return;
      }
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      IN_RECORDER.set(Boolean.TRUE);
      try {
         Recorder.Caller caller = Recorder.findConsoleCaller();
         if (caller.fromLoggingFramework()) {
            return;
         }
         // A console line has no level and no logger (LogPath standard 4.3). A line printed entirely from JDK code
         // (uncaught exception handler, JVM agent warning) is "platform" and goes to harness-logs.jsonl.
         Origin origin = caller.frame() != null ? rec.originOf(caller, null)
               : new Origin(OriginClassifier.JDK, null, null, "code_source");
         Map<String, Object> r = rec.newRecord(stderr ? "stderr" : "stdout", Instant.now(), null, null, line,
               Thread.currentThread(), origin);
         r.put("caller", Recorder.caller(caller.frame()));
         // Identifiers from the line and the thread name (the MDC is not read here: touching SLF4J from inside a
         // console write could initialise Logback re-entrantly).
         @SuppressWarnings("unchecked")
         Map<String, Object> ext = (Map<String, Object>) r.get("ext");
         ext.put("zk_ids", ZkIds.extract(ZkIds.texts(line, null), null, Thread.currentThread().getName()));
         rec.write(r);
      } catch (RuntimeException ignored) {
         // Never break the console.
      } finally {
         IN_RECORDER.remove();
      }
   }
}
