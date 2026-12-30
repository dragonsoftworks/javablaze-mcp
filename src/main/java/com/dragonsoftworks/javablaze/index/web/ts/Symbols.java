package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.Resolve;
import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.ts.Components.Component;
import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;
import com.dragonsoftworks.javablaze.model.web.UiRoute;
import com.dragonsoftworks.javablaze.model.web.WebCall;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The TypeScript declarations of a project by name, and the places that use one. */
public final class Symbols {

    private static final String TOP = "(program %s) (program (export_statement declaration: %s))";
    private static final String QUERY =
            query("(class_declaration name: (_) @class)")
                    + query("(abstract_class_declaration name: (_) @class)")
                    + query("(interface_declaration name: (_) @type)")
                    + query("(type_alias_declaration name: (_) @type)")
                    + query("(enum_declaration name: (_) @enum)")
                    + query("(function_declaration name: (_) @function)")
                    + query("(generator_function_declaration name: (_) @function)")
                    + query("(lexical_declaration (variable_declarator name: (identifier) @const))")
                    + query(
                            "(ambient_declaration (lexical_declaration (variable_declarator name:"
                                    + " (identifier) @const)))")
                    + owned("class_declaration", "class_body", "public_field_definition")
                    + owned("class_declaration", "class_body", "method_definition")
                    + owned("class_declaration", "class_body", "abstract_method_signature")
                    + owned("abstract_class_declaration", "class_body", "public_field_definition")
                    + owned("abstract_class_declaration", "class_body", "method_definition")
                    + owned("abstract_class_declaration", "class_body", "abstract_method_signature")
                    + owned("interface_declaration", "interface_body", "property_signature")
                    + owned("interface_declaration", "interface_body", "method_signature");

    private static String query(String declaration) {
        return TOP.formatted(declaration, declaration) + " ";
    }

    private static String owned(String owner, String body, String member) {
        return "(%s name: (_) @owner body: (%s (%s name: (_) @member))) "
                .formatted(owner, body, member);
    }

    private final Syntax syntax;
    private final Project project;
    private final Types types;
    private final Components components;
    private @Nullable List<WebSymbol> declared;
    private @Nullable List<UiRoute> screens;

    public Symbols(Syntax syntax, Path root, List<String> files, List<String> tests) {
        this.syntax = syntax;
        this.project =
                new Project(
                        syntax,
                        new Resolve(
                                syntax,
                                root,
                                Stream.concat(files.stream(), tests.stream()).toList()),
                        root,
                        files,
                        tests);
        this.types = new Types(project);
        this.components = new Components(project, types);
    }

    /** Every top-level declaration and every member of a class or interface, sorted by place. */
    public synchronized List<WebSymbol> declared() {
        if (declared == null) {
            declared =
                    project.texts.entrySet().parallelStream()
                            .filter(e -> Project.code(e.getKey()))
                            .flatMap(e -> declaredIn(e.getKey(), e.getValue()).stream())
                            .distinct()
                            .sorted(
                                    Comparator.comparing(WebSymbol::file)
                                            .thenComparingInt(WebSymbol::line)
                                            .thenComparing(WebSymbol::name))
                            .toList();
        }
        return declared;
    }

