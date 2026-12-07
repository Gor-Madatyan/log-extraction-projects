/*
 * LogPath test-log extractor for Apache Hadoop (HDFS).
 */
package logpath.logextract;

import org.slf4j.helpers.FormattingTuple;

/**
 * Hands the SLF4J message template and arguments of the log call being processed to {@link Reload4jJsonlAppender}.
 * <p>
 * Hadoop logs through SLF4J 1.7 into reload4j. The SLF4J binding (slf4j-reload4j's Reload4jLoggerAdapter) renders the
 * message with {@code MessageFormatter} before calling log4j, so the log4j event only carries the rendered text.
 * {@link TemplateAgent} makes {@code MessageFormatter.arrayFormat(String, Object[], Throwable)}, which every SLF4J
 * formatting call ends in, call {@link #formatted} with its result. The appender then takes the template if the
 * event's message is the very String instance that call returned (identity, not equality), so a template is never
 * attached to another statement's event. The binding itself stays unchanged (Hadoop checks its class, see
 * GenericsUtil.isLog4jLogger).
 */
public final class TemplateCapture {

   /** Template, arguments (throwable candidate already removed) and the rendered message of one formatting call. */
   record Pending(String message, String template, Object[] args) {
   }

   private static final ThreadLocal<Pending> LAST = new ThreadLocal<>();
   /** Set by the agent: false when the JVM runs without it (templates are then unavailable). */
   static volatile boolean agentActive;

   private TemplateCapture() {
   }

   /** Called by the instrumented MessageFormatter.arrayFormat just before it returns. Must never throw. */
   public static void formatted(Object tuple, String pattern, Object[] args) {
      try {
         if (tuple instanceof FormattingTuple ft && pattern != null) {
            LAST.set(new Pending(ft.getMessage(), pattern, args));
         }
      } catch (Throwable ignored) {
         // never break the caller's logging
      }
   }

   /**
    * The pending template if {@code message} is the string the last formatting call on this thread returned, else
    * null. Clears the pending entry either way.
    */
   static Pending take(Object message) {
      Pending p = LAST.get();
      if (p == null) {
         return null;
      }
      LAST.remove();
      return p.message() == message ? p : null;
   }
}
