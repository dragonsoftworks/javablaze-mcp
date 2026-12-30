package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;
import com.dragonsoftworks.javablaze.model.web.WebCall;
import com.dragonsoftworks.javablaze.model.web.WebSpan;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** What the code of web declarations calls, and the lines that code takes. */
final class Callees {

    private final Project project;
    private final Types types;

    Callees(Project project, Types types) {
        this.project = Objects.requireNonNull(project);
        this.types = Objects.requireNonNull(types);
    }

    /** The calls and the walked declarations of a question. */
    record Walk(List<WebCall> calls, List<Reached> reached) {}

    /** The lines of a declaration the walk entered, and how deep it was. */
    record Reached(WebSpan span, int depth) {}

    private record Target(Node decl, String name) {}

    /**
     * The calls in the declarations, then in what they call, level by level; nothing is entered
     * twice.
     */
    Walk walk(List<Node> from, int max) {
        Walk out = new Walk(new ArrayList<>(), new ArrayList<>());
        Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.addAll(from);
        List<Node> level = from;
        for (int depth = 1; depth <= max && !level.isEmpty(); depth++) {
            List<Node> next = new ArrayList<>();
            for (Node d : level) {
                out.reached().add(new Reached(span("", d), depth));
                int at = depth;
                d.walk(n -> {
                    List<Target> to = targets(n);
                    for (Target t : to) {
                        boolean generated = project.generated(t.decl().source.path);
                        out.calls()
                                .add(
                                        new WebCall(
                                                d.source.path,
                                                nameLine(n),
                                                t.name(),
                                                at,
                                                generated));
                        if (to.size() == 1
                                && !generated
                                && !t.name().startsWith("new ")
                                && seen.add(t.decl())) {
                            next.add(t.decl());
                        }
                    }
                });
            }
            level = next;
        }
        return out;
    }

    /** The line of the name a call is made by: a chain runs over several lines. */
    private static int nameLine(Node call) {
        Node f = callee(call);
        Node name = f != null && f.is("member_expression") ? f.get("property") : f;
        return name == null ? call.line : name.line;
    }

    private static @Nullable Node callee(Node n) {
        Node f =
                switch (n.kind) {
                    case "call_expression" -> n.get("function");
                    case "new_expression" -> n.get("constructor");
                    case "jsx_opening_element", "jsx_self_closing_element" -> n.get("name");
                    default -> null;
                };
        while (f != null
                && f.is(
                        "parenthesized_expression",
                        "non_null_expression",
                        "instantiation_expression")) {
            f = f.first();
        }
        return f;
    }

    private List<Target> targets(Node n) {
        Node f = callee(n);
        if (f == null) {
            return List.of();
        }
        if (f.is("identifier")) {
            boolean element = n.kind.startsWith("jsx");
            if (Scopes.local(f, f.text) != null
                    || (element && !Character.isUpperCase(f.text.charAt(0)))) {
                return List.of();
            }
            return top(project.top(n.source, f.text), n.is("new_expression"));
        }
        if (!f.is("member_expression") || f.get("property") == null) {
            return List.of();
        }
        String name = f.get("property").text;
        Ty on = types.of(f.get("object"));
        if (on instanceof Ty.Module m) {
            return top(project.export(m.file(), name), n.is("new_expression"));
        }
        List<Target> out = new ArrayList<>();
        for (Types.Member m : types.members(on, name)) {
            Node d = m.decls().get(m.decls().size() - 1);
            Node owner = m.owner().get("name");
            Target t =
                    new Target(d, (owner == null ? Uses.who(m.owner()) : owner.text) + "." + name);
            if (!out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** The declaration a declared name or value stands in: {@code x = ...} for a constant. */
    static Node declaration(Node d) {
        for (Node n = d;
                n != null && !n.is("statement_block", "class_body", "program");
                n = n.parent) {
            if (n.is("variable_declarator")) {
                return n;
            }
        }
        return d;
    }

    private List<Target> top(@Nullable Symbol s, boolean made) {
        List<Node> decls = s == null || "*".equals(s.name()) ? List.of() : project.decls(s);
        if (decls.isEmpty()) {
            return List.of();
        }
        // the last of several overloads has the body
        Node d = declaration(decls.get(decls.size() - 1));
        Node name = d.get("name");
        String shown = name == null ? s.name() : name.text;
        return List.of(new Target(d, made ? "new " + shown : shown));
    }

    /** The lines from the comment and the decorators to the end. */
    WebSpan span(String name, Node decl) {
        Node whole = decl;
        while (whole.parent != null
                && whole.parent.is(
                        "lexical_declaration",
                        "variable_declaration",
                        "ambient_declaration",
                        "export_statement")) {
            whole = whole.parent;
        }
        String text = project.texts.getOrDefault(decl.source.path, "");
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int last = whole.line;
        for (int i = whole.start; i < whole.end && i < bytes.length; i++) {
            last += bytes[i] == '\n' ? 1 : 0;
        }
        int first = whole.line;
        List<Node> around = whole.parent == null ? List.of() : whole.parent.children;
        for (int i = around.indexOf(whole) - 1; i >= 0; i--) {
            Node before = around.get(i);
            if (!before.named) {
                continue;
            }
            // a comment after code on its line belongs to that code
            boolean own =
                    before.is("decorator") || (before.is("comment") && leads(bytes, before.start));
            // a doc comment belongs to what follows, also past a blank line, and nothing over it
            // does
            boolean doc = own && before.is("comment") && before.text.startsWith("/**");
            if (!own || (!doc && lastLine(before, bytes) < first - 1)) {
                break;
            }
            first = before.line;
            if (doc) {
                break;
            }
        }
        return new WebSpan(name, decl.source.path, first, last);
    }

    private static int lastLine(Node n, byte[] bytes) {
        int last = n.line;
        for (int i = n.start; i < n.end && i < bytes.length; i++) {
            last += bytes[i] == '\n' ? 1 : 0;
        }
        return last;
    }

    private static boolean leads(byte[] bytes, int start) {
        for (int i = start - 1; i >= 0 && bytes[i] != '\n'; i--) {
            if (bytes[i] != ' ' && bytes[i] != '\t' && bytes[i] != '\r') {
                return false;
            }
        }
        return true;
    }
}
