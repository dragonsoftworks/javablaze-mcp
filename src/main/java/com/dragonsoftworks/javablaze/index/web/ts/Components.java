package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The Angular components, directives and pipes of a project, and what each template uses. */
final class Components {

    /** A class Angular knows, with what its decorator says. */
    static final class Component {
        final Node decl;
        final String name;
        Selector selector = Selector.of("");
        String pipe = "";
        List<Node> imports = List.of();
        @Nullable Template template;

        /** Where the template stands: its own file, or the class's. */
        String file;

        /** The template as TypeScript, parsed on the first ask. */
        @Nullable Source written;

        @Nullable Set<Component> used;

        Component(Node decl, String name) {
            this.decl = decl;
            this.name = name;
            this.file = decl.source.path;
        }
    }

    /** The declarations, imports and exports of an Angular module. */
    private record NgModule(
            Node decl,
            @Nullable Node declarations,
            @Nullable Node imports,
            @Nullable Node exports) {}

    /** A template as written, and the line it starts at. */
    private record Text(String text, int line) {}

    private static final Set<String> KINDS = Set.of("Component", "Directive", "Pipe");

    private final Project project;
    private @Nullable Map<Node, Component> all;
    private @Nullable Map<Node, NgModule> modules;

    Components(Project project) {
        this.project = Objects.requireNonNull(project);
    }

    /** Every component, directive and pipe, by its class. */
    Map<Node, Component> all() {
        if (all == null) {
            List<String> files =
                    project.texts.entrySet().stream()
                            .filter(e ->
                                    Project.code(e.getKey())
                                            && KINDS.stream()
                                                    .anyMatch(k ->
                                                            e.getValue().contains("@" + k + "(")))
                            .map(Map.Entry::getKey)
                            .toList();
            project.warm(files);
            Map<Node, Component> out = new IdentityHashMap<>();
            for (String f : files) {
                Source s = project.source(f);
                if (s != null) {
                    s.root.walk(n -> read(n, out));
                }
            }
            all = out;
        }
        return all;
    }

    private void read(Node d, Map<Node, Component> out) {
        Node call = decoratorCall(d);
        if (call == null) {
            return;
        }
        String kind = call.get("function").text;
        if (!KINDS.contains(kind)) {
            return;
        }
        Node c = decoratedClass(d);
        if (c == null) {
            return;
        }
        Component x = new Component(c, c.textAt("name"));
        Node meta = metadata(call);
        if (meta != null) {
            describe(x, kind, meta);
        }
        out.put(c, x);
    }

    private static @Nullable Node decoratorCall(Node d) {
        Node call = d.is("decorator") ? d.first() : null;
        Node fn = call != null && call.is("call_expression") ? call.get("function") : null;
        return fn != null && (KINDS.contains(fn.text) || "NgModule".equals(fn.text)) ? call : null;
    }

    private static @Nullable Node decoratedClass(Node d) {
        Node c = d.parent.is("export_statement") ? d.parent.get("declaration") : d.parent;
        return c != null && c.is(Scopes.CLASSES) ? c : null;
    }

    private static @Nullable Node metadata(Node call) {
        List<Node> args = Types.arguments(call);
        return !args.isEmpty() && args.get(0).is("object") ? args.get(0) : null;
    }

    /** Every Angular module, by its class. */
    private Map<Node, NgModule> modules() {
        if (modules == null) {
            List<String> files =
                    project.texts.entrySet().stream()
                            .filter(e ->
                                    Project.code(e.getKey()) && e.getValue().contains("@NgModule("))
                            .map(Map.Entry::getKey)
                            .toList();
            project.warm(files);
            Map<Node, NgModule> out = new IdentityHashMap<>();
            for (String f : files) {
                Source s = project.source(f);
                if (s != null) {
                    s.root.walk(n -> readModule(n, out));
                }
            }
            modules = out;
        }
        return modules;
    }

