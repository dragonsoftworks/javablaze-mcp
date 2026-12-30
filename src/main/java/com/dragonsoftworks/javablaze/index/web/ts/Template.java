package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An Angular template written as TypeScript, as Angular's own compiler does to check one: every
 * expression becomes a statement, every block a scope. The names in it then resolve like any other.
 */
final class Template {

    /** Stands before the name of a pipe in the written text. */
    static final String PIPE = "$pipe_";

    /** An attribute as written, brackets included. */
    record Attribute(String name, String value, int line) {}

    /** An element with its attributes. */
    record Element(String name, List<Attribute> attributes, int line) {}

    /** The use of a pipe. */
    record Pipe(String name, int line) {}

    private static final Pattern BLOCK =
            Pattern.compile(
                    "@(if|else"
                        + " if|else|for|empty|switch|case|default|defer|placeholder|loading|error)\\b\\s*");
    private static final Pattern LET = Pattern.compile("@let\\s+([\\w$]+)\\s*=");
    private static final Pattern ICU =
            Pattern.compile("\\{\\s*([^,{}]+),\\s*(plural|select|selectordinal)\\s*,");
    private static final Pattern FOR = Pattern.compile("(?s)\\s*([\\w$]+)\\s+of\\s+(.*)");
    private static final Pattern AS = Pattern.compile("(?s)(.*?)\\s*\\bas\\s+([\\w$]+)\\s*");
    private static final Pattern NAMED =
            Pattern.compile("(?s)\\s*let\\s+([\\w$]+)(?:\\s*=\\s*[\\w$]+)?\\s*");
    private static final String VOID =
            "area base br col embed hr img input link meta param source track wbr";

    final List<Element> elements = new ArrayList<>();
    final List<Pipe> pipes = new ArrayList<>();
    private final String text;
    private final StringBuilder out = new StringBuilder();
    private final List<Integer> lines = new ArrayList<>();
    private int at;
    private int line;

    /** Elements that opened a scope, each with how many of its name are open inside it. */
    private static final class Open {
        final String tag;
        int depth = 1;

        /** How many braces close it. */
        int braces = 1;

        Open(String tag) {
            this.tag = tag;
        }
    }

    private final Deque<Open> scopes = new ArrayDeque<>();
    private final Deque<Boolean> braces = new ArrayDeque<>();

    Template(String text, int line) {
        this.text = text;
        this.line = line;
        emit("{", line);
        read();
        while (!scopes.isEmpty()) {
            leave(scopes.pop());
        }
        while (!braces.isEmpty()) {
            if (braces.pop()) {
                emit("}", this.line);
            }
        }
    }

    /** Adds the bindings a component's {@code host} holds. */
    void host(String name, String value, int at) {
        binding(name.startsWith("[") || name.startsWith("(") ? name : "", value, at);
    }

    String written() {
        return out + "}\n";
    }

    int[] lines() {
        int[] all = new int[lines.size() + 2];
        for (int i = 0; i < all.length; i++) {
            all[i] = i < lines.size() ? lines.get(i) : line;
        }
        return all;
    }

