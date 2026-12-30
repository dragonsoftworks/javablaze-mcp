package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The members of a TypeScript class as they are written, and its Angular decorator. */
public final class Signatures {

    /** A member: what a caller needs, the doc comment before it ("" when none), and its access. */
    public record Signature(String text, String comment, boolean hidden) {}

    /** Angular calls that declare a member; the text names the kind. */
    private static final Set<String> CALLS =
            Set.of(
                    "input",
                    "input.required",
                    "model",
                    "model.required",
                    "output",
                    "signal",
                    "computed");

    private final Project project;

    Signatures(Project project) {
        this.project = Objects.requireNonNull(project);
    }

    /** The members of a class by {@code line:name}. */
    Map<String, Signature> of(WebSymbol owner) {
        Map<String, Signature> out = new HashMap<>();
        byte[] bytes = project.texts.get(owner.file()).getBytes(StandardCharsets.UTF_8);
        for (Node c : classes(owner)) {
            Scopes.members(c).forEach(m -> add(m, bytes, out));
        }
        return out;
    }

    private static void add(Node m, byte[] bytes, Map<String, Signature> out) {
        Node name = Scopes.memberName(m);
        if (name != null) {
            String text = Scopes.nameText(name);
            out.put(
                    name.line + ":" + text,
                    new Signature(text(m, text, bytes), comment(m, bytes), hidden(m)));
        }
    }

    /** Whether a member is written private or protected. */
    private static boolean hidden(Node m) {
        Node access = m.of("accessibility_modifier");
        return access != null
                && access.children.stream().anyMatch(c -> c.is("private", "protected"));
    }

