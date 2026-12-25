// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small SNBT reader and writer for the item components the binding edits. Values: {@code Map}
 * (compound), {@code List}, {@code String}, boxed numbers ({@code Byte}, {@code Short}, {@code
 * Integer}, {@code Long}, {@code Float}, {@code Double}) and {@code byte[]}, {@code int[]}, {@code
 * long[]} for typed arrays. Components the binding does not edit are never parsed: they travel as
 * opaque strings (ADR-020).
 */
final class Snbt {

    private final String text;
    private int pos;

    private Snbt(String text) {
        this.text = text;
    }

    static Object parse(String text) {
        Snbt reader = new Snbt(text);
        Object value = reader.value();
        reader.skip();
        if (reader.pos != text.length()) {
            throw new IllegalArgumentException(
                    "Trailing data in SNBT at " + reader.pos + ": " + text);
        }
        return value;
    }

    private void skip() {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
    }

    private Object value() {
        skip();
        if (pos >= text.length()) {
            throw new IllegalArgumentException("Unexpected end of SNBT: " + text);
        }
        char c = text.charAt(pos);
        if (c == '{') {
            return compound();
        }
        if (c == '[') {
            return list();
        }
        if (c == '"' || c == '\'') {
            return quoted();
        }
        return bare();
    }

    private Map<String, Object> compound() {
        Map<String, Object> map = new LinkedHashMap<>();
        pos++;
        skip();
        if (text.charAt(pos) == '}') {
            pos++;
            return map;
        }
        while (true) {
            skip();
            String key = text.charAt(pos) == '"' || text.charAt(pos) == '\'' ? quoted() : word();
            skip();
            expect(':');
            map.put(key, value());
            skip();
            if (text.charAt(pos) == ',') {
                pos++;
            } else {
                expect('}');
                return map;
            }
        }
    }

    /** A list, or a typed array ({@code [B;}, {@code [I;}, {@code [L;}) as a primitive array. */
    private Object list() {
        List<Object> list = new ArrayList<>();
        pos++;
        skip();
        char array = 0;
        if (pos + 1 < text.length()
                && text.charAt(pos + 1) == ';'
                && "BIL".indexOf(text.charAt(pos)) >= 0) {
            array = text.charAt(pos);
            pos += 2;
            skip();
        }
        if (text.charAt(pos) == ']') {
            pos++;
            return typed(array, list);
        }
        while (true) {
            list.add(value());
            skip();
            if (text.charAt(pos) == ',') {
                pos++;
            } else {
                expect(']');
                return typed(array, list);
            }
        }
    }

    private static Object typed(char array, List<Object> list) {
        if (array == 'B') {
            byte[] bytes = new byte[list.size()];
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = ((Number) list.get(i)).byteValue();
            }
            return bytes;
        }
        if (array == 'I') {
            return list.stream().mapToInt(v -> ((Number) v).intValue()).toArray();
        }
        if (array == 'L') {
            return list.stream().mapToLong(v -> ((Number) v).longValue()).toArray();
        }
        return list;
    }

    private void expect(char c) {
        if (pos >= text.length() || text.charAt(pos) != c) {
            throw new IllegalArgumentException("Expected '" + c + "' at " + pos + " in " + text);
        }
        pos++;
    }

    private String quoted() {
        char quote = text.charAt(pos++);
        StringBuilder out = new StringBuilder();
        while (pos < text.length()) {
            char c = text.charAt(pos++);
            if (c == '\\' && pos < text.length()) {
                out.append(text.charAt(pos++));
            } else if (c == quote) {
                return out.toString();
            } else {
                out.append(c);
            }
        }
        throw new IllegalArgumentException("Unterminated string in " + text);
    }

    private String word() {
        int start = pos;
        while (pos < text.length() && "{}[]:,\"' \t\r\n".indexOf(text.charAt(pos)) < 0) {
            pos++;
        }
        if (start == pos) {
            throw new IllegalArgumentException("Expected a value at " + pos + " in " + text);
        }
        return text.substring(start, pos);
    }

    private Object bare() {
        String word = word();
        String lower = word.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("true")) {
            return (byte) 1;
        }
        if (lower.equals("false")) {
            return (byte) 0;
        }
        char last = lower.charAt(lower.length() - 1);
        // The original case: the game writes NaN and Infinity, which only parse as written.
        String body = word.substring(0, word.length() - 1);
        try {
            return switch (last) {
                case 'b' -> Byte.valueOf(body);
                case 's' -> Short.valueOf(body);
                case 'l' -> Long.valueOf(body);
                case 'f' -> Float.valueOf(body);
                case 'd' -> Double.valueOf(body);
                default ->
                        lower.contains(".") || lower.contains("e")
                                ? (Object) Double.valueOf(lower)
                                : (Object) Integer.valueOf(lower);
            };
        } catch (NumberFormatException e) {
            return word; // an unquoted string
        }
    }

    /** Writes a value as SNBT. */
    @SuppressWarnings("unchecked")
    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    private static void write(Object value, StringBuilder out) {
        if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e :
                    new java.util.TreeMap<>((Map<String, Object>) map).entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                key(e.getKey(), out);
                out.append(':');
                write(e.getValue(), out);
            }
            out.append('}');
        } else if (value instanceof List<?> list) {
            out.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    out.append(',');
                }
                write(list.get(i), out);
            }
            out.append(']');
        } else if (value instanceof byte[] bytes) {
            out.append("[B;");
            for (int i = 0; i < bytes.length; i++) {
                out.append(i > 0 ? "," : "").append(bytes[i]).append('B');
            }
            out.append(']');
        } else if (value instanceof int[] ints) {
            out.append("[I;");
            for (int i = 0; i < ints.length; i++) {
                out.append(i > 0 ? "," : "").append(ints[i]);
            }
            out.append(']');
        } else if (value instanceof long[] longs) {
            out.append("[L;");
            for (int i = 0; i < longs.length; i++) {
                out.append(i > 0 ? "," : "").append(longs[i]).append('L');
            }
            out.append(']');
        } else if (value instanceof String s) {
            quote(s, out);
        } else if (value instanceof Boolean b) {
            out.append(b ? "1b" : "0b");
        } else if (value instanceof Byte b) {
            out.append(b).append('b');
        } else if (value instanceof Short s) {
            out.append(s).append('s');
        } else if (value instanceof Long l) {
            out.append(l).append('L');
        } else if (value instanceof Float f) {
            out.append(f).append('f');
        } else if (value instanceof Double d) {
            out.append(d).append('d');
        } else {
            out.append(value);
        }
    }

    private static final java.util.regex.Pattern SIMPLE =
            java.util.regex.Pattern.compile("[A-Za-z0-9._+-]+");

    /** The game's {@code StringTag.quoteAndEscape}: the first quote seen decides the other kind. */
    private static void quote(String s, StringBuilder out) {
        char quote = 0;
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                body.append('\\');
            } else if (c == '"' || c == '\'') {
                if (quote == 0) {
                    quote = c == '"' ? '\'' : '"';
                }
                if (quote == c) {
                    body.append('\\');
                }
            }
            body.append(c);
        }
        if (quote == 0) {
            quote = '"';
        }
        out.append(quote).append(body).append(quote);
    }

    /** A compound key is bare when the game would print it bare. */
    private static void key(String key, StringBuilder out) {
        if (SIMPLE.matcher(key).matches()) {
            out.append(key);
        } else {
            quote(key, out);
        }
    }
}
