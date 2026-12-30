package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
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
    private static final Pattern EACH = Pattern.compile("(?s)\\s*let\\s+([\\w$]+)\\s+of\\s+(.*)");
    private static final String VOID =
            "area base br col embed hr img input link meta param source track wbr";

    final List<Element> elements = new ArrayList<>();
    final List<Pipe> pipes = new ArrayList<>();
    private final String text;
    private final List<String> statements = new ArrayList<>();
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
            this.tag = Objects.requireNonNull(tag);
        }
    }

    private final Deque<Open> scopes = new ArrayDeque<>();
    private final Deque<Boolean> braces = new ArrayDeque<>();
    final TemplateTree tree = new TemplateTree();

    Template(String text, int line) {
        this.text = text;
        this.line = line;
        tree.start(line);
        emit("{", line);
        read();
        tree.end(text);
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
        return String.join("\n", statements) + "\n}\n";
    }

    int[] lines() {
        int[] all = new int[lines.size() + 2];
        for (int i = 0; i < all.length; i++) {
            all[i] = i < lines.size() ? lines.get(i) : line;
        }
        return all;
    }

    private void emit(String code, int from) {
        statements.add(code);
        int l = from;
        lines.add(l);
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '\n') {
                l++;
                lines.add(l);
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
            step(text.charAt(at));
        }
    }

    /** Reads what starts at the current place and moves past it. */
    private void step(char c) {
        if (text.startsWith("{{{", at)) {
            // a plural case that starts with a value
            braces.push(false);
            to(at + 1);
        } else if (text.startsWith("{{", at)) {
            interpolation();
        } else if (text.startsWith("<!--", at)) {
            comment();
        } else if (c == '<' && startsTag()) {
            tag();
        } else if (c == '@') {
            if (!block()) {
                to(at + 1);
            }
        } else if (c == '{') {
            openBrace();
        } else if (c == '}') {
            closeBrace();
        } else {
            to(at + 1);
        }
    }

    private void interpolation() {
        int end = closing(at + 2, "}}");
        expression(text.substring(at + 2, end), line);
        to(end + 2);
    }

    private void comment() {
        int end = text.indexOf("-->", at);
        to(end < 0 ? text.length() : end + 3);
    }

    private boolean startsTag() {
        return at + 1 < text.length()
                && (Character.isLetter(text.charAt(at + 1)) || text.charAt(at + 1) == '/');
    }

    private void openBrace() {
        Matcher icu = ICU.matcher(text).region(at, text.length());
        if (icu.lookingAt()) {
            expression(icu.group(1), line);
        }
        braces.push(false);
        to(at + 1);
    }

    private void closeBrace() {
        if (!braces.isEmpty() && braces.pop()) {
            emit("}", line);
            tree.closeBlock(at, line);
        }
        to(at + 1);
    }

    /** Where a piece of code ends, strings and brackets inside it skipped. */
    private int closing(int from, String end) {
        int depth = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (depth == 0 && text.startsWith(end, i)) {
                return i;
            }
            if (isQuote(c)) {
                i = stringEnd(i);
            } else {
                depth += nesting(c);
            }
        }
        return text.length();
    }

    /** The quote that closes the string opened at a place, or the end of the text. */
    private int stringEnd(int open) {
        for (int i = open + 1; i < text.length(); i++) {
            if (text.charAt(i) == '\\') {
                i++;
            } else if (text.charAt(i) == text.charAt(open)) {
                return i;
            }
        }
        return text.length();
    }

    private static boolean isQuote(char c) {
        return c == '\'' || c == '"' || c == '`';
    }

    /** What a character adds to the depth of brackets. */
    private static int nesting(char c) {
        if ("([{".indexOf(c) >= 0) {
            return 1;
        }
        return ")]}".indexOf(c) >= 0 ? -1 : 0;
    }

    private int skipSpace(int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private boolean block() {
        Matcher let = LET.matcher(text).region(at, text.length());
        if (let.lookingAt()) {
            declaration(let);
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
        next = skipSpace(next);
        if (next >= text.length() || text.charAt(next) != '{') {
            return false;
        }
        open(b.group(1), head, from);
        tree.openBlock(b.group(1), head, from, next + 1);
        braces.push(true);
        to(next + 1);
        return true;
    }

    /** {@code @let name = value;} */
    private void declaration(Matcher let) {
        int end = closing(let.end(), ";");
        int from = line;
        String value = code(text.substring(let.end(), end), from);
        emit("const " + let.group(1) + " = (" + value + ");", from);
        to(end + 1);
    }

    private void open(String kind, String head, int from) {
        List<String> parts = split(head, ';');
        if ("for".equals(kind) && loop(parts, from)) {
            return;
        }
        emit("{", from);
        switch (kind) {
            case "if", "else if", "switch", "case" -> condition(parts, from);
            case "defer" ->
                    parts.stream()
                            .map(String::strip)
                            .filter(p -> p.startsWith("when "))
                            .forEach(p -> expression(p.substring(5), from));
            default -> {}
        }
    }

    /** {@code @for (x of xs; track x.id)}; false when the head is not of that shape. */
    private boolean loop(List<String> parts, int from) {
        Matcher f = FOR.matcher(parts.get(0));
        if (!f.matches()) {
            return false;
        }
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
        return true;
    }

    private void condition(List<String> parts, int from) {
        if (parts.get(0).isBlank()) {
            return;
        }
        expression(parts.get(0), from);
        for (String p : parts.subList(1, parts.size())) {
            if (p.strip().startsWith("as ")) {
                String name = p.strip().substring(3).strip();
                String value = code(parts.get(0), from).replace('\n', ' ');
                emit("const " + name + " = (" + value + ");", from);
            }
        }
    }

    private static List<String> split(String s, char by) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int from = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote == 0) {
                if (isQuote(c)) {
                    quote = c;
                } else if (c == by && depth == 0) {
                    out.add(s.substring(from, i));
                    from = i + 1;
                }
                depth += nesting(c);
            } else if (c == quote) {
                quote = 0;
            }
        }
        out.add(s.substring(from));
        return out;
    }

    // ---- tags

    private void tag() {
        int from = line;
        boolean close = text.charAt(at + 1) == '/';
        int start = at + (close ? 2 : 1);
        int i = nameEnd(start);
        String name = text.substring(start, i);
        if (close) {
            int end = text.indexOf('>', i);
            int until = end < 0 ? text.length() : end;
            tree.closeElement(name, from + TemplateTree.newlines(text, at, until), at);
            closed(name);
            to(end < 0 ? text.length() : end + 1);
            return;
        }
        to(i);
        List<Attribute> attributes = new ArrayList<>();
        boolean self = attributes(attributes);
        Element element = new Element(name, attributes, from);
        int openEnd = line;
        to(at + 1);
        boolean empty = self || (" " + VOID + " ").contains(" " + name + " ");
        tree.openElement(name, element, from, at, openEnd, empty);
        opened(element, empty);
        if (!self && ("script".equals(name) || "style".equals(name))) {
            int end = text.indexOf("</" + name, at);
            to(end < 0 ? text.length() : end);
        }
    }

    private int nameEnd(int from) {
        int i = from;
        while (i < text.length()
                && !Character.isWhitespace(text.charAt(i))
                && text.charAt(i) != '>'
                && text.charAt(i) != '/') {
            i++;
        }
        return i;
    }

    /** Reads the attributes up to the end of a tag; true when it closes itself. */
    private boolean attributes(List<Attribute> into) {
        boolean self = false;
        while (at < text.length() && text.charAt(at) != '>') {
            char c = text.charAt(at);
            if (Character.isWhitespace(c) || c == '/') {
                self = c == '/';
                to(at + 1);
            } else {
                self = false;
                into.add(attribute());
            }
        }
        return self;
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
        int j = skipSpace(i);
        if (j >= text.length() || text.charAt(j) != '=') {
            to(i);
            return new Attribute(name, "", from);
        }
        return value(name, skipSpace(j + 1));
    }

    /** The value of an attribute, quoted or bare, from where it starts. */
    private Attribute value(String name, int from) {
        char quote = from < text.length() ? text.charAt(from) : ' ';
        boolean quoted = quote == '"' || quote == '\'';
        int j = quoted ? from + 1 : from;
        int end = quoted ? text.indexOf(quote, j) : bareEnd(j);
        end = end < 0 ? text.length() : end;
        to(j);
        int start = line;
        String value = text.substring(j, end);
        to(quoted ? end + 1 : end);
        return new Attribute(name, value, start);
    }

    private int bareEnd(int from) {
        int i = from;
        while (i < text.length()
                && !Character.isWhitespace(text.charAt(i))
                && text.charAt(i) != '>') {
            i++;
        }
        return i;
    }

    private void opened(Element e, boolean empty) {
        elements.add(e);
        if (!empty) {
            nest(e.name());
        }
        boolean scope = e.attributes().stream().anyMatch(a -> scoping(a.name()));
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
            if (!scoping(a.name())) {
                binding(a.name(), a.value(), a.line());
            }
        }
        if (scope && empty) {
            leave(scopes.pop());
        }
    }

    /** Counts an element inside the innermost scope opened by an element of its name. */
    private void nest(String name) {
        for (Open o : scopes) {
            if (o.tag.equals(name)) {
                o.depth++;
                return;
            }
        }
    }

    /** Whether an attribute declares names for its element and what is inside. */
    private static boolean scoping(String attribute) {
        return attribute.startsWith("let-") || attribute.startsWith("*");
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
                    } while (!inner.equals(o));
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
            structural(part, a.line());
        }
    }

    /** One part of a structural directive, between its semicolons. */
    private void structural(String part, int from) {
        Matcher each = EACH.matcher(part);
        if (each.matches()) {
            String items = code(each.group(2), from);
            emit("for (const " + each.group(1) + " of (" + items + ")) {", from);
            scopes.peek().braces++;
            return;
        }
        Matcher named = NAMED.matcher(part);
        if (named.matches()) {
            emit("let " + named.group(1) + ";", from);
            return;
        }
        Matcher as = AS.matcher(part);
        if (as.matches()) {
            emit("const " + as.group(2) + " = (" + code(as.group(1), from) + ");", from);
            return;
        }
        String s = part.strip();
        if (!s.isEmpty()) {
            expression(s.replaceFirst("^(else|then|trackBy)\\b:?\\s*", ""), from);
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
            interpolations(value, from);
        }
    }

    /** The {@code {{ }}} parts of a plain attribute. */
    private void interpolations(String value, int from) {
        int i = value.indexOf("{{");
        while (i >= 0) {
            int end = value.indexOf("}}", i);
            if (end < 0) {
                return;
            }
            expression(value.substring(i + 2, end), from + newlines(value, i));
            i = value.indexOf("{{", end);
        }
    }

    private static int newlines(String s, int until) {
        int n = 0;
        for (int i = 0; i < until; i++) {
            if (s.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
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
        // per open bracket: whether a pipe stands in it, so that a colon separates its arguments
        Deque<Boolean> piped = new ArrayDeque<>();
        piped.push(false);
        int i = 0;
        while (i < e.length()) {
            char c = e.charAt(i);
            if (isQuote(c)) {
                int close = e.indexOf(c, i + 1);
                int next = close < 0 ? e.length() : close + 1;
                b.append(e, i, next);
                i = next;
            } else if (e.startsWith("||", i)) {
                b.append("||");
                i += 2;
            } else if (c == '|') {
                piped.pop();
                piped.push(true);
                i = pipe(e, i + 1, from, b);
            } else {
                b.append(plain(c, piped));
                i++;
            }
        }
        return b.toString();
    }

    /** Follows the brackets and commas; gives the character to write. */
    private static char plain(char c, Deque<Boolean> piped) {
        if (nesting(c) > 0) {
            piped.push(false);
        } else if (nesting(c) < 0 && piped.size() > 1) {
            piped.pop();
        } else if (c == ',') {
            piped.pop();
            piped.push(false);
        } else if (c == ':' && piped.peek()) {
            return ',';
        }
        return c;
    }

    /** Writes the pipe whose name starts after a bar; gives the place after the name. */
    private int pipe(String e, int after, int from, StringBuilder b) {
        b.append(", ");
        int i = after;
        while (i < e.length() && Character.isWhitespace(e.charAt(i))) {
            b.append(e.charAt(i));
            i++;
        }
        int s = i;
        while (i < e.length() && Character.isJavaIdentifierPart(e.charAt(i))) {
            i++;
        }
        String name = e.substring(s, i);
        pipes.add(new Pipe(name, from + newlines(e, s)));
        b.append(PIPE).append(name);
        return i;
    }
}
