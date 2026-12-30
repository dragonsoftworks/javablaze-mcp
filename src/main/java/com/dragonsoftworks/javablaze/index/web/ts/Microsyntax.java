package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayList;
import java.util.List;

/**
 * The microsyntax of an Angular structural directive: {@code let} declarations, key expressions
 * with optional {@code as} aliases, and aliases of a key. Bindings are separated by {@code ;},
 * {@code ,} or nothing.
 */
final class Microsyntax {

    /** A binding parsed from the attribute value. */
    sealed interface Binding {
        int line();
    }

    /** {@code let name} or {@code let name = key}. */
    record Var(String name, String key, int line) implements Binding {}

    /** {@code let name of expr [as alias]}. */
    record Loop(String name, String input, String expr, String alias, int line)
            implements Binding {}

    /** {@code input: expr [as alias]}; empty expr when the key has none. */
    record Expr(String input, String expr, String alias, int line) implements Binding {}

    private final String text;
    private final String prefix;
    private final int baseLine;
    private final List<Binding> out = new ArrayList<>();
    private int at;

    private Microsyntax(String text, String prefix, int line) {
        this.text = text;
        this.prefix = prefix;
        this.baseLine = line;
    }

    /** Parses the value of a structural attribute under its directive prefix. */
    static List<Binding> parse(String value, String prefix, int line) {
        Microsyntax parser = new Microsyntax(value, prefix, line);
        parser.read();
        return List.copyOf(parser.out);
    }

    private void read() {
        at = skip(at);
        if (!wordAt(at, "let") && !wordAt(at, "as")) {
            at = binding(prefix, at);
        }
        while (at < text.length()) {
            at = skip(at);
            if (at >= text.length()) {
                break;
            }
            if (separator(at)) {
                at = skip(at + 1);
                continue;
            }
            if (wordAt(at, "let")) {
                at = let(at);
                continue;
            }
            if (closing(text.charAt(at))) {
                // a bracket that closes nothing: the value is still being typed
                at++;
                continue;
            }
            String key = key(at);
            int end = keyEnd(at);
            at = skip(end);
            if (wordAt(at, "as")) {
                at = alias(key, at);
                continue;
            }
            at = binding(prefixed(key), end);
        }
    }

    /** {@code let name [= key]} or {@code let name of expr [as alias]}. */
    private int let(int start) {
        int nameStart = skip(start + 3);
        int nameEnd = keyEnd(nameStart);
        if (nameEnd == nameStart) {
            return start + 3;
        }
        String name = text.substring(nameStart, nameEnd);
        int next = skip(nameEnd);
        if (next < text.length() && text.charAt(next) == '=') {
            int valueStart = skip(next + 1);
            int valueEnd = keyEnd(valueStart);
            String value = text.substring(valueStart, valueEnd);
            out.add(new Var(name, value, line(start)));
            return skipSeparator(valueEnd);
        }
        if (wordAt(next, "of")) {
            return loop(name, start, skip(next + 2));
        }
        out.add(new Var(name, "", line(start)));
        return skipSeparator(next);
    }

    private int loop(String name, int start, int afterOf) {
        int from = skip(afterOf);
        if (from < text.length() && text.charAt(from) == ':') {
            from = skip(from + 1);
        }
        int end = expressionEnd(from);
        String expr = text.substring(from, end).strip();
        int next = skip(end);
        String alias = null;
        if (wordAt(next, "as")) {
            int aliasStart = skip(next + 2);
            int aliasStop = keyEnd(aliasStart);
            alias = text.substring(aliasStart, aliasStop);
            next = aliasStop;
        }
        out.add(new Loop(name, prefixed("of"), expr, alias, line(start)));
        return skipSeparator(next);
    }

    /** A key or the prefix followed by an optional expression and alias. */
    private int binding(String input, int start) {
        int from = skip(start);
        if (from < text.length() && text.charAt(from) == ':') {
            from = skip(from + 1);
        }
        if (from >= text.length() || separator(from) || wordAt(from, "as") || wordAt(from, "let")) {
            out.add(new Expr(input, "", null, line(start)));
            return skipSeparator(from);
        }
        int end = expressionEnd(from);
        String expr = text.substring(from, end).strip();
        int next = skip(end);
        String alias = null;
        if (wordAt(next, "as")) {
            int aliasStart = keyEnd(skip(next + 2));
            alias = text.substring(skip(next + 2), aliasStart);
            next = aliasStart;
        }
        out.add(new Expr(input, expr, alias, line(start)));
        return skipSeparator(next);
    }

