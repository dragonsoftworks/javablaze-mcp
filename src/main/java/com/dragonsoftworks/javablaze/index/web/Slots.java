package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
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
    private static String fill(String template, List<String> values) {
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
                out.append(slot < values.size() ? values.get(slot) : Fold.ANY);
                i = end + 1;
            }
        }
        return out.toString();
    }

    /** What stands before the parameter {@code slot} a template ends with, or null. */
    static @Nullable String before(String template, int slot) {
        String end = of(slot);
        return template.endsWith(end)
                ? template.substring(0, template.length() - end.length())
                : null;
    }

    /**
     * The templates a function with these parameters only passes on: a parameter starts it, is
     * glued to it, or is there with no literal part beside it.
     */
    static List<String> passed(List<String> templates) {
        return templates.stream()
                .filter(t -> given(t) || t.indexOf(OPEN) >= 0 && blank(t))
                .toList();
    }

    /** Whether a parameter starts a template or is glued to it. */
    static boolean given(String template) {
        return leading(template) >= 0 || glued(template) >= 0;
    }

    /** Whether a path has a part that is not known and no other. */
    static boolean blank(String template) {
        List<String> parts = Join.segments(open(template));
        return !parts.isEmpty() && parts.stream().allMatch(Fold.ANY::equals);
    }

    /** The parameter a template ends with, or -1. */
    static int last(String template) {
        int open = template.lastIndexOf(OPEN);
        return open >= 0 && template.indexOf(CLOSE, open) == template.length() - 1
                ? Integer.parseInt(template.substring(open + 1, template.length() - 1))
                : -1;
    }

    /**
     * The template for each way to take one of the values each parameter can have; a value the
     * template does not use makes no other.
     */
    static List<String> fills(String template, List<List<String>> values) {
        int lead = leading(template);
        List<List<String>> used = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            List<String> all = values.get(i);
            boolean stands = template.contains(of(i));
            used.add(
                    all.isEmpty() || !stands
                            ? List.of(Fold.ANY)
                            : i == lead ? Fold.urls(all) : all);
        }
        return Fold.ways(used).stream().map(w -> fill(template, w)).distinct().toList();
    }

    /** The template with every parameter unknown. */
    static String open(String template) {
        return fill(template, List.of());
    }
}
