package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** The stand-in for a parameter inside a URL template: a function's parameter by position. */
final class Slots {

    private static final char OPEN = '\u0005';
    private static final char CLOSE = '\u0006';

    private Slots() {}

    static String of(int index) {
        return OPEN + Integer.toString(index) + CLOSE;
    }

    /** The parameter the template starts with, or -1. */
    static int leading(String template) {
        int end = template.indexOf(CLOSE);
        boolean starts = !template.isEmpty() && template.charAt(0) == OPEN && end > 1;
        return starts ? Integer.parseInt(template.substring(1, end)) : -1;
    }

    /**
     * The parameter the template ends with when it is glued to literal text that does not end in
     * {@code /}, {@code ?} or {@code =} ({@code '/api' + path}), or -1.
     */
    static int glued(String template) {
        int open = template.lastIndexOf(OPEN);
        boolean last = open > 0 && template.indexOf(CLOSE, open) == template.length() - 1;
        if (!last) {
            return -1;
        }
        char before = template.charAt(open - 1);
        boolean literal =
                "/?=".indexOf(before) < 0
                        && before != CLOSE
                        && !template.substring(0, open).endsWith(Fold.ANY);
        return literal ? Integer.parseInt(template.substring(open + 1, template.length() - 1)) : -1;
    }

    /** The template with each parameter replaced by its value (an unknown one by the wildcard). */
    static String fill(String template, List<@Nullable String> values) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            int end = c == OPEN ? template.indexOf(CLOSE, i) : -1;
            if (end < 0) {
                out.append(c);
                i++;
            } else {
                int slot = Integer.parseInt(template.substring(i + 1, end));
                String v = slot < values.size() ? values.get(slot) : null;
                out.append(v == null ? Fold.ANY : v);
                i = end + 1;
            }
        }
        return out.toString();
    }

    /** The template with every parameter unknown. */
    static String open(String template) {
        return fill(template, List.of());
    }
}
