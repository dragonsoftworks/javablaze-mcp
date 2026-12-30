package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An Angular template written as TypeScript, as Angular's own compiler does to check one: every
 * expression becomes a statement, every block a scope. The names in it then resolve like any other.
 */
final class Template {

    /** Stands before the number of an event binding in the written text. */
    private static final String EVENT = "$event_";

    /** Stands before the number of a value that has a name of its own in the written text. */
    private static final String GIVEN = "$given_";

    /** Stands before the number of a context in the written text. */
    private static final String CONTEXT = "$context_";

    /** An attribute as written, brackets included. */
    record Attribute(String name, String value, int line) {}

    /** An element with its attributes. */
    record Element(String name, List<Attribute> attributes, int line) {}

    /** The use of a pipe. */
    record Pipe(String name, int line) {}

    /** The event an element or a directive on it gives, by the name it is bound by. */
    record Event(Element on, String name) {}

    private static final Pattern BLOCK =
            Pattern.compile(
                    "@(if|else"
                        + " if|else|for|empty|switch|case|default|defer|placeholder|loading|error)\\b\\s*");
    private static final Pattern LET = Pattern.compile("@let\\s+([\\w$]+)\\s*=");
    private static final Pattern ICU =
            Pattern.compile("\\{\\s*([^,{}]+),\\s*(plural|select|selectordinal)\\s*,");
    private static final Pattern FOR = Pattern.compile("(?s)\\s*([\\w$]+)\\s+of\\s+(.*)");
    private static final Pattern WHEN =
            Pattern.compile("(?s)\\s*(?:(?:prefetch|hydrate)\\s+)?when\\s+(.*)");
    private static final Pattern AS = Pattern.compile("(?s)(.*?)\\s*\\bas\\s+([\\w$]+)\\s*");
    private static final Pattern NAMED =
            Pattern.compile("(?s)\\s*let\\s+([\\w$]+)(?:\\s*=\\s*([\\w$]+))?\\s*");
    private static final Pattern OUTLET = Pattern.compile("(?s)(.+?)[\\s;,]+context\\b\\s*:?(.*)");
    private static final Pattern KEY = Pattern.compile("[\\w$]+");
    private static final Pattern EACH = Pattern.compile("(?s)\\s*let\\s+([\\w$]+)\\s+of\\s+(.*)");
    private static final String VOID =
            "area base br col embed hr img input link meta param source track wbr";

    final List<Element> elements = new ArrayList<>();
    final List<Pipe> pipes = new ArrayList<>();

    /** The event bindings by the name their event has in the written text. */
    final Map<String, Event> events = new HashMap<>();

    /**
     * The inputs bound on an element that binds events too, by the name each value has in there.
     */
    final Map<Element, Map<String, String>> inputs = new IdentityHashMap<>();

    /** What the outlets show, by the name the context each gives has in the written text. */
    final Map<String, String> outlets = new LinkedHashMap<>();

    private int given;

