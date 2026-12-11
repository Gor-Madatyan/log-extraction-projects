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

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Renders a throwable as the standard's {@code exception} object: {class, message, stack_trace, frames_omitted}. The text
 * follows Java's {@code printStackTrace()} layout (causes, suppressed exceptions, "... n more" for frames shared with
 * the enclosing trace). MAX_STACK_DEPTH limits the frames printed per throwable; the dropped frames are announced in
 * the text and summed in frames_omitted.
 */
final class StackTraces {

   /** What the renderer needs from a throwable (java.lang.Throwable or a Logback throwable proxy). */
   interface View {
      String header();

      String className();

      String message();

      StackTraceElement[] frames();

      /** Trailing frames shared with the enclosing throwable. */
      int commonFrames();

      View cause();

      List<View> suppressed();

      /** Object used to detect cycles. */
      Object identity();
   }

   private StackTraces() {
   }

   static Map<String, Object> toMap(View v, int maxDepth) {
      if (v == null) {
         return null;
      }
      StringBuilder sb = new StringBuilder(1024);
      int[] omitted = { 0 };
      render(sb, v, "", "", maxDepth, omitted, Collections.newSetFromMap(new IdentityHashMap<>()));
      if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
         sb.setLength(sb.length() - 1);
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("class", v.className());
      m.put("message", v.message());
      m.put("stack_trace", sb.toString());
      m.put("frames_omitted", omitted[0]);
      return m;
   }

   private static void render(StringBuilder sb, View v, String caption, String indent, int maxDepth, int[] omitted,
         Set<Object> seen) {
      if (!seen.add(v.identity())) {
         sb.append(indent).append(caption).append("[CIRCULAR REFERENCE: ").append(v.header()).append("]\n");
         return;
      }
      sb.append(indent).append(caption).append(v.header()).append('\n');
      StackTraceElement[] frames = v.frames();
      int common = Math.min(Math.max(v.commonFrames(), 0), frames.length);
      int own = frames.length - common;
      int shown = maxDepth > 0 ? Math.min(own, maxDepth) : own;
      for (int i = 0; i < shown; i++) {
         sb.append(indent).append("\tat ").append(frames[i]).append('\n');
      }
      int dropped = own - shown;
      if (dropped > 0) {
         omitted[0] += dropped;
         sb.append(indent).append("\t... ").append(dropped).append(" frames omitted (MAX_STACK_DEPTH)\n");
      }
      if (common > 0) {
         sb.append(indent).append("\t... ").append(common).append(" more\n");
      }
      for (View s : v.suppressed()) {
         render(sb, s, "Suppressed: ", indent + "\t", maxDepth, omitted, seen);
      }
      View cause = v.cause();
      if (cause != null) {
         render(sb, cause, "Caused by: ", indent, maxDepth, omitted, seen);
      }
   }

   /** View of a java.lang.Throwable; commonFrames is computed against the enclosing trace as printStackTrace does. */
   static View of(Throwable t) {
      return t == null ? null : of(t, null);
   }

   private static View of(Throwable t, StackTraceElement[] enclosing) {
      StackTraceElement[] frames = t.getStackTrace();
      int common = 0;
      if (enclosing != null) {
         int m = frames.length - 1;
         int n = enclosing.length - 1;
         while (m >= 0 && n >= 0 && frames[m].equals(enclosing[n])) {
            m--;
            n--;
            common++;
         }
      }
      final int commonFrames = common;
      return new View() {
         @Override
         public String header() {
            try {
               return t.toString();
            } catch (RuntimeException e) {
               return t.getClass().getName();
            }
         }

         @Override
         public String className() {
            return t.getClass().getName();
         }

         @Override
         public String message() {
            try {
               return t.getMessage();
            } catch (RuntimeException e) {
               return null;
            }
         }

         @Override
         public StackTraceElement[] frames() {
            return frames;
         }

         @Override
         public int commonFrames() {
            return commonFrames;
         }

         @Override
         public View cause() {
            Throwable c = t.getCause();
            return c != null && c != t ? of(c, frames) : null;
         }

         @Override
         public List<View> suppressed() {
            List<View> out = new ArrayList<>();
            for (Throwable s : t.getSuppressed()) {
               out.add(of(s, frames));
            }
            return out;
         }

         @Override
         public Object identity() {
            return t;
         }
      };
   }
}
