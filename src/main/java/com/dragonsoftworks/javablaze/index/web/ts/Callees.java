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
    private final Uses uses;

    Callees(Project project, Types types, Uses uses) {
        this.project = Objects.requireNonNull(project);
        this.types = Objects.requireNonNull(types);
        this.uses = Objects.requireNonNull(uses);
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
                    to.forEach(t -> out.calls().add(call(d, n, t, at)));
                    if (to.size() == 1 && enterable(to.get(0)) && seen.add(to.get(0).decl())) {
                        next.add(to.get(0).decl());
                    }
                });
            }
            level = next;
        }
        return out;
    }

    private WebCall call(Node in, Node at, Target to, int depth) {
        boolean generated = project.generated(to.decl().source.path);
        return new WebCall(in.source.path, nameLine(at), to.name(), depth, generated);
    }

    /** Whether the walk goes on into a target: written by hand, and no constructor. */
    private boolean enterable(Target to) {
        return !project.generated(to.decl().source.path) && !to.name().startsWith("new ");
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
        Target handed = handed(n);
        if (handed != null) {
            return List.of(handed);
        }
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
        return memberTargets(n, f);
    }

    private List<Target> memberTargets(Node n, Node f) {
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
                    new Target(d, (owner == null ? uses.who(m.owner()) : owner.text) + "." + name);
            if (!out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** A function handed over by name as an argument, or as a value in an object argument. */
    private @Nullable Target handed(Node n) {
        if (!n.is("identifier", "shorthand_property_identifier") || !passed(n)) {
            return null;
        }
        String name = n.text;
        if (Scopes.local(n, name) != null || !(types.of(n) instanceof Ty.Fn)) {
            return null;
        }
        List<Target> top = top(project.top(n.source, name), false);
        return top.isEmpty() ? null : top.get(0);
    }

    /** Whether a name stands directly in a call's arguments or in an object argument. */
    private static boolean passed(Node n) {
        Node p = n.parent;
        if (p == null) {
            return false;
        }
        if (p.is("arguments")) {
            return p.parent != null && p.parent.is("call_expression", "new_expression");
        }
        Node object = null;
        if (n.is("shorthand_property_identifier") && p.is("object")) {
            object = p;
        } else if ("value".equals(n.field) && p.is("pair") && p.parent != null) {
            object = p.parent.is("object") ? p.parent : null;
        }
        if (object == null || object.parent == null || !object.parent.is("arguments")) {
            return false;
        }
        return object.parent.parent != null
                && object.parent.parent.is("call_expression", "new_expression");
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
        int last = lastLine(whole, bytes);
        int first = firstLine(whole, bytes);
        return new WebSpan(name, decl.source.path, first, last);
    }

    /** The first line, its decorators and the comments that belong to it included. */
    private static int firstLine(Node whole, byte[] bytes) {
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
        return first;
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
