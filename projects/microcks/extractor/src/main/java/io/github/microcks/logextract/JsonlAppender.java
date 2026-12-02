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
   @SuppressWarnings("unchecked")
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
         String template = event.getMessage();
         r.put("message_template", template);
         if (template != null) {
            Object[] args = event.getArgumentArray();
            List<String> a = new ArrayList<>(args != null ? args.length : 0);
            if (args != null) {
               for (Object o : args) {
                  a.add(safeToString(o));
               }
            }
            r.put("message_arguments", a);
         }
         r.put("exception", StackTraces.toMap(view(event.getThrowableProxy()), rec.maxStackDepth));

         Map<String, String> mdc = event.getMDCPropertyMap();
         Map<String, Object> ext = (Map<String, Object>) r.get("ext");
         if (mdc != null && !mdc.isEmpty()) {
            r.put("context", new LinkedHashMap<String, Object>(mdc));
            String traceId = first(mdc, "traceId", "trace_id");
            String spanId = first(mdc, "spanId", "span_id");
            if (traceId != null || spanId != null) {
               Map<String, Object> t = new LinkedHashMap<>();
               t.put("trace_id", traceId);
               t.put("span_id", spanId);
               ext.put("trace", t);
            }
         }
         r.put("caller", Recorder.caller(caller.frame()));
         List<KeyValuePair> kvs = event.getKeyValuePairs();
         if (kvs != null && !kvs.isEmpty()) {
            Map<String, Object> m = (Map<String, Object>) ext.get("key_values");
            for (KeyValuePair kv : kvs) {
               m.put(kv.key, safeToString(kv.value));
            }
         }
         List<Marker> markers = event.getMarkerList();
         if (markers != null && !markers.isEmpty()) {
            List<String> names = (List<String>) ext.get("markers");
            for (Marker mk : markers) {
               names.add(mk.getName());
            }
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
