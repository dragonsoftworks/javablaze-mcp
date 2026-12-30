package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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

    private static final Set<String> KINDS = Set.of("Component", "Directive", "Pipe");

    private final Project project;
    private final Types types;
    private @Nullable Map<Node, Component> all;

    Components(Project project, Types types) {
        this.project = project;
        this.types = types;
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
        Node call = d.is("decorator") ? d.first() : null;
        Node fn = call != null && call.is("call_expression") ? call.get("function") : null;
        if (fn == null || !KINDS.contains(fn.text)) {
            return;
        }
        Node c = d.parent.is("export_statement") ? d.parent.get("declaration") : d.parent;
        if (c == null || !c.is(Scopes.CLASSES)) {
            return;
        }
        Component x = new Component(c, c.get("name") == null ? "" : c.get("name").text);
        List<Node> args = Types.arguments(call);
        Node meta = args.isEmpty() ? null : args.get(0);
        if (meta != null && meta.is("object")) {
            String selector = string(meta, "selector");
            x.selector = Selector.of(selector == null ? "" : selector);
            String pipe = string(meta, "name");
            x.pipe = pipe == null || !fn.text.equals("Pipe") ? "" : pipe;
            Node imports = value(meta, "imports");
            x.imports = imports == null ? List.of() : List.of(imports);
            template(x, meta);
        }
        out.put(c, x);
    }

    static @Nullable Node value(Node object, String name) {
        List<Node> m = Scopes.members(object, name);
        return m.isEmpty() ? null : m.get(0).get("value");
    }

    private static @Nullable String string(Node object, String name) {
        Node v = value(object, name);
        return v == null ? null : v.string();
    }

    private void template(Component x, Node meta) {
        String text = "";
        int line = 1;
        String url = string(meta, "templateUrl");
        Node inline = value(meta, "template");
        if (url != null) {
            String own = x.decl.source.path;
            String file = clean(own.substring(0, own.lastIndexOf('/') + 1) + url);
            if (project.texts.containsKey(file)) {
                x.file = file;
                text = project.texts.get(file);
            }
        } else if (inline != null && inline.is("string", "template_string")) {
            StringBuilder b = new StringBuilder();
            inline.parts().forEach(p -> b.append(p.is("template_substitution") ? "x" : p.text));
            text = b.toString();
            line = inline.line;
        }
        Node host = value(meta, "host");
        if (text.isEmpty() && host == null) {
            return;
        }
        x.template = new Template(text, line);
        if (host != null && host.is("object") && url == null) {
            for (Node m : Scopes.members(host)) {
                String v = m.get("value") == null ? null : m.get("value").string();
                if (v != null) {
                    x.template.host(Scopes.nameText(m.get("key")), v, m.line);
                }
            }
        } else if (host != null && host.is("object")) {
            // the host stands in the class file, the template in its own: a template of its own
            Template t = new Template("", 1);
            for (Node m : Scopes.members(host)) {
                String v = m.get("value") == null ? null : m.get("value").string();
                if (v != null) {
                    t.host(Scopes.nameText(m.get("key")), v, m.line);
                }
            }
            hosts.put(x, t);
        }
    }

    private final Map<Component, Template> hosts = new HashMap<>();

    private static String clean(String path) {
        List<String> out = new ArrayList<>();
        for (String p : path.split("/")) {
            if (p.equals("..") && !out.isEmpty()) {
                out.remove(out.size() - 1);
            } else if (!p.equals(".")) {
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
        return s;
    }

    private Ty ref(Component c, Template.Element e) {
        for (Component u : imported(c)) {
            if (u.selector.matches(e)) {
                return new Ty.Inst(u.decl, List.of());
            }
        }
        return Types.ext("HTMLElement");
    }

    /** The classes a component imports, arrays of classes opened. */
    Set<Component> imported(Component c) {
        if (c.used == null) {
            Set<Component> out = new HashSet<>();
            c.imports.forEach(i -> open(i, out, 0));
            c.used = out;
        }
        return c.used;
    }

    private void open(@Nullable Node e, Set<Component> out, int depth) {
        if (e == null || depth > 8) {
            return;
        }
        if (e.is("array")) {
            e.parts().forEach(p -> open(p, out, depth + 1));
        } else if (e.is(
                "spread_element",
                "as_expression",
                "parenthesized_expression",
                "satisfies_expression")) {
            open(e.first(), out, depth + 1);
        } else if (e.is("call_expression")) {
            // forwardRef(() => X)
            List<Node> args = Types.arguments(e);
            open(args.isEmpty() ? null : args.get(0).get("body"), out, depth + 1);
        } else if (e.is("identifier")) {
            Symbol s = project.top(e.source, e.text);
            for (Node d : project.decls(s)) {
                Component x = all().get(d);
                if (x != null) {
                    out.add(x);
                } else if (d.is("identifier") && d.parent.is("variable_declarator")) {
                    open(d.parent.get("value"), out, depth + 1);
                }
            }
        }
    }
}
