/*
 * Test-log extractor for sonar-delphi. Derived from the super-fields harness (projects/super-fields/extractor), itself
 * derived from the hakunapi / dm-ai / metastore2 / microcks harnesses (projects/microcks/extractor, Apache License 2.0,
 * The Microcks Authors).
 */
package logextract;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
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
      } else if (v instanceof String) {
         quote(sb, (String) v);
      } else if (v instanceof Double) {
         Double d = (Double) v;
         sb.append(d.isNaN() || d.isInfinite() ? "null" : d.toString());
      } else if (v instanceof Number || v instanceof Boolean) {
         sb.append(v);
      } else if (v instanceof Map<?, ?>) {
         Map<?, ?> m = (Map<?, ?>) v;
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
      } else if (v instanceof Collection<?>) {
         Collection<?> c = (Collection<?>) v;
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
            case '"':
               sb.append("\\\"");
               break;
            case '\\':
               sb.append("\\\\");
               break;
            case '\n':
               sb.append("\\n");
               break;
            case '\r':
               sb.append("\\r");
               break;
            case '\t':
               sb.append("\\t");
               break;
            case '\b':
               sb.append("\\b");
               break;
            case '\f':
               sb.append("\\f");
               break;
            default: {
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

   // ------------------------------------------------------------------ pretty printing (run.json)

   static String toPrettyJson(Object value) {
      StringBuilder sb = new StringBuilder(4096);
      pretty(sb, value, "");
      return sb.append('\n').toString();
   }

   private static void pretty(StringBuilder sb, Object v, String indent) {
      String inner = indent + "  ";
      if (v instanceof Map<?, ?> && !((Map<?, ?>) v).isEmpty()) {
         Map<?, ?> m = (Map<?, ?>) v;
         sb.append("{\n");
         boolean first = true;
         for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!first) {
               sb.append(",\n");
            }
            first = false;
            sb.append(inner);
            quote(sb, String.valueOf(e.getKey()));
            sb.append(": ");
            pretty(sb, e.getValue(), inner);
         }
         sb.append('\n').append(indent).append('}');
      } else if (v instanceof Collection<?> && !((Collection<?>) v).isEmpty()) {
         Collection<?> c = (Collection<?>) v;
         sb.append("[\n");
         boolean first = true;
         for (Object o : c) {
            if (!first) {
               sb.append(",\n");
            }
            first = false;
            sb.append(inner);
            pretty(sb, o, inner);
         }
         sb.append('\n').append(indent).append(']');
      } else {
         write(sb, v);
      }
   }

   // ------------------------------------------------------------------ parsing (run.json aggregation)

   /** Parses one JSON value: objects become LinkedHashMap, arrays ArrayList, numbers Long or Double. */
   static Object parse(String text) {
      Parser p = new Parser(text);
      Object v = p.value();
      p.ws();
      if (p.i != text.length()) {
         throw new IllegalArgumentException("trailing data at " + p.i);
      }
      return v;
   }

   private static final class Parser {
      final String s;
      int i;

      Parser(String s) {
         this.s = s;
      }

      void ws() {
         while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
         }
      }

      Object value() {
         ws();
         if (i >= s.length()) {
            throw new IllegalArgumentException("unexpected end");
         }
         char c = s.charAt(i);
         switch (c) {
            case '{': {
               i++;
               Map<String, Object> m = new LinkedHashMap<>();
               ws();
               if (s.charAt(i) == '}') {
                  i++;
                  return m;
               }
               while (true) {
                  ws();
                  String k = string();
                  ws();
                  expect(':');
                  m.put(k, value());
                  ws();
                  if (s.charAt(i) == ',') {
                     i++;
                  } else {
                     expect('}');
                     return m;
                  }
               }
            }
            case '[': {
               i++;
               List<Object> l = new ArrayList<>();
               ws();
               if (s.charAt(i) == ']') {
                  i++;
                  return l;
               }
               while (true) {
                  l.add(value());
                  ws();
                  if (s.charAt(i) == ',') {
                     i++;
                  } else {
                     expect(']');
                     return l;
                  }
               }
            }
            case '"': {
               return string();
            }
            case 't': {
               literal("true");
               return Boolean.TRUE;
            }
            case 'f': {
               literal("false");
               return Boolean.FALSE;
            }
            case 'n': {
               literal("null");
               return null;
            }
            default: {
               return number();
            }
         }
      }

      void expect(char c) {
         if (i >= s.length() || s.charAt(i) != c) {
            throw new IllegalArgumentException("expected '" + c + "' at " + i);
         }
         i++;
      }

      void literal(String lit) {
         if (!s.startsWith(lit, i)) {
            throw new IllegalArgumentException("expected " + lit + " at " + i);
         }
         i += lit.length();
      }

      Object number() {
         int start = i;
         while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
            i++;
         }
         String n = s.substring(start, i);
         if (n.isEmpty()) {
            throw new IllegalArgumentException("unexpected character at " + start);
         }
         if (n.indexOf('.') < 0 && n.indexOf('e') < 0 && n.indexOf('E') < 0) {
            return Long.parseLong(n);
         }
         return Double.parseDouble(n);
      }

      String string() {
         expect('"');
         StringBuilder sb = new StringBuilder();
         while (true) {
            char c = s.charAt(i++);
            if (c == '"') {
               return sb.toString();
            }
            if (c != '\\') {
               sb.append(c);
               continue;
            }
            char e = s.charAt(i++);
            switch (e) {
               case 'n':
                  sb.append('\n');
                  break;
               case 'r':
                  sb.append('\r');
                  break;
               case 't':
                  sb.append('\t');
                  break;
               case 'b':
                  sb.append('\b');
                  break;
               case 'f':
                  sb.append('\f');
                  break;
               case 'u': {
                  sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                  i += 4;
                  break;
               }
               default:
                  sb.append(e);
                  break;
            }
         }
      }
   }
}