    private void readModule(Node d, Map<Node, NgModule> out) {
        Node call = decoratorCall(d);
        if (call == null || !"NgModule".equals(call.get("function").text)) {
            return;
        }
        Node c = decoratedClass(d);
        if (c == null) {
            return;
        }
        Node declarations = null;
        Node imports = null;
        Node exports = null;
        Node meta = metadata(call);
        if (meta != null) {
            declarations = value(meta, "declarations");
            imports = value(meta, "imports");
            exports = value(meta, "exports");
        }
        out.put(c, new NgModule(c, declarations, imports, exports));
    }

    /** Takes over what the object of a decorator of this kind says. */
    private void describe(Component x, String kind, Node meta) {
        x.selector = Selector.of(Objects.requireNonNullElse(string(meta, "selector"), ""));
        String pipe = "Pipe".equals(kind) ? string(meta, "name") : null;
        x.pipe = Objects.requireNonNullElse(pipe, "");
        Node imports = value(meta, "imports");
        x.imports = imports == null ? List.of() : List.of(imports);
        template(x, meta);
    }

    static @Nullable Node value(Node object, String name) {
        List<Node> m = Scopes.members(object, name);
        return m.isEmpty() ? null : m.get(0).get("value");
    }

    private static @Nullable String string(Node object, String name) {
        List<Node> m = Scopes.members(object, name);
        return m.isEmpty() ? null : m.get(0).stringAt("value");
    }

    private void template(Component x, Node meta) {
        String url = string(meta, "templateUrl");
        Text written = url == null ? inline(meta) : external(x, url);
        Node host = value(meta, "host");
        if (written.text().isEmpty() && host == null) {
            return;
        }
        x.template = new Template(written.text(), written.line());
        if (host == null || !host.is("object")) {
            return;
        }
        if (url == null) {
            bind(x.template, host);
        } else {
            // the host stands in the class file, the template in its own: a template of its own
            Template own = new Template("", 1);
            bind(own, host);
            hosts.put(x, own);
        }
    }

    /** The template in its own file, which the component then stands in; empty when not found. */
    private Text external(Component x, String url) {
        String own = x.decl.source.path;
        String file = clean(own.substring(0, own.lastIndexOf('/') + 1) + url);
        if (!project.texts.containsKey(file)) {
            return new Text("", 1);
        }
        x.file = file;
        return new Text(project.texts.get(file), 1);
    }

    private static Text inline(Node meta) {
        Node inline = value(meta, "template");
        if (inline == null || !inline.is("string", "template_string")) {
            return new Text("", 1);
        }
        StringBuilder b = new StringBuilder();
        inline.parts().forEach(p -> b.append(p.is("template_substitution") ? "x" : p.text));
        return new Text(b.toString(), inline.line);
    }

    private static void bind(Template template, Node host) {
        for (Node m : Scopes.members(host)) {
            String v = m.stringAt("value");
            if (v != null) {
                template.host(Scopes.nameText(m.get("key")), v, m.line);
            }
        }
    }

    private final Map<Component, Template> hosts = new HashMap<>();

    private static String clean(String path) {
        List<String> out = new ArrayList<>();
        for (String p : path.split("/")) {
            if ("..".equals(p) && !out.isEmpty()) {
                out.remove(out.size() - 1);
            } else if (!".".equals(p)) {
                out.add(p);
            }
        }
        return String.join("/", out);
    }

    /** The code a component holds outside its class: its template and its host bindings. */
    List<Source> written(Component c) {
        List<Source> out = new ArrayList<>();
        if (c.template != null) {
            if (c.written == null) {
                c.written = parse(c, c.template, c.file);
            }
            out.add(c.written);
        }
        Template host = hosts.get(c);
        if (host != null) {
            out.add(parse(c, host, c.decl.source.path));
        }
        out.removeIf(s -> s.root == null);
        return out;
    }