    /** {@code name as alias}: the local alias reads the context key. */
    private int alias(String key, int at) {
        int start = skip(at + 2);
        int end = keyEnd(start);
        out.add(new Var(text.substring(start, end), key, line(at)));
        return skipSeparator(end);
    }

    private String prefixed(String key) {
        return key.isEmpty()
                ? prefix
                : prefix + Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    /** The key starting at a place; empty when none. */
    private String key(int at) {
        int start = skip(at);
        return text.substring(start, keyEnd(start));
    }

    private int keyEnd(int at) {
        int start = skip(at);
        int i = start;
        while (i < text.length() && keyPart(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean keyPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '-';
    }

    private boolean separator(int at) {
        return at < text.length() && (text.charAt(at) == ';' || text.charAt(at) == ',');
    }

    private int skipSeparator(int at) {
        int next = skip(at);
        while (next < text.length() && separator(next)) {
            next = skip(next + 1);
        }
        return next;
    }

    private int skip(int at) {
        int i = at;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private boolean wordAt(int at, String word) {
        int start = skip(at);
        if (!text.startsWith(word, start)) {
            return false;
        }
        int end = start + word.length();
        return end == text.length() || !keyPart(text.charAt(end));
    }

    private int line(int offset) {
        return baseLine + TemplateText.newlines(text, offset);
    }

    /** A token of an expression: where it ends, what follows and whether the expression stops. */
    private record Next(int end, boolean want, boolean stop) {}

    /** Where an expression ends: a separator, an alias, a next binding, or the end of the text. */
    private int expressionEnd(int from) {
        int i = from;
        int depth = 0;
        boolean want = true;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (TemplateText.isQuote(c)) {
                i = Math.min(TemplateText.stringEnd(text, i) + 1, text.length());
                want = depth > 0 && want;
            } else if (opening(c)) {
                depth++;
                i++;
                if (depth == 1) {
                    want = true;
                }
            } else if (closing(c)) {
                if (depth == 0) {
                    break;
                }
                depth--;
                i++;
                if (depth == 0) {
                    want = false;
                }
            } else if (depth > 0) {
                i++;
            } else {
                Next next = token(i, want);
                if (next.stop()) {
                    break;
                }
                i = next.end();
                want = next.want();
            }
        }
        int end = i;
        while (end > from && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    /** One token of an expression at a place. */
    private Next token(int at, boolean want) {
        char c = text.charAt(at);
        if (separator(at)) {
            return new Next(at, want, true);
        }
        if (Character.isLetter(c) || c == '_' || c == '$') {
            int end = wordEnd(at);
            String word = text.substring(at, end);
            if (!want) {
                if (word.equals("as") || word.equals("let")) {
                    return new Next(at, want, true);
                }
                if (word.equals("instanceof") || word.equals("in")) {
                    return new Next(end, true, false);
                }
                return new Next(at, want, true);
            }
            return new Next(end, unaryWord(word), false);
        }
        if (Character.isDigit(c)) {
            return new Next(numberEnd(at), false, false);
        }
        boolean postfix = c == '!' && !want;
        return new Next(symbol(at, want), !postfix, false);
    }

    private static boolean opening(char c) {
        return c == '(' || c == '[' || c == '{';
    }

    private static boolean closing(char c) {
        return c == ')' || c == ']' || c == '}';
    }

    private int wordEnd(int from) {
        int i = from;
        while (i < text.length()
                && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '_'
                        || text.charAt(i) == '$')) {
            i++;
        }
        return i;
    }

    private static boolean unaryWord(String word) {
        return word.equals("typeof") || word.equals("void") || word.equals("new");
    }

    private int numberEnd(int from) {
        int i = from;
        while (i < text.length()
                && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '.'
                        || text.charAt(i) == '_')) {
            i++;
        }
        return i;
    }

    /** The place after one symbol operator; {@code want} says whether an operand is awaited. */
    private int symbol(int at, boolean want) {
        char c = text.charAt(at);
        if (c == '?' && at + 1 < text.length() && text.charAt(at + 1) == '.') {
            return at + 2;
        }
        if (c == '=' && at + 1 < text.length() && text.charAt(at + 1) == '>') {
            return at + 2;
        }
        if (c == '!' && !want) {
            return at + 1;
        }
        int i = at + 1;
        while (i < text.length()
                && (text.charAt(i) == '=' || text.charAt(i) == '&' || text.charAt(i) == '|')) {
            i++;
        }
        return i;
    }
}