    /** A top-level function or constant as written; null for a declaration of another kind. */
    @Nullable Signature top(WebSymbol d) {
        for (Node decl : project.decls(new Symbol(d.file(), d.name(), false))) {
            Signature s =
                    top(d, decl, project.texts.get(d.file()).getBytes(StandardCharsets.UTF_8));
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    private static @Nullable Signature top(WebSymbol d, Node decl, byte[] bytes) {
        if (decl.is("function_declaration", "generator_function_declaration")) {
            return new Signature(
                    callable("function", d.name(), decl, bytes), over(decl, bytes), false);
        }
        Node declarator = decl.parent;
        if (declarator == null || !declarator.is("variable_declarator")) {
            return null;
        }
        Node value = declarator.get("value");
        boolean function =
                value != null && value.is("arrow_function", "function_expression", "function");
        String text =
                function
                        ? callable("const", d.name(), value, bytes)
                        : "const " + property(declarator, d.name(), bytes);
        return new Signature(text, over(declarator.parent, bytes), false);
    }

    /** The doc comment of a top-level statement, which may stand before its export. */
    private static String over(Node statement, byte[] bytes) {
        Node outer = statement.parent;
        return comment(outer != null && outer.is("export_statement") ? outer : statement, bytes);
    }

    private List<Node> classes(WebSymbol owner) {
        return project.decls(new Symbol(owner.file(), owner.name(), false)).stream()
                .filter(d -> d.is(Scopes.CLASSES) || d.is("interface_declaration"))
                .toList();
    }

    private static String text(Node m, String name, byte[] bytes) {
        String prefix = m.of("static") == null ? "" : "static ";
        boolean method = m.is("method_definition", "abstract_method_signature", "method_signature");
        return prefix + (method ? method(m, name, bytes) : property(m, name, bytes));
    }

    private static String method(Node m, String name, byte[] bytes) {
        String kind = "method";
        if (m.of("get") != null) {
            kind = "get";
        }
        if (m.of("set") != null) {
            kind = "set";
        }
        return callable(kind, name, m, bytes);
    }

    /** {@code kind name(params): Return}; an arrow function may write one bare parameter. */
    private static String callable(String kind, String name, Node m, byte[] bytes) {
        Node params = m.get("parameters");
        Node bare = m.get("parameter");
        String list = "()";
        if (params != null) {
            list = written(params, bytes);
        } else if (bare != null) {
            list = "(" + written(bare, bytes) + ")";
        }
        String ret = type(m.get("return_type"), bytes);
        return kind + " " + name + list + (ret.isEmpty() ? "" : ": " + ret);
    }

    private static String property(Node m, String name, byte[] bytes) {
        String type = type(m.get("type"), bytes);
        Node value = m.get("value");
        String call = value == null ? "" : angularCall(value, bytes);
        if (!call.isEmpty()) {
            return declared(call, name, type, value, bytes);
        }
        String text = name + (m.of("?") == null ? "" : "?");
        if (!type.isEmpty()) {
            return text + ": " + type;
        }
        return value == null ? text : text + " = " + written(value, bytes);
    }

    /** The Angular function a value calls, or "". */
    private static String angularCall(Node value, byte[] bytes) {
        Node fn = value.is("call_expression") ? value.get("function") : null;
        String name = Optional.ofNullable(fn).map(f -> written(f, bytes)).orElse("");
        return CALLS.contains(name) ? name : "";
    }

    /** {@code input count = 3}, {@code input.required url: string}. */
    private static String declared(
            String call, String name, String type, Node value, byte[] bytes) {
        Node typeArgs = value.get("type_arguments");
        String of = type;
        if (of.isEmpty() && typeArgs != null) {
            of = String.join(", ", typeArgs.parts().stream().map(p -> written(p, bytes)).toList());
        }
        String text = call + " " + name + (of.isEmpty() ? "" : ": " + of);
        boolean initial = "input".equals(call) || "model".equals(call) || "signal".equals(call);
        List<Node> args = TyValues.arguments(value);
        return initial && !args.isEmpty() ? text + " = " + written(args.get(0), bytes) : text;
    }

    /** The type of an annotation {@code : T}, or "". */
    private static String type(@Nullable Node annotation, byte[] bytes) {
        return Optional.ofNullable(annotation)
                .map(Node::first)
                .map(n -> written(n, bytes))
                .orElse("");
    }

    /** The source of a named node on one line. */
    private static String written(Node n, byte[] bytes) {
        String s = new String(bytes, n.start, n.end - n.start, StandardCharsets.UTF_8);
        return String.join(" ", s.lines().map(String::strip).toList());
    }

    /** The doc comment that stands before a member, past its decorators. */
    private static String comment(Node m, byte[] bytes) {
        Node body = m.parent;
        if (body == null) {
            return "";
        }
        for (int i = body.children.indexOf(m) - 1; i >= 0; i--) {
            Node before = body.children.get(i);
            if (before.is("comment")) {
                String text = written(before, bytes);
                if (text.startsWith("/**")) {
                    return new String(
                            bytes, before.start, before.end - before.start, StandardCharsets.UTF_8);
                }
            } else if (!before.is("decorator")) {
                return "";
            }
        }
        return "";
    }

    /** {@code <app-x> template: a.html style: inline}; "" for a class Angular does not know. */
    String angular(WebSymbol owner) {
        for (Node c : classes(owner)) {
            for (Node d : decorators(c)) {
                String said = said(d, owner.file());
                if (!said.isEmpty()) {
                    return said;
                }
            }
        }
        return "";
    }

    /** The decorators of a class, which stand on it or on its export. */
    private static List<Node> decorators(Node c) {
        List<Node> around = new ArrayList<>(c.children);
        if (c.parent != null && c.parent.is("export_statement")) {
            around.addAll(c.parent.children);
        }
        return around.stream().filter(d -> d.is("decorator")).toList();
    }

    private static String said(Node decorator, String file) {
        Node call = decorator.first();
        if (call == null || !call.is("call_expression") || TyValues.arguments(call).isEmpty()) {
            return "";
        }
        return describe(call.textAt("function"), TyValues.arguments(call).get(0), file);
    }

    private static String describe(String kind, Node meta, String file) {
        List<String> parts = new ArrayList<>();
        if ("Pipe".equals(kind)) {
            string(meta, "name").ifPresent(n -> parts.add("pipe " + n));
        } else if ("Component".equals(kind) || "Directive".equals(kind)) {
            string(meta, "selector")
                    .ifPresent(
                            s -> parts.add(s.matches("[\\w-]+") ? "<" + s + ">" : "selector " + s));
        }
        if ("Component".equals(kind)) {
            files(meta, "templateUrl", "template", file, "template", parts);
            files(meta, "styleUrl", "styles", file, "style", parts);
        }
        return String.join("  ", parts);
    }

    /** The files a decorator names under {@code url} or {@code urls}, else inline. */
    private static void files(
            Node meta, String url, String inline, String file, String label, List<String> parts) {
        List<String> paths = new ArrayList<>();
        string(meta, url).ifPresent(u -> paths.add(beside(file, u)));
        Node list = Components.value(meta, url + "s");
        if (list != null) {
            list.parts()
                    .forEach(p -> {
                        String u = p.string();
                        if (u != null) {
                            paths.add(beside(file, u));
                        }
                    });
        }
        if (!paths.isEmpty()) {
            parts.add(label + ": " + String.join(", ", paths));
            return;
        }
        if (Components.value(meta, inline) != null) {
            parts.add(label + ": inline");
        }
    }

    private static Optional<String> string(Node meta, String name) {
        return Optional.ofNullable(Components.value(meta, name)).map(Node::string);
    }

    private static String beside(String file, String url) {
        return Path.of(file).resolveSibling(url).normalize().toString().replace('\\', '/');
    }
}
