package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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

    /** For a template: the class a pipe is, by the name it has in the written text. */
    final Map<String, Node> pipes = new HashMap<>();

    /** For a template: what may give an event, by the name it has in the written text. */
    final Map<String, List<Event>> events = new HashMap<>();

    /** For a template: what may give a context, by its name in the written text. */
    final Map<String, Context> contexts = new HashMap<>();

    /**
     * A class on an element whose event is bound, the name the class binds it by, and the names the
     * values of its bound inputs have in the written text.
     */
    record Event(Node on, String name, Map<String, String> inputs) {}

    /**
     * The classes on a template, the names the contexts its outlets give have in the written text,
     * the values bound to the inputs of its element, and for the row of a table the table's source.
     */
    record Context(
            List<Node> on, List<String> given, Map<String, String> inputs, @Nullable String rows) {}

    final Map<String, List<Node>> declared = new HashMap<>();
    final Map<String, Import> imports = new HashMap<>();

    /** Exported under a name that differs from the declaration, or from another module. */
    final Map<String, Import> exports = new HashMap<>();

    final List<String> stars = new ArrayList<>();
    @Nullable Node defaultExport;

    /** Leaves by text, built on the first ask. */
    private @Nullable Map<String, List<Node>> leaves;

    Source(String path) {
        this.path = Objects.requireNonNull(path);
    }

    List<Node> leaves(String text) {
        if (leaves == null) {
            Map<String, List<Node>> all = new HashMap<>();
            root.walk(n -> {
                if (n.named && n.children.isEmpty() && !n.text.isEmpty()) {
                    all.computeIfAbsent(n.text, k -> new ArrayList<>()).add(n);
                }
            });
            leaves = all;
        }
        return leaves.getOrDefault(text, List.of());
    }

    /** For a template: the value written under a name of its own. */
    @Nullable Node given(String name) {
        List<Node> found = leaves(name);
        return found.isEmpty() ? null : found.get(0).parent.get("value");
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
            s.parts().forEach(this::declareVariable);
        } else if (s.is("ambient_declaration")) {
            s.parts().forEach(this::declare);
        } else if (s.is("expression_statement")) {
            declareNamespace(s.first());
        } else if (s.get("name") != null) {
            add(s);
        }
    }

    private void declareVariable(Node declarator) {
        Node name = declarator.get("name");
        if (name != null) {
            Scopes.bound(name).forEach(b -> add(b.text, b));
        }
    }

    private void declareNamespace(@Nullable Node in) {
        if (in != null && in.is("internal_module")) {
            add(in);
        }
    }

    private void add(Node decl) {
        add(decl.get("name").text, decl);
    }

    private void add(String name, Node decl) {
        declared.computeIfAbsent(name, k -> new ArrayList<>()).add(decl);
    }

    private void readImport(Node s) {
        String spec = s.stringAt("source");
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
                c.parts().forEach(i -> readNamed(i, spec));
            }
        }
    }

    /** One {@code name} or {@code name as alias} of an import. */
    private void readNamed(Node i, String spec) {
        Node name = i.get("name");
        Node alias = i.get("alias");
        if (name != null) {
            imports.put((alias == null ? name : alias).text, new Import(spec, name.text));
        }
    }

    private void readExport(Node s) {
        String spec = s.stringAt("source");
        Node clause = s.of("export_clause");
        if (clause != null) {
            clause.parts().forEach(e -> exportNamed(e, spec));
        } else if (s.of("namespace_export") != null && spec != null) {
            exports.put(s.of("namespace_export").first().text, new Import(spec, "*"));
        } else if (spec != null) {
            stars.add(spec);
        } else {
            exportDeclaration(s);
        }
    }

    /** One {@code name} or {@code name as alias} of an export clause. */
    private void exportNamed(Node e, @Nullable String spec) {
        Node name = e.get("name");
        Node alias = e.get("alias");
        if (name != null) {
            String as = alias == null ? name.text : alias.text;
            exports.put(as, new Import(spec == null ? "" : spec, name.text));
        }
    }

    private void exportDeclaration(Node s) {
        Node d = s.get("declaration");
        declare(d);
        if (s.of("default") != null) {
            defaultExport = d == null ? s.get("value") : d;
        }
    }
}