    private Source parse(Component c, Template t, String file) {
        Source s = new Source(file);
        s.component = c.decl;
        s.lines = t.lines();
        project.build(s, "template.ts", t.written());
        for (Template.Element e : t.elements) {
            for (Template.Attribute a : e.attributes()) {
                if (a.name().startsWith("#") && a.name().length() > 1) {
                    s.refs.put(a.name().substring(1), ref(c, e));
                }
            }
        }
        for (Component u : t.pipes.isEmpty() ? Set.<Component>of() : imported(c)) {
            if (!u.pipe.isEmpty()) {
                s.pipes.put(PipeCalls.PIPE + u.pipe, u.decl);
            }
        }
        t.events.forEach((name, e) ->
                s.events.put(
                        name,
                        new Source.Event(
                                on(c, e.on()), e.name(), t.inputs.getOrDefault(e.on(), Map.of()))));
        t.contexts.forEach(
                (name, e) -> s.contexts.put(name, new Source.Context(on(c, e), t.shown(e))));
        return s;
    }

    /** The classes of the component and the directives an element of a template stands for. */
    private List<Node> on(Component c, Template.Element e) {
        return imported(c).stream().filter(u -> u.selector.matches(e)).map(u -> u.decl).toList();
    }

    private Ty ref(Component c, Template.Element e) {
        for (Component u : imported(c)) {
            if (u.selector.matches(e)) {
                return new Ty.Inst(u.decl, List.of());
            }
        }
        return Types.ext("HTMLElement");
    }

    /**
     * The classes a component sees: itself, its imports, and its module's declarations and imports.
     */
    Set<Component> imported(Component c) {
        if (c.used == null) {
            Set<Component> out = new HashSet<>();
            out.add(c);
            Set<Node> seen = new HashSet<>();
            c.imports.forEach(i -> open(i, out, 0, true, seen));
            for (NgModule m : modules().values()) {
                addModule(m, c, out, seen);
            }
            c.used = out;
        }
        return c.used;
    }

    private void addModule(NgModule m, Component c, Set<Component> out, Set<Node> seen) {
        Set<Component> declared = declared(m);
        if (!declared.contains(c)) {
            return;
        }
        out.addAll(declared);
        seen.add(m.decl());
        open(m.imports(), out, 0, true, seen);
    }

    private Set<Component> declared(NgModule m) {
        Set<Component> out = new HashSet<>();
        open(m.declarations(), out, 0, false, new HashSet<>());
        return out;
    }

    private void open(
            @Nullable Node e, Set<Component> out, int depth, boolean modules, Set<Node> seen) {
        if (e == null || depth > 8) {
            return;
        }
        if (e.is("array")) {
            e.parts().forEach(p -> open(p, out, depth + 1, modules, seen));
        } else if (e.is(
                "spread_element",
                "as_expression",
                "parenthesized_expression",
                "satisfies_expression")) {
            open(e.first(), out, depth + 1, modules, seen);
        } else if (e.is("call_expression")) {
            // forwardRef(() => X)
            List<Node> args = Types.arguments(e);
            open(args.isEmpty() ? null : args.get(0).get("body"), out, depth + 1, modules, seen);
        } else if (e.is("identifier")) {
            openName(e, out, depth, modules, seen);
        }
    }

    /** A name in {@code imports}: a class, a module, or a constant that lists more. */
    private void openName(
            Node name, Set<Component> out, int depth, boolean throughModules, Set<Node> seen) {
        Symbol s = project.top(name.source, name.text);
        for (Node d : project.decls(s)) {
            Component x = all().get(d);
            if (x != null) {
                out.add(x);
                continue;
            }
            NgModule m = modules().get(d);
            if (m != null) {
                if (throughModules && seen.add(m.decl())) {
                    open(m.exports(), out, depth + 1, true, seen);
                }
                continue;
            }
            if (d.is("identifier") && d.parent.is("variable_declarator")) {
                open(d.parent.get("value"), out, depth + 1, throughModules, seen);
            }
        }
    }
}
