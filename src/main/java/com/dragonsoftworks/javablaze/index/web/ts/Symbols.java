package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.Resolve;
import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;
import com.dragonsoftworks.javablaze.model.web.UiRoute;
import com.dragonsoftworks.javablaze.model.web.WebCall;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;
import com.dragonsoftworks.javablaze.rules.web.SignalStore;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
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
                            "(lexical_declaration (variable_declarator name: (object_pattern"
                                    + " (shorthand_property_identifier_pattern) @const)))")
                    + query(
                            "(lexical_declaration (variable_declarator name: (object_pattern"
                                    + " (pair_pattern value: (identifier) @const))))")
                    + query(
                            "(lexical_declaration (variable_declarator name: (array_pattern"
                                    + " (identifier) @const)))")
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
                    + owned("interface_declaration", "interface_body", "method_signature")
                    + objectMembers("(pair key: (property_identifier) @member)")
                    + objectMembers("(method_definition name: (_) @member)")
                    + objectMembers("(shorthand_property_identifier) @member");

    private static String query(String declaration) {
        return TOP.formatted(declaration, declaration) + " ";
    }

    /** The members of a constant object, also when a type is written behind it. */
    private static String objectMembers(String member) {
        String object = "(object %s)".formatted(member);
        String typed = "[%1$s (as_expression %1$s) (satisfies_expression %1$s)]".formatted(object);
        return query(
                "(lexical_declaration (variable_declarator name: (identifier) @owner value: [%s"
                                .formatted(typed)
                        + " (satisfies_expression (as_expression %s))]))".formatted(object));
    }

    private static String owned(String owner, String body, String member) {
        return "(%s name: (_) @owner body: (%s (%s name: (_) @member))) "
                .formatted(owner, body, member);
    }

    private final Syntax syntax;
    private final Project project;
    private final Types types;
    private final Components components;
    private final Uses uses;
    private @Nullable List<WebSymbol> declared;
    private @Nullable Set<String> listed;
    private @Nullable List<UiRoute> screens;

    public Symbols(Syntax syntax, Path root, List<String> files, List<String> tests) {
        this(syntax, new Parses(), root, files, tests);
    }

    /** As above, over what an earlier index of the same tree has parsed. */
    public Symbols(
            Syntax syntax, Parses parses, Path root, List<String> files, List<String> tests) {
        this.syntax = syntax;
        this.project =
                new Project(
                        syntax,
                        parses,
                        new Resolve(
                                syntax,
                                root,
                                Stream.concat(files.stream(), tests.stream()).toList()),
                        root,
                        files,
                        tests);
        this.types = new Types(project);
        this.components = new Components(project);
        this.uses = new Uses(project, types, components, this);
    }

    /**
     * Every top-level declaration and every member of a class, an interface, a constant object or a
     * signal store, sorted by place.
     */
    public synchronized List<WebSymbol> declared() {
        if (declared == null) {
            List<WebSymbol> base =
                    project.texts.entrySet().parallelStream()
                            .filter(e -> Project.code(e.getKey()))
                            .flatMap(e -> declaredIn(e.getKey(), e.getValue()).stream())
                            .distinct()
                            .toList();
            declared =
                    Stream.concat(base.stream(), base.stream().flatMap(this::gathered))
                            .distinct()
                            .sorted(
                                    Comparator.comparing(WebSymbol::file)
                                            .thenComparingInt(WebSymbol::line)
                                            .thenComparing(WebSymbol::name))
                            .toList();
        }
        return declared;
    }

    /** The members a signal store gathers from its features; typing all constants is slow. */
    private Stream<WebSymbol> gathered(WebSymbol d) {
        if (!"const".equals(d.kind())
                || !project.texts.get(d.file()).contains(SignalStore.STORE + "(")) {
            return Stream.of();
        }
        List<WebSymbol> out = new ArrayList<>();
        for (Node decl : project.decls(new Symbol(d.file(), d.name(), false))) {
            if (types.pattern(decl) instanceof Ty.Group g) {
                addMemberSymbols(d.name(), g.decls(), out);
            }
        }
        return out.stream();
    }

    private static void addMemberSymbols(String owner, List<Node> decls, List<WebSymbol> out) {
        for (Node m : decls) {
            Node n = Scopes.memberName(m);
            if (n == null) {
                continue;
            }
            String name = Scopes.nameText(n);
            if (!"constructor".equals(name)) {
                out.add(new WebSymbol(owner + "." + name, n.source.path, n.line, "member"));
            }
        }
    }

    private List<WebSymbol> declaredIn(String file, String text) {
        List<WebSymbol> out = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, QUERY)) {
            if (row.containsKey("member")) {
                addMember(row, file, out);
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

    private static void addMember(Map<String, WebNode> row, String file, List<WebSymbol> out) {
        WebNode member = row.get("member");
        String name = member.text();
        if (name != null && !"constructor".equals(name)) {
            String owned = row.get("owner").text() + "." + name;
            out.add(new WebSymbol(owned, file, member.line(), "member"));
        }
    }

    /** Whether a name node is a member declaration that search lists. */
    boolean listed(Node name, String member) {
        if (listed == null) {
            Set<String> keys = new HashSet<>();
            for (WebSymbol d : declared()) {
                int dot = d.name().lastIndexOf('.');
                if (dot > 0) {
                    keys.add(d.file() + "\0" + d.line() + "\0" + d.name().substring(dot + 1));
                }
            }
            listed = keys;
        }
        return listed.contains(name.source.path + "\0" + name.line + "\0" + member);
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
        Node leaf = memberAt(best, line);
        while (leaf.first() != null) {
            leaf = leaf.first();
        }
        return named(file, uses.who(leaf));
    }

    /** The member of a top-level class that starts last at or before a line, else the whole. */
    private static Node memberAt(Node top, int line) {
        Node inside = top;
        Node c = top.is("export_statement") ? top.get("declaration") : top;
        if (c != null && c.is(Scopes.CLASSES)) {
            for (Node m : Scopes.members(c)) {
                if (m.line <= line) {
                    inside = m;
                }
            }
        }
        return inside;
    }

    /** The declaration around a use; a template belongs to its component. */
    public synchronized @Nullable WebSymbol around(WebUse use) {
        return named(use.home(), use.who());
    }

    private @Nullable WebSymbol named(String file, String name) {
        for (WebSymbol d : declared()) {
            if (d.file().equals(file) && d.name().equals(name)) {
                return d;
            }
        }
        return null;
    }

    /** The screens of an Angular router, sorted by place. */
    public synchronized List<UiRoute> screens() {
        if (screens == null) {
            screens = new Screens(project, components).all();
        }
        return screens;
    }

    /** The places that use a declaration: code, tests and templates, one per place, in order. */
    public synchronized List<WebUse> uses(WebSymbol target) {
        return uses.of(target);
    }

    // ---- targets

    // regex: a name, or an owner and its member, which may be private
    private static final Pattern TARGET =
            Pattern.compile(WebSymbol.IDENTIFIER + "(\\.#?" + WebSymbol.IDENTIFIER + ")?");

    /** What a name or {@code Type.member} stands for, or nothing. */
    public synchronized List<WebSymbol> find(String target) {
        if (!TARGET.matcher(target).matches()) {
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
        for (Types.Member m : membersNamed(owner, member)) {
            Node d = m.decls().get(0);
            out.add(new WebSymbol(target, d.source.path, d.line, "member"));
        }
        return out.stream().distinct().toList();
    }

    /** The members of that name in every owner of that name. */
    List<Types.Member> membersNamed(String owner, String member) {
        return declared().stream()
                .filter(o -> o.name().equals(owner))
                .flatMap(o -> membersOf(o, member).stream())
                .toList();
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
        return new Callees(project, types, uses).walk(nodes(targets), max).calls();
    }

    /** The lines of the declarations a walk of calls enters, by depth. */
    public synchronized Map<WebSpan, Integer> entered(List<WebSymbol> targets, int max) {
        Map<WebSpan, Integer> out = new LinkedHashMap<>();
        new Callees(project, types, uses)
                .walk(nodes(targets), max)
                .reached()
                .forEach(r -> out.putIfAbsent(r.span(), r.depth()));
        return out;
    }

    /** The members of a class as written, by {@code line:name}. */
    public synchronized Map<String, Signatures.Signature> signatures(WebSymbol owner) {
        return new Signatures(project).of(owner);
    }

    /** A top-level function or constant as written; null for another kind. */
    public synchronized Signatures.@Nullable Signature signature(WebSymbol declared) {
        return new Signatures(project).top(declared);
    }

    /**
     * The declarations of a name; else, when the name is not declared elsewhere either, the classes
     * it selects or pipes.
     */
    public synchronized List<WebSymbol> meant(String name, Predicate<String> elsewhere) {
        List<WebSymbol> declared = find(name);
        return declared.isEmpty() && !name.isEmpty() && !elsewhere.test(name)
                ? selected(name)
                : declared;
    }

    /** The classes a selector or a pipe name stands for, outside test code when there are any. */
    private List<WebSymbol> selected(String name) {
        List<WebSymbol> hits =
                components.all().values().stream()
                        .filter(c -> c.pipe.equals(name) || c.selector.named(name))
                        .map(c -> named(c.decl.source.path, c.name))
                        .filter(Objects::nonNull)
                        .sorted(
                                Comparator.comparing(WebSymbol::file)
                                        .thenComparingInt(WebSymbol::line))
                        .toList();
        List<WebSymbol> main = hits.stream().filter(d -> !test(d)).toList();
        return main.isEmpty() ? hits : main;
    }

    /** The components whose template stands in that file of its own, by place. */
    public synchronized List<WebSymbol> templateOwners(String html) {
        return components.all().values().stream()
                .filter(c -> c.file.equals(html) && !c.decl.source.path.equals(html))
                .map(c -> named(c.decl.source.path, c.name))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(WebSymbol::file).thenComparingInt(WebSymbol::line))
                .toList();
    }

    /** The selector or pipe name, template and styles of an Angular class; "" when it is none. */
    public synchronized String angular(WebSymbol owner) {
        return new Signatures(project).angular(owner);
    }

    /** The lines of each declaration, its comment and decorators included. */
    public synchronized List<WebSpan> spans(WebSymbol target) {
        Callees c = new Callees(project, types, uses);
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
            for (Types.Member m : membersNamed(t.name().substring(0, dot), member)) {
                m.decls().stream()
                        .filter(d -> d.source.path.equals(t.file()) && !out.contains(d))
                        .forEach(out::add);
            }
        }
        return out;
    }
}