    private void emit(String code, int from) {
        out.append(code).append('\n');
        int l = from;
        lines.add(l);
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '\n') {
                lines.add(++l);
            }
        }
    }

    private void to(int next) {
        int end = Math.min(next, text.length());
        for (; at < end; at++) {
            if (text.charAt(at) == '\n') {
                line++;
            }
        }
        at = Math.max(at, end);
    }

    private void read() {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (text.startsWith("{{{", at)) {
                // a plural case that starts with a value
                braces.push(false);
                to(at + 1);
            } else if (text.startsWith("{{", at)) {
                int end = closing(at + 2, "}}");
                expression(text.substring(at + 2, end), line);
                to(end + 2);
            } else if (text.startsWith("<!--", at)) {
                int end = text.indexOf("-->", at);
                to(end < 0 ? text.length() : end + 3);
            } else if (c == '<'
                    && at + 1 < text.length()
                    && (Character.isLetter(text.charAt(at + 1)) || text.charAt(at + 1) == '/')) {
                tag();
            } else if (c == '@' && !block()) {
                to(at + 1);
            } else if (c == '{') {
                Matcher icu = ICU.matcher(text).region(at, text.length());
                if (icu.lookingAt()) {
                    expression(icu.group(1), line);
                }
                braces.push(false);
                to(at + 1);
            } else if (c == '}') {
                if (!braces.isEmpty() && braces.pop()) {
                    emit("}", line);
                }
                to(at + 1);
            } else if (c != '@') {
                to(at + 1);
            }
        }
    }

    /** Where a piece of code ends, strings and brackets inside it skipped. */
    private int closing(int from, String end) {
        int depth = 0;
        char quote = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (depth == 0 && text.startsWith(end, i)) {
                return i;
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            }
        }
        return text.length();
    }

    private boolean block() {
        Matcher let = LET.matcher(text).region(at, text.length());
        if (let.lookingAt()) {
            int end = closing(let.end(), ";");
            int from = line;
            emit(
                    "const "
                            + let.group(1)
                            + " = ("
                            + code(text.substring(let.end(), end), from)
                            + ");",
                    from);
            to(end + 1);
            return true;
        }
        Matcher b = BLOCK.matcher(text).region(at, text.length());
        if (!b.lookingAt()) {
            return false;
        }
        int next = b.end();
        String head = "";
        int from = line;
        if (next < text.length() && text.charAt(next) == '(') {
            int end = closing(next + 1, ")");
            head = text.substring(next + 1, end);
            next = end + 1;
        }
        while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
            next++;
        }
        if (next >= text.length() || text.charAt(next) != '{') {
            return false;
        }
        open(b.group(1), head, from);
        braces.push(true);
        to(next + 1);
        return true;
    }

    private void open(String kind, String head, int from) {
        List<String> parts = split(head, ';');
        if (kind.equals("for")) {
            Matcher f = FOR.matcher(parts.get(0));
            if (f.matches()) {
                emit(
                        "for (const "
                                + f.group(1)
                                + " of ("
                                + code(f.group(2), from)
                                + ")) { const $index = 0, $first = true, $last = true, $even ="
                                + " true, $odd = true, $count = 0;",
                        from);
                for (String p : parts.subList(1, parts.size())) {
                    String s = p.strip();
                    if (s.startsWith("track ")) {
                        expression(s.substring(6), from);
                    } else if (s.startsWith("let ")) {
                        emit("const " + s.substring(4) + ";", from);
                    }
                }
                return;
            }
        }
        emit("{", from);
        if (kind.equals("if")
                || kind.equals("else if")
                || kind.equals("switch")
                || kind.equals("case")) {
            if (!parts.get(0).isBlank()) {
                expression(parts.get(0), from);
                for (String p : parts.subList(1, parts.size())) {
                    if (p.strip().startsWith("as ")) {
                        emit(
                                "const "
                                        + p.strip().substring(3).strip()
                                        + " = ("
                                        + code(parts.get(0), from).replace('\n', ' ')
                                        + ");",
                                from);
                    }
                }
            }
        } else if (kind.equals("defer")) {
            parts.stream()
                    .map(String::strip)
                    .filter(p -> p.startsWith("when "))
                    .forEach(p -> expression(p.substring(5), from));
        }
    }

    private static List<String> split(String s, char by) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int from = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            } else if (c == by && depth == 0) {
                out.add(s.substring(from, i));
                from = i + 1;
            }
        }
        out.add(s.substring(from));
        return out;
    }

    // ---- tags

    private void tag() {
        int from = line;
        int i = at + 1;
        boolean close = text.charAt(i) == '/';
        if (close) {
            i++;
        }
        int s = i;
        while (i < text.length()
                && !Character.isWhitespace(text.charAt(i))
                && text.charAt(i) != '>'
                && text.charAt(i) != '/') {
            i++;
        }
        String name = text.substring(s, i);
        if (close) {
            int end = text.indexOf('>', i);
            closed(name);
            to(end < 0 ? text.length() : end + 1);
            return;
        }
        to(i);
        List<Attribute> attributes = new ArrayList<>();
        boolean self = false;
        while (at < text.length() && text.charAt(at) != '>') {
            char c = text.charAt(at);
            if (Character.isWhitespace(c) || c == '/') {
                self = c == '/';
                to(at + 1);
            } else {
                self = false;
                attributes.add(attribute());
            }
        }
        to(at + 1);
        opened(
                new Element(name, attributes, from),
                self || (" " + VOID + " ").contains(" " + name + " "));
        if (!self && (name.equals("script") || name.equals("style"))) {
            int end = text.indexOf("</" + name, at);
            to(end < 0 ? text.length() : end);
        }
    }

    private Attribute attribute() {
        int s = at;
        int from = line;
        int i = at;
        while (i < text.length()
                && " \t\r\n=>".indexOf(text.charAt(i)) < 0
                && !text.startsWith("/>", i)) {
            i++;
        }
        i = Math.max(i, s + 1);
        String name = text.substring(s, i);
        int j = i;
        while (j < text.length() && Character.isWhitespace(text.charAt(j))) {
            j++;
        }
        if (j >= text.length() || text.charAt(j) != '=') {
            to(i);
            return new Attribute(name, "", from);
        }
        j++;
        while (j < text.length() && Character.isWhitespace(text.charAt(j))) {
            j++;
        }
        char quote = j < text.length() ? text.charAt(j) : ' ';
        int end;
        if (quote == '"' || quote == '\'') {
            j++;
            end = text.indexOf(quote, j);
        } else {
            end = j;
            while (end < text.length()
                    && !Character.isWhitespace(text.charAt(end))
                    && text.charAt(end) != '>') {
                end++;
            }
        }
        end = end < 0 ? text.length() : end;
        to(j);
        int start = line;
        String value = text.substring(j, end);
        to(quote == '"' || quote == '\'' ? end + 1 : end);
        return new Attribute(name, value, start);
    }

    private void opened(Element e, boolean empty) {
        elements.add(e);
        for (Open o : scopes) {
            if (o.tag.equals(e.name()) && !empty) {
                o.depth++;
                break;
            }
        }
        boolean scope =
                e.attributes().stream()
                        .anyMatch(a -> a.name().startsWith("let-") || a.name().startsWith("*"));
        if (scope) {
            scopes.push(new Open(e.name()));
            emit("{", e.line());
        }
        for (Attribute a : e.attributes()) {
            if (a.name().startsWith("let-")) {
                emit("let " + a.name().substring(4) + ";", a.line());
            } else if (a.name().startsWith("*")) {
                structural(a);
            }
        }
        for (Attribute a : e.attributes()) {
            if (!a.name().startsWith("let-") && !a.name().startsWith("*")) {
                binding(a.name(), a.value(), a.line());
            }
        }
        if (scope && empty) {
            leave(scopes.pop());
        }
    }

    private void leave(Open o) {
        emit("}".repeat(o.braces), line);
    }

    private void closed(String name) {
        for (Open o : scopes) {
            if (o.tag.equals(name)) {
                o.depth--;
                if (o.depth == 0) {
                    Open inner;
                    do {
                        inner = scopes.pop();
                        leave(inner);
                    } while (inner != o);
                }
                return;
            }
        }
    }

    /**
     * {@code *ngFor="let x of xs; let i = index"}, {@code *ngIf="a; else b"}, {@code *own="x as
     * y"}.
     */
    private void structural(Attribute a) {
        for (String part : split(a.value(), ';')) {
            Matcher named = NAMED.matcher(part);
            Matcher each = Pattern.compile("(?s)\\s*let\\s+([\\w$]+)\\s+of\\s+(.*)").matcher(part);
            Matcher as = AS.matcher(part);
            String s = part.strip();
            if (each.matches()) {
                emit(
                        "for (const "
                                + each.group(1)
                                + " of ("
                                + code(each.group(2), a.line())
                                + ")) {",
                        a.line());
                scopes.peek().braces++;
            } else if (named.matches()) {
                emit("let " + named.group(1) + ";", a.line());
            } else if (as.matches()) {
                emit(
                        "const " + as.group(2) + " = (" + code(as.group(1), a.line()) + ");",
                        a.line());
            } else if (!s.isEmpty()) {
                expression(s.replaceFirst("^(else|then|trackBy)\\b:?\\s*", ""), a.line());
            }
        }
    }

    private void binding(String name, String value, int from) {
        if (name.startsWith("(")) {
            if (!value.isBlank()) {
                emit("{ let $event; " + value + "; }", from);
            }
        } else if (name.startsWith("[") || name.startsWith("bind-")) {
            if (!value.isBlank()) {
                expression(value, from);
            }
        } else {
            int i = value.indexOf("{{");
            while (i >= 0) {
                int end = value.indexOf("}}", i);
                if (end < 0) {
                    return;
                }
                int l = from + (int) value.substring(0, i).chars().filter(c -> c == '\n').count();
                expression(value.substring(i + 2, end), l);
                i = value.indexOf("{{", end);
            }
        }
    }

    private void expression(String code, int from) {
        if (!code.isBlank()) {
            emit("(" + code(code, from) + ");", from);
        }
    }

    /** Pipes as further items of a sequence: {@code a | date: b} is {@code a , $pipe_date , b}. */
    private String code(String e, int from) {
        if (e.indexOf('|') < 0) {
            return e;
        }
        StringBuilder b = new StringBuilder(e.length() + 16);
        Deque<Boolean> piped = new ArrayDeque<>();
        piped.push(false);
        char quote = 0;
        for (int i = 0; i < e.length(); i++) {
            char c = e.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if ("([{".indexOf(c) >= 0) {
                piped.push(false);
            } else if (")]}".indexOf(c) >= 0 && piped.size() > 1) {
                piped.pop();
            } else if (c == ',') {
                piped.pop();
                piped.push(false);
            } else if (c == ':' && piped.peek()) {
                b.append(',');
                continue;
            } else if (c == '|' && i + 1 < e.length() && e.charAt(i + 1) == '|') {
                b.append("||");
                i++;
                continue;
            } else if (c == '|') {
                piped.pop();
                piped.push(true);
                b.append(", ");
                i++;
                while (i < e.length() && Character.isWhitespace(e.charAt(i))) {
                    b.append(e.charAt(i++));
                }
                int s = i;
                while (i < e.length() && Character.isJavaIdentifierPart(e.charAt(i))) {
                    i++;
                }
                String name = e.substring(s, i);
                pipes.add(
                        new Pipe(
                                name,
                                from
                                        + (int)
                                                e.substring(0, s)
                                                        .chars()
                                                        .filter(x -> x == '\n')
                                                        .count()));
                b.append(PIPE).append(name);
                i--;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }
}
