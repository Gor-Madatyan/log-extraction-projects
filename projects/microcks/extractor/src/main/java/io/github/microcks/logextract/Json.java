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

import java.util.Collection;
import java.util.Map;

/**
 * Minimal dependency-free JSON serializer (Map / Collection / String / Number / Boolean / null). Kept local so the
 * extractor never conflicts with the Jackson version of the module under test.
 */
final class Json {

   private Json() {
   }

   static String toJson(Object value) {
      StringBuilder sb = new StringBuilder(512);
      write(sb, value);
      return sb.toString();
   }

   static void write(StringBuilder sb, Object v) {
      if (v == null) {
         sb.append("null");
      } else if (v instanceof String s) {
         quote(sb, s);
      } else if (v instanceof Double d) {
         sb.append(d.isNaN() || d.isInfinite() ? "null" : d.toString());
      } else if (v instanceof Number || v instanceof Boolean) {
         sb.append(v);
      } else if (v instanceof Map<?, ?> m) {
         sb.append('{');
         boolean first = true;
         for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!first) {
               sb.append(',');
            }
            first = false;
            quote(sb, String.valueOf(e.getKey()));
            sb.append(':');
            write(sb, e.getValue());
         }
         sb.append('}');
      } else if (v instanceof Collection<?> c) {
         sb.append('[');
         boolean first = true;
         for (Object o : c) {
            if (!first) {
               sb.append(',');
            }
            first = false;
            write(sb, o);
         }
         sb.append(']');
      } else {
         quote(sb, String.valueOf(v));
      }
   }

   static void quote(StringBuilder sb, String s) {
      sb.append('"');
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         switch (c) {
            case '"' -> sb.append("\\\"");
            case '\\' -> sb.append("\\\\");
            case '\n' -> sb.append("\\n");
            case '\r' -> sb.append("\\r");
            case '\t' -> sb.append("\\t");
            case '\b' -> sb.append("\\b");
            case '\f' -> sb.append("\\f");
            default -> {
               if (c < 0x20 || c == ' ' || c == ' ') {
                  sb.append(String.format("\\u%04x", (int) c));
               } else {
                  sb.append(c);
               }
            }
         }
      }
      sb.append('"');
   }
}
