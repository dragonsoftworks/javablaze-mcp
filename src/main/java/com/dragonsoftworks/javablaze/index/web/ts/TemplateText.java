package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayList;
import java.util.List;

/** Where the pieces of a template's text end: names, values, strings and code in brackets. */
final class TemplateText {

    private TemplateText() {}

    /** Where a piece of code ends, strings and brackets inside it skipped. */
    static int closing(String text, int from, String end) {
        int depth = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (depth == 0 && text.startsWith(end, i)) {
                return i;
            }
            if (isQuote(c)) {
                i = stringEnd(text, i);
            } else {
                depth += nesting(c);
            }
        }
        return text.length();
    }

    /** The quote that closes the string opened at a place, or the end of the text. */
    static int stringEnd(String text, int open) {
        for (int i = open + 1; i < text.length(); i++) {
            if (text.charAt(i) == '\\') {
                i++;
            } else if (text.charAt(i) == text.charAt(open)) {
                return i;
            }
        }
        return text.length();
    }

    static boolean isQuote(char c) {
        return c == '\'' || c == '"' || c == '`';
    }

    /** What a character adds to the depth of brackets. */
    static int nesting(char c) {
        if ("([{".indexOf(c) >= 0) {
            return 1;
        }
        return ")]}".indexOf(c) >= 0 ? -1 : 0;
    }

    static int skipSpace(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    /** The parts of a head between separators that stand in no string or bracket. */
    static List<String> split(String s, char by) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isQuote(c)) {
                i = stringEnd(s, i);
            } else if (c == by && depth == 0) {
                out.add(s.substring(from, i));
                from = i + 1;
            } else {
                depth += nesting(c);
            }
        }
        out.add(s.substring(from));
        return out;
    }

    /** Where the name of a tag ends. */
    static int nameEnd(String text, int from) {
        int i = from;
        while (i < text.length()
                && !Character.isWhitespace(text.charAt(i))
                && text.charAt(i) != '>'
                && text.charAt(i) != '/') {
            i++;
        }
        return i;
    }

    /** Where an attribute value without quotes ends. */
    static int bareEnd(String text, int from) {
        int i = from;
        while (i < text.length()
                && !Character.isWhitespace(text.charAt(i))
                && text.charAt(i) != '>') {
            i++;
        }
        return i;
    }

    static int newlines(String s, int until) {
        int n = 0;
        for (int i = 0; i < until; i++) {
            if (s.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }
}