    private List<WebSymbol> declaredIn(String file, String text) {
        List<WebSymbol> out = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, QUERY)) {
            WebNode member = row.get("member");
            if (member != null) {
                String name = member.text();
                if (name != null && !name.equals("constructor")) {
                    out.add(
                            new WebSymbol(
                                    row.get("owner").text() + "." + name,
                                    file,
                                    member.line(),
                                    "member"));
                }
                continue;
            }
            row.forEach((kind, n) -> {
                if (n.text() != null) {
                    out.add(new WebSymbol(n.text(), file, n.line(), kind));
                }
            });
        }
        return out;
    }

    /** Whether a declaration stands in test code. */
    public boolean test(WebSymbol d) {
        return project.test(d.file());
    }

    /** Whether a client generator wrote the file of a declaration. */
    public boolean generated(WebSymbol d) {
        return project.generated(d.file());
    }

    /**
     * The declaration around a line of a web file: the member of a class, else the top-level name.
     */
    public synchronized @Nullable WebSymbol around(String file, int line) {
        Source s =
                project.texts.containsKey(file) && Project.code(file) && !project.generated(file)
                        ? project.source(file)
                        : null;
        if (s == null) {
            return null;
        }
        Node best = null;
        for (Node top : s.root.children) {
            if (top.line <= line && !top.is("import_statement", "comment")) {
                best = top;
            }
        }
        if (best == null) {
            return null;
        }
        Node inside = best;
        Node c = best.is("export_statement") ? best.get("declaration") : best;
        if (c != null && c.is(Scopes.CLASSES)) {
            for (Node m : Scopes.members(c)) {
                if (m.line <= line) {
                    inside = m;
                }
            }
        }
        Node leaf = inside;
        while (leaf.first() != null) {
            leaf = leaf.first();
        }
        return named(file, who(leaf));
    }

    /** The declaration around a use; a template belongs to its component. */
    public synchronized @Nullable WebSymbol around(WebUse use) {
        return use.template()
                ? declared().stream()
                        .filter(d -> d.kind().equals("class") && d.name().equals(use.who()))
                        .findFirst()
                        .orElse(null)
                : named(use.file(), use.who());
    }

    private @Nullable WebSymbol named(String file, String name) {
        return declared().stream()
                .filter(d -> d.file().equals(file) && d.name().equals(name))
                .findFirst()
                .orElse(null);
    }

    /** The screens of an Angular router, sorted by place. */
    public synchronized List<UiRoute> screens() {
        if (screens == null) {
            screens = new Screens(project).all();
        }
        return screens;
    }

    // ---- targets

    /** What a name or {@code Type.member} stands for, or nothing. */
    public synchronized List<WebSymbol> find(String target) {
        if (!target.matches("[\\w$]+(\\.#?[\\w$]+)?")) {
            return List.of();
        }
        List<WebSymbol> hits = declared().stream().filter(d -> d.name().equals(target)).toList();
        List<WebSymbol> main = hits.stream().filter(d -> !test(d)).toList();
        hits = main.isEmpty() ? hits : main;
        return hits.isEmpty() && target.contains(".") ? inherited(target) : hits;
    }

    /** {@code Type.member} where the member stands in a supertype, an alias or an object. */
    private List<WebSymbol> inherited(String target) {
        String owner = target.substring(0, target.indexOf('.'));
        String member = target.substring(target.indexOf('.') + 1);
        List<WebSymbol> out = new ArrayList<>();
        for (WebSymbol o : declared()) {
            if (o.name().equals(owner)) {
                for (Types.Member m : membersOf(o, member)) {
                    Node d = m.decls().get(0);
                    out.add(new WebSymbol(target, d.source.path, d.line, "member"));
                }
            }
        }
        return out.stream().distinct().toList();
    }

    private List<Types.Member> membersOf(WebSymbol owner, String member) {
        List<Types.Member> out = new ArrayList<>();
        for (Node d : project.decls(new Symbol(owner.file(), owner.name(), false))) {
            Ty t =
                    d.is(Scopes.CLASSES) || d.is("interface_declaration", "enum_declaration")
                            ? new Ty.Inst(d, List.of())
                            : d.is("type_alias_declaration")
                                    ? types.type(d.get("value"), Map.of())
                                    : types.pattern(d);
            out.addAll(types.members(t, member));
        }
        return out;
    }

    /** What the code of declarations calls, and what that calls, down to a depth. */
    public synchronized List<WebCall> calls(List<WebSymbol> targets, int max) {
        return new Callees(project, types).walk(nodes(targets), max).calls();
    }

    /** The lines of the declarations a walk of calls enters, by depth. */
    public synchronized Map<WebSpan, Integer> entered(List<WebSymbol> targets, int max) {
        Map<WebSpan, Integer> out = new LinkedHashMap<>();
        new Callees(project, types)
                .walk(nodes(targets), max)
                .reached()
                .forEach(r -> out.putIfAbsent(r.span(), r.depth()));
        return out;
    }

    /** The lines of each declaration, its comment and decorators included. */
    public synchronized List<WebSpan> spans(WebSymbol target) {
        Callees c = new Callees(project, types);
        return nodes(List.of(target)).stream().map(n -> c.span(target.name(), n)).toList();
    }

    private List<Node> nodes(List<WebSymbol> targets) {
        List<Node> out = new ArrayList<>();
        for (WebSymbol t : targets) {
            int dot = t.name().indexOf('.');
            if (dot < 0) {
                project.decls(new Symbol(t.file(), t.name(), false)).stream()
                        .map(Callees::declaration)
                        .forEach(out::add);
                continue;
            }
            String member = t.name().substring(dot + 1);
            for (WebSymbol o : declared()) {
                if (o.name().equals(t.name().substring(0, dot))) {
                    for (Types.Member m : membersOf(o, member)) {
                        m.decls().stream()
                                .filter(d -> d.source.path.equals(t.file()) && !out.contains(d))
                                .forEach(out::add);
                    }
                }
            }
        }
        return out;
    }

    // ---- uses

    /** The places that use a declaration: code, tests and templates, one per place, in order. */
    public synchronized List<WebUse> uses(WebSymbol target) {
        Set<WebUse> out = new LinkedHashSet<>();
        int dot = target.name().indexOf('.');
        if (dot < 0) {
            nameUses(target, out);
        } else {
            memberUses(
                    target, target.name().substring(0, dot), target.name().substring(dot + 1), out);
        }
        List<WebUse> sorted = new ArrayList<>(out);
        sorted.sort(
                Comparator.comparing(WebUse::test)
                        .thenComparing(WebUse::file)
                        .thenComparingInt(WebUse::line)
                        .thenComparing(WebUse::who));
        return sorted;
    }

    private List<Source> holding(String word) {
        List<String> files =
                project.texts.entrySet().stream()
                        .filter(e ->
                                Project.code(e.getKey())
                                        && e.getValue().contains(word)
                                        && !project.generated(e.getKey()))
                        .map(Map.Entry::getKey)
                        .toList();
        project.warm(files);
        List<Source> out = new ArrayList<>();
        for (String f : files) {
            Source s = project.source(f);
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    /** A name and the names some {@code export { name as other }} gives it. */
    private Set<String> exportedAs(String name) {
        Set<String> out = new TreeSet<>(Set.of(name));
        // regex: a text test; every name found is resolved after
        Pattern as = Pattern.compile("\\b" + Pattern.quote(name) + "\\s+as\\s+(\\w+)");
        project.texts.forEach((file, text) -> {
            if (Project.code(file) && text.contains(name)) {
                as.matcher(text)
                        .results()
                        .map(m -> m.group(1))
                        .filter(n -> !n.equals("const"))
                        .forEach(out::add);
            }
        });
        return out;
    }

    private void nameUses(WebSymbol target, Set<WebUse> out) {
        Symbol wanted = new Symbol(target.file(), target.name(), false);
        Set<String> names = exportedAs(target.name());
        Set<Source> files = new LinkedHashSet<>();
        names.forEach(n -> files.addAll(holding(n)));
        for (Source s : files) {
            Set<String> locals = new HashSet<>();
            if (!s.declared.containsKey(target.name())
                    && !s.imports.containsKey(target.name())
                    && wanted.equals(project.top(s, target.name()))) {
                locals.add(target.name());
            }
            if (s.declared.containsKey(target.name()) && s.path.equals(target.file())) {
                locals.add(target.name());
            }
            s.imports.forEach((local, i) -> {
                boolean may = names.contains(i.name()) || i.name().equals("default");
                if (may && wanted.equals(project.top(s, local))) {
                    locals.add(local);
                }
            });
            for (String local : locals) {
                for (Node n : s.leaves(local)) {
                    if (standsFor(n)) {
                        add(n, out);
                    }
                }
            }
            for (Node n : s.leaves(target.name())) {
                if (wanted.equals(viaModule(n))) {
                    add(n, out);
                }
            }
        }
        for (Node d : project.decls(wanted)) {
            Component c = d.is(Scopes.CLASSES) ? components.all().get(d) : null;
            if (c != null) {
                templateUses(c, out);
            }
        }
    }

    /** Whether a leaf is a use of the top-level name it spells. */
    private static boolean standsFor(Node n) {
        if (!n.is("identifier", "type_identifier", "shorthand_property_identifier")) {
            return false;
        }
        Node p = n.parent;
        boolean declares =
                "name".equals(n.field)
                        && (p.kind.endsWith("_declaration")
                                || p.is(
                                        "variable_declarator",
                                        "function_signature",
                                        "type_parameter"));
        if (declares || Scopes.around(n, "import_statement", "export_clause") != null) {
            return false;
        }
        if (p.is("nested_type_identifier") && "name".equals(n.field)) {
            return false;
        }
        return Scopes.local(n, n.text) == null;
    }

    /** The declaration a member of a whole file stands for: {@code api.X}, {@code (m) => m.X}. */
    private @Nullable Symbol viaModule(Node n) {
        Node p = n.parent;
        if (p == null) {
            return null;
        }
        if (p.is("nested_type_identifier") && "name".equals(n.field) && p.get("module") != null) {
            Symbol m = project.top(n.source, p.get("module").text);
            return m != null && !m.library() && "*".equals(m.name())
                    ? project.export(m.file(), n.text)
                    : null;
        }
        Ty on = null;
        if (p.is("member_expression") && "property".equals(n.field)) {
            on = types.of(p.get("object"));
        } else if (n.is("shorthand_property_identifier_pattern")) {
            on = types.pattern(p.is("object_pattern") ? p : p.parent);
        } else if (p.is("pair_pattern") && "key".equals(n.field)) {
            on = types.pattern(p.parent);
        }
        return on instanceof Ty.Module m ? project.export(m.file(), n.text) : null;
    }

    private void templateUses(Component target, Set<WebUse> out) {
        for (Component c : components.all().values()) {
            if (c.template == null || !components.imported(c).contains(target)) {
                continue;
            }
            boolean test = project.test(c.decl.source.path);
            for (Template.Element e : c.template.elements) {
                if (target.selector.matches(e)) {
                    out.add(new WebUse(c.file, e.line(), c.name, test, true));
                }
            }
            for (Template.Pipe p : c.template.pipes) {
                if (p.name().equals(target.pipe)) {
                    out.add(new WebUse(c.file, p.line(), c.name, test, true));
                }
            }
        }
    }

    // ---- members

    private void memberUses(WebSymbol target, String owner, String name, Set<WebUse> out) {
        Set<Node> owners = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Node> decls = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (WebSymbol o : declared()) {
            if (o.name().equals(owner)) {
                for (Types.Member m : membersOf(o, name)) {
                    Node d = m.decls().get(0);
                    if (d.source.path.equals(target.file())) {
                        owners.add(m.owner());
                        decls.addAll(m.decls());
                    }
                }
            }
        }
        if (owners.isEmpty()) {
            return;
        }
        List<Source> all = new ArrayList<>(holding(name));
        for (Component c : components.all().values()) {
            if (c.template != null) {
                all.addAll(holds(c, name) ? components.written(c) : List.of());
            }
        }
        for (Source s : all) {
            for (Node n : s.leaves(name)) {
                if (!isDeclaration(n) && reaches(n, name, owners, decls)) {
                    add(n, out);
                }
            }
        }
        Set<String> bound = boundAs(name, decls);
        for (Component c : components.all().values()) {
            for (Node o : owners) {
                if (c.decl == o || above(c.decl, o, 0)) {
                    inputs(c, bound, out);
                }
            }
        }
    }

    private boolean holds(Component c, String name) {
        return project.texts.getOrDefault(c.file, "").contains(name)
                || project.texts.getOrDefault(c.decl.source.path, "").contains(name);
    }

    private static boolean isDeclaration(Node n) {
        Node p = n.parent;
        return "name".equals(n.field)
                && p.is(
                        "public_field_definition",
                        "method_definition",
                        "method_signature",
                        "property_signature",
                        "abstract_method_signature",
                        "enum_assignment")
                && !(p.parent != null && p.parent.is("object"));
    }

    private boolean reaches(Node n, String name, Set<Node> owners, Set<Node> decls) {
        Node p = n.parent;
        if (p == null) {
            return false;
        }
        Ty on = null;
        if (p.is("member_expression") && "property".equals(n.field)) {
            on = types.of(p.get("object"));
        } else if (n.is("shorthand_property_identifier_pattern")) {
            on = types.pattern(p.is("object_pattern") ? p : p.parent);
        } else if (p.is("pair_pattern") && "key".equals(n.field)) {
            on = types.pattern(p.parent);
        } else if (p.is("pair", "method_definition") && p.parent.is("object")
                || n.is("shorthand_property_identifier")) {
            on = types.expected(n.is("shorthand_property_identifier") ? p : p.parent);
        } else if (n.is("identifier") && !isBinding(n)) {
            Node local = Scopes.local(n, name);
            if (local != null) {
                // a parameter that is a property too
                return decls.stream()
                        .anyMatch(d ->
                                d.is("required_parameter", "optional_parameter")
                                        && local.parent == d);
            }
            if (n.source.component != null) {
                on = new Ty.Inst(n.source.component, List.of());
            }
        }
        for (Types.Member m : types.members(on, name)) {
            if (owners.contains(m.owner()) || related(m.owner(), name, owners)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBinding(Node n) {
        return "name".equals(n.field) && n.parent.is("variable_declarator")
                || "pattern".equals(n.field);
    }

    /**
     * Whether one of the owners stands above or below another type that declares the same member.
     */
    private boolean related(Node found, String name, Set<Node> owners) {
        for (Node o : owners) {
            if (above(found, o, 0) || above(o, found, 0)) {
                return true;
            }
        }
        return false;
    }

    private boolean above(Node low, Node high, int depth) {
        if (depth > 8 || low.is("object", "object_type", "enum_declaration")) {
            return false;
        }
        for (Types.Base b : types.bases(low, Map.of(), true)) {
            if (b.decl() == high || above(b.decl(), high, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The attribute names that bind a member: its alias or its name, and the change event of a
     * model.
     */
    private static Set<String> boundAs(String name, Set<Node> decls) {
        Set<String> out = new HashSet<>();
        for (Node d : decls) {
            Node call = d.get("value");
            String maker = "";
            String as = null;
            if (call != null && call.is("call_expression")) {
                Node f = call.get("function");
                maker = f.is("member_expression") ? f.get("object").text : f.text;
                for (Node a : Types.arguments(call)) {
                    Node alias = a.is("object") ? Components.value(a, "alias") : null;
                    as = alias == null ? as : alias.string();
                }
            }
            for (Node deco : d.children) {
                Node in = deco.is("decorator") ? deco.first() : null;
                if (in != null
                        && in.is("call_expression")
                        && in.get("function").text.matches("Input|Output")) {
                    maker = "input";
                    List<Node> args = Types.arguments(in);
                    as = args.isEmpty() ? as : args.get(0).string();
                }
            }
            if (Set.of("input", "output", "model", "outputFromObservable").contains(maker)) {
                String bound = as == null ? name : as;
                out.add(bound);
                if (maker.equals("model")) {
                    out.add(bound + "Change");
                }
            }
        }
        return out;
    }

    /** The templates that bind an input, output or model of a component. */
    private void inputs(Component target, Set<String> bound, Set<WebUse> out) {
        for (Component c : components.all().values()) {
            if (c.template == null || !components.imported(c).contains(target)) {
                continue;
            }
            for (Template.Element e : c.template.elements) {
                for (Template.Attribute a : e.attributes()) {
                    String plain = Selector.plain(a.name());
                    if (bound.contains(plain) && target.selector.matches(e)) {
                        out.add(
                                new WebUse(
                                        c.file,
                                        a.line(),
                                        c.name,
                                        project.test(c.decl.source.path),
                                        true));
                    }
                }
            }
        }
    }

    // ---- rows

    private void add(Node n, Set<WebUse> out) {
        Source s = n.source;
        boolean template = s.component != null;
        String owner = template ? s.component.source.path : s.path;
        out.add(new WebUse(s.path, s.line(n), who(n), project.test(owner), template));
    }

    /** The class member or top-level declaration around a node, or the file's name. */
    static String who(Node n) {
        if (n.source.component != null) {
            Node name = n.source.component.get("name");
            return name == null ? "" : name.text;
        }
        String member = "";
        String top = "";
        for (Node p = n; p != null; p = p.parent) {
            Node name = p.get("name");
            boolean inClass = p.parent != null && p.parent.is("class_body", "interface_body");
            if (inClass && name != null) {
                member = Scopes.nameText(name);
            } else if (p.is("variable_declarator")
                    && name != null
                    && name.is("identifier")
                    && topLevel(p.parent)) {
                top = name.text;
            } else if (name != null && topLevel(p) && !p.is("variable_declarator")) {
                top = name.text;
            }
        }
        if (top.isEmpty()) {
            String f = n.source.path;
            return f.substring(f.lastIndexOf('/') + 1);
        }
        return member.isEmpty() ? top : top + "." + member;
    }

    private static boolean topLevel(Node n) {
        Node p = n.parent;
        return p != null
                && (p.parent == null || (p.is("export_statement") && p.parent.parent == null));
    }
}
