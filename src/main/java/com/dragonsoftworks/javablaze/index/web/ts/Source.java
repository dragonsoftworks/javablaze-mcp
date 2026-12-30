package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One TypeScript file, or the template of a component written as TypeScript. */
final class Source {

    /** A name taken from a module; name "*" is the whole module. */
    record Import(String spec, String name) {}

    /** The file a row names: the template's own file for a template. */
    final String path;

    Node root;

    /** For a template: the line of each written line, and the component around it. */
    int @Nullable [] lines;

    @Nullable Node component;

    /** For a template: what a {@code #name} stands for. */
    final Map<String, Ty> refs = new HashMap<>();

    final Map<String, List<Node>> declared = new HashMap<>();
    final Map<String, Import> imports = new HashMap<>();

    /** Exported under a name that differs from the declaration, or from another module. */
    final Map<String, Import> exports = new HashMap<>();

    final List<String> stars = new ArrayList<>();
    @Nullable Node defaultExport;

    /** Leaves by text, built on the first ask. */
    private @Nullable Map<String, List<Node>> leaves;

    Source(String path) {
        this.path = path;
    }

    List<Node> leaves(String text) {
        if (leaves == null) {
            Map<String, List<Node>> all = new HashMap<>();
            root.walk(
                    n -> {
                        if (n.named && n.children.isEmpty() && !n.text.isEmpty()) {
                            all.computeIfAbsent(n.text, k -> new ArrayList<>()).add(n);
                        }
                    });
            leaves = all;
        }
        return leaves.getOrDefault(text, List.of());
    }

    int line(Node n) {
        return lines == null ? n.line : lines[Math.min(n.line, lines.length) - 1];
    }

    /** Reads what the file declares, imports and exports at its top. */
    void readTop() {
        for (Node s : root.children) {
            if (s.is("import_statement")) {
                readImport(s);
            } else if (s.is("export_statement")) {
                readExport(s);
            } else {
                declare(s);
            }
        }
    }

    private void declare(@Nullable Node s) {
        if (s == null) {
            return;
        }
        if (s.is("lexical_declaration", "variable_declaration")) {
            for (Node d : s.parts()) {
                Node name = d.get("name");
                if (name != null) {
                    Scopes.bound(name).forEach(b -> add(b.text, b));
                }
            }
        } else if (s.is("ambient_declaration")) {
            s.parts().forEach(this::declare);
        } else if (s.is("expression_statement")) {
            Node in = s.first();
            if (in != null && in.is("internal_module")) {
                add(in);
            }
        } else if (s.get("name") != null) {
            add(s);
        }
    }

    private void add(Node decl) {
        add(decl.get("name").text, decl);
    }

    private void add(String name, Node decl) {
        declared.computeIfAbsent(name, k -> new ArrayList<>()).add(decl);
    }

    private static @Nullable String spec(Node s) {
        Node from = s.get("source");
        return from == null ? null : from.string();
    }

    private void readImport(Node s) {
        String spec = spec(s);
        Node clause = s.of("import_clause");
        if (spec == null || clause == null) {
            return;
        }
        for (Node c : clause.parts()) {
            if (c.is("identifier")) {
                imports.put(c.text, new Import(spec, "default"));
            } else if (c.is("namespace_import")) {
                imports.put(c.first().text, new Import(spec, "*"));
            } else {
                for (Node i : c.parts()) {
                    Node name = i.get("name");
                    Node alias = i.get("alias");
                    if (name != null) {
                        imports.put((alias == null ? name : alias).text, new Import(spec, name.text));
                    }
                }
            }
        }
    }

    private void readExport(Node s) {
        String spec = spec(s);
        Node clause = s.of("export_clause");
        if (clause != null) {
            for (Node e : clause.parts()) {
                Node name = e.get("name");
                Node alias = e.get("alias");
                if (name != null) {
                    String as = alias == null ? name.text : alias.text;
                    exports.put(as, new Import(spec == null ? "" : spec, name.text));
                }
            }
        } else if (s.of("namespace_export") != null && spec != null) {
            exports.put(s.of("namespace_export").first().text, new Import(spec, "*"));
        } else if (spec != null) {
            stars.add(spec);
        } else {
            Node d = s.get("declaration");
            declare(d);
            if (s.of("default") != null) {
                defaultExport = d == null ? s.get("value") : d;
            }
        }
    }
}