    /** The elements whose directives give a context to a {@code let}, by its written name. */
    final Map<String, Element> contexts = new HashMap<>();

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
        Element self = new Element("", List.of(), at);
        binding(self, name.startsWith("[") || name.startsWith("(") ? name : "", value, at);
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
            if (TemplateTree.isQuote(c)) {
                i = TemplateTree.stringEnd(text, i);
            } else {
                depth += TemplateTree.nesting(c);
            }
        }
        return text.length();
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
                            .map(WHEN::matcher)
                            .filter(Matcher::matches)
                            .forEach(p -> expression(p.group(1), from));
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
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (TemplateTree.isQuote(c)) {
                i = TemplateTree.stringEnd(s, i);
            } else if (c == by && depth == 0) {
                out.add(s.substring(from, i));
                from = i + 1;
            } else {
                depth += TemplateTree.nesting(c);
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
                variable(a.name().substring(4), a.value(), e, a.line());
            } else if (a.name().startsWith("*")) {
                structural(a);
            }
        }
        for (Attribute a : e.attributes()) {
            if (!scoping(a.name())) {
                binding(e, a.name(), a.value(), a.line());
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
        // Angular reads *own="..." as an ng-template with the attribute own, and ownOf for "of"
        String name = Selector.plain(a.name());
        List<Attribute> on = new ArrayList<>(List.of(new Attribute(name, a.value(), a.line())));
        List<String> parts = split(a.value(), ';');
        if (EACH.matcher(parts.get(0)).matches()) {
            on.add(new Attribute(name + "Of", "", a.line()));
        }
        Element template = new Element("ng-template", on, a.line());
        Matcher outlet = OUTLET.matcher(a.value());
        boolean given = false;
        if ("ngTemplateOutlet".equals(name) && outlet.matches()) {
            parts = split(outlet.group(2), ';');
            expression(outlet.group(1), a.line());
            outlets.put(named(parts.get(0), a.line()), outlet.group(1));
            parts = parts.subList(1, parts.size());
            given = true;
        }
        for (int i = 0; i < parts.size(); i++) {
            structural(parts.get(i), template, a.line(), i == 0 && !given ? name : null);
        }
    }

    /** A {@code let}: what the context of a directive holds under a key, or by default. */
    private void variable(String name, String key, Element on, int from) {
        String context = CONTEXT + contexts.size();
        contexts.put(context, on);
        String member = KEY.matcher(key).matches() ? key : "$implicit";
        emit("let " + name + " = " + context + "." + member + ";", from);
    }

    /** One part of a structural directive, between its semicolons. */
    private void structural(String part, Element on, int from, String binding) {
        Matcher each = EACH.matcher(part);
        if (each.matches()) {
            String items =
                    binding == null
                            ? code(each.group(2), from)
                            : inputValue(on, binding + "Of", each.group(2), from);
            emit("for (const " + each.group(1) + " of (" + items + ")) {", from);
            scopes.peek().braces++;
            return;
        }
        Matcher named = NAMED.matcher(part);
        if (named.matches()) {
            variable(named.group(1), Objects.requireNonNullElse(named.group(2), ""), on, from);
            return;
        }
        Matcher as = AS.matcher(part);
        if (as.matches()) {
            String value =
                    binding == null
                            ? code(as.group(1), from)
                            : inputValue(on, binding, as.group(1), from);
            emit("const " + as.group(2) + " = (" + value + ");", from);
            return;
        }
        String s = part.strip();
        if (!s.isEmpty()) {
            String value = s.replaceFirst("^(else|then|trackBy)\\b:?\\s*", "");
            if (binding == null) {
                expression(value, from);
            } else {
                inputValue(on, binding, value, from);
            }
        }
    }

    private void binding(Element on, String name, String value, int from) {
        if (name.startsWith("(")) {
            if (!value.isBlank()) {
                String event = EVENT + events.size();
                events.put(event, new Event(on, Selector.plain(name)));
                emit("{ let $event = " + event + "; " + value + "; }", from);
            }
        } else if (name.startsWith("[") || name.startsWith("bind-")) {
            if (!value.isBlank()) {
                input(on, name, value, from);
            }
        } else {
            interpolations(value, from);
        }
    }

    /**
     * A bound input; an event beside it may take its type from the value, which then has a name.
     */
    private void input(Element on, String name, String value, int from) {
        if ("[ngTemplateOutletContext]".equals(name)) {
            String context = named(value, from);
            on.attributes().stream()
                    .filter(a -> "[ngTemplateOutlet]".equals(a.name()))
                    .forEach(a -> outlets.put(context, a.value()));
        } else if (on.attributes().stream()
                .anyMatch(a ->
                        a.name().startsWith("(")
                                || a.name().startsWith("let-")
                                || a.name().startsWith("*"))) {
            inputValue(on, Selector.plain(name).replaceFirst("^bind-", ""), value, from);
        } else {
            expression(value, from);
        }
    }

    /** Writes a value under a name of its own and records it as an input of an element. */
    private String inputValue(Element on, String name, String value, int from) {
        String given = named(value, from);
        inputs.computeIfAbsent(on, e -> new LinkedHashMap<>()).put(name, given);
        return given;
    }

    /** Writes a value under a name of its own and gives that name. */
    private String named(String value, int from) {
        String name = GIVEN + given;
        given++;
        emit("const " + name + " = (" + code(value, from) + ");", from);
        return name;
    }

    /** The names of the contexts that outlets give the template an element is. */
    List<String> shown(Element template) {
        List<String> out = new ArrayList<>();
        for (Attribute a : template.attributes()) {
            if (a.name().startsWith("#")) {
                String name = a.name().substring(1);
                outlets.forEach((context, shown) -> {
                    if (List.of(shown.split("[^\\w$]+")).contains(name)) {
                        out.add(context);
                    }
                });
            }
        }
        return out;
    }

    /** The {@code {{ }}} parts of a plain attribute. */
    private void interpolations(String value, int from) {
        int i = value.indexOf("{{");
        while (i >= 0) {
            int end = value.indexOf("}}", i);
            if (end < 0) {
                return;
            }
            expression(value.substring(i + 2, end), from + TemplateTree.newlines(value, 0, i));
            i = value.indexOf("{{", end);
        }
    }

    private String code(String e, int from) {
        return PipeCalls.written(e, from, pipes);
    }

    private void expression(String code, int from) {
        if (!code.isBlank()) {
            emit("(" + code(code, from) + ");", from);
        }
    }
}
