package com.dragonsoftworks.javablaze.index.web;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the JSON dialect of tsconfig files: comments and trailing commas allowed. Objects become
 * maps, arrays lists, strings strings; numbers, booleans and null become null (never needed).
 */
public final class Jsonc {

    private final String s;
    private int i;

    private Jsonc(String s) {
        this.s = Objects.requireNonNull(s);
    }

    /** The value of a document, or null when it is malformed or holds no value of those kinds. */
    public static @Nullable Object parse(String text) {
        try {
            Jsonc p = new Jsonc(text);
            Object v = p.value();
            p.skip();
            return p.i == text.length() ? v : null;
        } catch (IllegalStateException | NumberFormatException e) {
            return null;
        }
    }

    private void skip() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '\uFEFF') {
                i++;
            } else if (!skipComment()) {
                return;
            }
        }
    }

    /** Skips one comment at the cursor; false when there is none. */
    private boolean skipComment() {
        if (s.startsWith("//", i)) {
            int end = s.indexOf('\n', i);
            i = end < 0 ? s.length() : end;
            return true;
        }
        if (s.startsWith("/*", i)) {
            int end = s.indexOf("*/", i + 2);
            i = end < 0 ? s.length() : end + 2;
            return true;
        }
        return false;
    }

    private @Nullable Object value() {
        skip();
        if (i >= s.length()) {
            throw new IllegalStateException();
        }
        char c = s.charAt(i);
        if (c == '{') {
            return object();
        }
        if (c == '[') {
            return array();
        }
        if (c == '"') {
            return string();
        }
        int start = i;
        while (i < s.length() && ",}] \t\r\n/".indexOf(s.charAt(i)) < 0) {
            i++;
        }
        if (i == start) {
            throw new IllegalStateException();
        }
        return null;
    }

    private Map<String, Object> object() {
        Map<String, Object> out = new LinkedHashMap<>();
        i++;
        while (true) {
            skip();
            if (i < s.length() && s.charAt(i) == '}') {
                i++;
                return out;
            }
            String key = string();
            skip();
            expect(':');
            Object v = value();
            if (v != null) {
                out.put(key, v);
            }
            skip();
            if (i < s.length() && s.charAt(i) == ',') {
                i++;
            } else {
                skip();
                expect('}');
                return out;
            }
        }
    }

    private List<Object> array() {
        List<Object> out = new ArrayList<>();
        i++;
        while (true) {
            skip();
            if (i < s.length() && s.charAt(i) == ']') {
                i++;
                return out;
            }
            Object v = value();
            if (v != null) {
                out.add(v);
            }
            skip();
            if (i < s.length() && s.charAt(i) == ',') {
                i++;
            } else {
                expect(']');
                return out;
            }
        }
    }

    private String string() {
        expect('"');
        StringBuilder out = new StringBuilder();
        while (i < s.length() && s.charAt(i) != '"') {
            char c = s.charAt(i);
            i++;
            if (c == '\\' && i < s.length()) {
                escape(out);
            } else {
                out.append(c);
            }
        }
        expect('"');
        return out.toString();
    }

    private void escape(StringBuilder out) {
        char e = s.charAt(i);
        i++;
        switch (e) {
            case 'n' -> out.append('\n');
            case 't' -> out.append('\t');
            case 'u' -> {
                if (i + 4 > s.length()) {
                    throw new IllegalStateException();
                }
                out.append(Character.toChars(HexFormat.fromHexDigits(s, i, i + 4)));
                i += 4;
            }
            default -> out.append(e);
        }
    }

    private void expect(char c) {
        if (i >= s.length() || s.charAt(i) != c) {
            throw new IllegalStateException();
        }
        i++;
    }
}
