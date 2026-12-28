package br.vitor.nasuna.fila;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parser e serializador JSON mínimo, sem dependências Android/JVM externas. */
public final class Json {
    private Json() {}

    public static Object parse(String text) {
        if (text == null) throw new IllegalArgumentException("JSON nulo");
        Parser p = new Parser(text);
        Object value = p.value();
        p.ws();
        if (p.pos != text.length()) throw new IllegalArgumentException("JSON com lixo no final");
        return value;
    }

    public static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    public static Map<String, Object> map(Object... pairs) {
        if (pairs.length % 2 != 0) throw new IllegalArgumentException("pares ímpares");
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return m;
    }

    public static List<Object> list(Object... values) {
        List<Object> l = new ArrayList<>();
        for (Object v : values) l.add(v);
        return l;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    public static Map<String, Object> asMap(Map<String, Object> o, String key) {
        return asMap(o == null ? null : o.get(key));
    }

    public static List<?> asList(Object o) {
        return o instanceof List ? (List<?>) o : new ArrayList<>();
    }

    public static List<?> asList(Map<String, Object> o, String key) {
        return asList(o == null ? null : o.get(key));
    }

    public static String asString(Object o, String def) {
        return o instanceof String ? (String) o : (o == null ? def : String.valueOf(o));
    }

    public static String asString(Map<String, Object> o, String key, String def) {
        return asString(o == null ? null : o.get(key), def);
    }

    public static long asLong(Object o, long def) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) try { return Long.parseLong(((String) o).trim()); } catch (Exception ignored) {}
        return def;
    }

    public static long asLong(Map<String, Object> o, String key, long def) {
        return asLong(o == null ? null : o.get(key), def);
    }

    public static int asInt(Object o, int def) {
        long l = asLong(o, Long.MIN_VALUE);
        return l == Long.MIN_VALUE ? def : (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, l));
    }

    public static int asInt(Map<String, Object> o, String key, int def) {
        return asInt(o == null ? null : o.get(key), def);
    }

    public static double asDouble(Object o, double def) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) try { return Double.parseDouble(((String) o).trim()); } catch (Exception ignored) {}
        return def;
    }

    public static double asDouble(Map<String, Object> o, String key, double def) {
        return asDouble(o == null ? null : o.get(key), def);
    }

    public static boolean asBoolean(Object o, boolean def) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof String) {
            String s = ((String) o).trim().toLowerCase(java.util.Locale.ROOT);
            if (s.equals("true")) return true;
            if (s.equals("false")) return false;
        }
        return def;
    }

    public static boolean asBoolean(Map<String, Object> o, String key, boolean def) {
        return asBoolean(o == null ? null : o.get(key), def);
    }

    private static void write(StringBuilder out, Object v) {
        if (v == null) out.append("null");
        else if (v instanceof String) quote(out, (String) v);
        else if (v instanceof Boolean) out.append(v.toString());
        else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) out.append("null");
            else if (v instanceof Double || v instanceof Float) out.append(v.toString());
            else out.append(v.toString());
        } else if (v instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) out.append(',');
                first = false;
                quote(out, String.valueOf(e.getKey()));
                out.append(':');
                write(out, e.getValue());
            }
            out.append('}');
        } else if (v instanceof Iterable) {
            out.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) v) {
                if (!first) out.append(',');
                first = false;
                write(out, item);
            }
            out.append(']');
        } else if (v.getClass().isArray()) {
            out.append('[');
            int n = java.lang.reflect.Array.getLength(v);
            for (int i = 0; i < n; i++) {
                if (i > 0) out.append(',');
                write(out, java.lang.reflect.Array.get(v, i));
            }
            out.append(']');
        } else quote(out, String.valueOf(v));
    }

    private static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }

    private static final class Parser {
        final String s;
        int pos;
        Parser(String s) { this.s = s; }
        void ws() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++;
                else break;
            }
        }
        Object value() {
            ws();
            if (pos >= s.length()) throw new IllegalArgumentException("JSON vazio");
            char c = s.charAt(pos);
            switch (c) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': literal("true"); return Boolean.TRUE;
                case 'f': literal("false"); return Boolean.FALSE;
                case 'n': literal("null"); return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) return number();
                    throw new IllegalArgumentException("JSON inválido na posição " + pos);
            }
        }
        void literal(String lit) {
            if (!s.startsWith(lit, pos)) throw new IllegalArgumentException("JSON inválido na posição " + pos);
            pos += lit.length();
        }
        Map<String, Object> object() {
            pos++;
            Map<String, Object> m = new LinkedHashMap<>();
            ws();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return m; }
            while (true) {
                ws();
                if (pos >= s.length() || s.charAt(pos) != '"') throw new IllegalArgumentException("Chave JSON inválida");
                String key = string();
                ws();
                if (pos >= s.length() || s.charAt(pos) != ':') throw new IllegalArgumentException("Falta ':'");
                pos++;
                m.put(key, value());
                ws();
                if (pos >= s.length()) throw new IllegalArgumentException("Objeto JSON não fechado");
                char c = s.charAt(pos++);
                if (c == '}') return m;
                if (c != ',') throw new IllegalArgumentException("JSON inválido");
            }
        }
        List<Object> array() {
            pos++;
            List<Object> l = new ArrayList<>();
            ws();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return l; }
            while (true) {
                l.add(value());
                ws();
                if (pos >= s.length()) throw new IllegalArgumentException("Lista JSON não fechada");
                char c = s.charAt(pos++);
                if (c == ']') return l;
                if (c != ',') throw new IllegalArgumentException("JSON inválido");
            }
        }
        String string() {
            pos++;
            StringBuilder b = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return b.toString();
                if (c == '\\') {
                    if (pos >= s.length()) throw new IllegalArgumentException("Escape incompleto");
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': b.append('"'); break;
                        case '\\': b.append('\\'); break;
                        case '/': b.append('/'); break;
                        case 'b': b.append('\b'); break;
                        case 'f': b.append('\f'); break;
                        case 'n': b.append('\n'); break;
                        case 'r': b.append('\r'); break;
                        case 't': b.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw new IllegalArgumentException("\\u incompleto");
                            try {
                                b.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            } catch (NumberFormatException ex) {
                                throw new IllegalArgumentException("\\u inválido");
                            }
                            pos += 4;
                            break;
                        default: throw new IllegalArgumentException("Escape inválido");
                    }
                } else if (c < 0x20) {
                    throw new IllegalArgumentException("Controle em string JSON");
                } else b.append(c);
            }
            throw new IllegalArgumentException("String JSON não fechada");
        }
        Object number() {
            int start = pos;
            if (s.charAt(pos) == '-') pos++;
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            boolean fp = false;
            if (pos < s.length() && s.charAt(pos) == '.') {
                fp = true; pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                fp = true; pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            String num = s.substring(start, pos);
            try {
                return fp ? (Object) Double.valueOf(num) : (Object) Long.valueOf(num);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Número JSON inválido: " + num);
            }
        }
    }
}
