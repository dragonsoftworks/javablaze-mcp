package com.dragonsoftworks.javablaze.model;

import java.util.List;
import java.util.Map;

/**
 * An annotation as written: its name, dotted when qualified, and the values of each member it
 * writes. A string that is known has a quote before it, any other value is its text.
 */
public record Marker(String path, Map<String, List<String>> values) {

    private static final String QUOTE = "\"";

    public static String quoted(String string) {
        return QUOTE + string;
    }

    /** Whether the value is a string that is known. */
    public static boolean isString(String value) {
        return value.startsWith(QUOTE);
    }

    public String simple() {
        return path.substring(path.lastIndexOf('.') + 1);
    }
}
