/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.microcks.logextract;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;
import io.github.microcks.logextract.OriginClassifier.Origin;
import org.slf4j.Marker;
import org.slf4j.event.KeyValuePair;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Logback appender turning every logging event into one JSONL record, routed to app-logs.jsonl or harness-logs.jsonl
 * depending on the code that issued the log statement. Must stay synchronous (no AsyncAppender): the emitting thread
 * and call stack are inspected at append time.
 */
public class JsonlAppender extends AppenderBase<ILoggingEvent> {

   @Override
   protected void append(ILoggingEvent event) {
      Recorder rec = Recorder.get();
      if (rec == null) {
         return;
      }
      try {
         Recorder.Caller caller = Recorder.findLogCaller();
         Origin origin = rec.originOf(caller, event.getLoggerName());
         Thread thread = Thread.currentThread();
         Map<String, Object> r = rec.newRecord("log", event.getInstant(), event.getLevel().toString(),
               event.getLoggerName(), event.getFormattedMessage(), thread, origin);
         if (!thread.getName().equals(event.getThreadName())) {
            ((Map<String, Object>) r.get("thread")).put("name", event.getThreadName());
            ((Map<String, Object>) r.get("thread")).put("id", null);
         }
         r.put("message_template", event.getMessage());
         Object[] args = event.getArgumentArray();
         if (args != null && args.length > 0) {
            List<String> a = new ArrayList<>(args.length);
            for (Object o : args) {
               a.add(safeToString(o));
            }
            r.put("arguments", a);
         }
         r.put("throwable", throwable(event.getThrowableProxy(), rec.maxStackDepth, 0));
         r.put("source", Recorder.source(caller.frame()));

         Map<String, String> mdc = event.getMDCPropertyMap();
         if (mdc != null && !mdc.isEmpty()) {
            r.put("mdc", new LinkedHashMap<>(mdc));
            String traceId = first(mdc, "traceId", "trace_id");
            String spanId = first(mdc, "spanId", "span_id");
            if (traceId != null || spanId != null) {
               Map<String, Object> t = new LinkedHashMap<>();
               t.put("trace_id", traceId);
               t.put("span_id", spanId);
               r.put("trace", t);
            }
         }
         List<KeyValuePair> kvs = event.getKeyValuePairs();
         if (kvs != null && !kvs.isEmpty()) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (KeyValuePair kv : kvs) {
               m.put(kv.key, safeToString(kv.value));
            }
            r.put("key_values", m);
         }
         List<Marker> markers = event.getMarkerList();
         if (markers != null && !markers.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Marker mk : markers) {
               names.add(mk.getName());
            }
            r.put("markers", names);
         }
         rec.write(r);
      } catch (RuntimeException e) {
         addError("logextract failed to record event", e);
      }
   }

   private static String first(Map<String, String> m, String k1, String k2) {
      String v = m.get(k1);
      return v != null ? v : m.get(k2);
   }

   private static String safeToString(Object o) {
      if (o == null) {
         return null;
      }
      try {
         return String.valueOf(o);
      } catch (RuntimeException e) {
         return o.getClass().getName() + "@<toString failed>";
      }
   }

   static Map<String, Object> throwable(IThrowableProxy tp, int maxDepth, int depth) {
      if (tp == null || depth > 8) {
         return null;
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("class", tp.getClassName());
      m.put("message", tp.getMessage());
      StackTraceElementProxy[] st = tp.getStackTraceElementProxyArray();
      int total = st != null ? st.length : 0;
      int n = Math.min(total, maxDepth);
      List<String> frames = new ArrayList<>(n);
      for (int i = 0; i < n; i++) {
         frames.add(st[i].getStackTraceElement().toString());
      }
      m.put("stack", frames);
      m.put("frames_omitted", total - n);
      m.put("cause", throwable(tp.getCause(), maxDepth, depth + 1));
      return m;
   }
}
