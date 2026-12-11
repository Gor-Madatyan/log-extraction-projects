package logextract.capture;

import java.util.Collection;
import java.util.Map;

/**
 * Minimal JSON serializer for maps, lists, strings, numbers, booleans and null. Kept dependency-free so the
 * capture layer adds nothing to the classpath of the code under test.
 */
public final class Json {

    private Json() {
    }

    static String write(Object value) {
        StringBuilder sb = new StringBuilder(512);
        write(sb, value);
        return sb.toString();
    }

    /** Pretty-printed, two-space indent, for small documents such as run.json. */
    public static String pretty(Object value) {
        StringBuilder sb = new StringBuilder(2048);
        pretty(sb, value, "");
        return sb.append('\n').toString();
    }

    private static void pretty(StringBuilder sb, Object value, String indent) {
        String inner = indent + "  ";
        if (value instanceof Map && !((Map<?, ?>) value).isEmpty()) {
            sb.append("{\n");
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    sb.append(",\n");
                }
                first = false;
                sb.append(inner);
                string(sb, String.valueOf(entry.getKey()));
                sb.append(": ");
                pretty(sb, entry.getValue(), inner);
            }
            sb.append('\n').append(indent).append('}');
        } else if (value instanceof Collection && !((Collection<?>) value).isEmpty()) {
            sb.append("[\n");
            boolean first = true;
            for (Object item : (Collection<?>) value) {
                if (!first) {
                    sb.append(",\n");
                }
                first = false;
                sb.append(inner);
                pretty(sb, item, inner);
            }
            sb.append('\n').append(indent).append(']');
        } else {
            write(sb, value);
        }
    }

    private static void write(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            string(sb, (String) value);
        } else if (value instanceof Number || value instanceof Boolean) {
            sb.append(value);
        } else if (value instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                string(sb, String.valueOf(entry.getKey()));
                sb.append(':');
                write(sb, entry.getValue());
            }
            sb.append('}');
        } else if (value instanceof Collection) {
            sb.append('[');
            boolean first = true;
            for (Object item : (Collection<?>) value) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                write(sb, item);
            }
            sb.append(']');
        } else {
            string(sb, String.valueOf(value));
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20 || c == ' ' || c == ' ') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

}
