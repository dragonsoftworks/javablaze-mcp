package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.Resolve;
import com.dragonsoftworks.javablaze.index.web.ts.Components.Component;
import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The places that use a declaration: code, tests and templates. */
final class Uses {

    private final Project project;
    private final Types types;
    private final Components components;
    private final Symbols symbols;
    private @Nullable Map<String, Set<String>> renamed;
    private @Nullable Map<String, Set<String>> references;

    Uses(Project project, Types types, Components components, Symbols symbols) {
        this.project = Objects.requireNonNull(project);
        this.types = Objects.requireNonNull(types);
        this.components = Objects.requireNonNull(components);
        this.symbols = Objects.requireNonNull(symbols);
    }

    /** The places that use a declaration, one per place, in order. */
    List<WebUse> of(WebSymbol target) {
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

    // regex: a text test; every name found is resolved after
    private static final Pattern RENAMED =
            Pattern.compile(
                    "(?<!"
                            + WebSymbol.IDENTIFIER_PART
                            + ")("
                            + WebSymbol.IDENTIFIER
                            + ")\\s+as\\s+(?=("
                            + WebSymbol.IDENTIFIER
                            + "))");

    /** A name and the names some {@code export { name as other }} gives it. */
    private Set<String> exportedAs(String name) {
        if (renamed == null) {
            renamed = renamed();
        }
        Set<String> out = new TreeSet<>(Set.of(name));
        out.addAll(renamed.getOrDefault(name, Set.of()));
        return out;
    }

    /** The other names each name is given with {@code as}, in all code. */
    private Map<String, Set<String>> renamed() {
        Map<String, Set<String>> out = new HashMap<>();
        project.texts.forEach((file, text) -> {
            if (Project.code(file)) {
                RENAMED.matcher(text)
                        .results()
                        .filter(m -> !"const".equals(m.group(2)))
                        .forEach(m ->
                                out.computeIfAbsent(m.group(1), k -> new HashSet<>())
                                        .add(m.group(2)));
            }
        });
        return out;
    }

    private static final Pattern MODULE_SPEC =
            Pattern.compile("\\b(?:from|import)\\s*\\(?\\s*['\"]([^'\"]+)['\"]");

    private void nameUses(WebSymbol target, Set<WebUse> out) {
        Symbol wanted = new Symbol(target.file(), target.name(), false);
        Set<String> names = exportedAs(target.name());
        Set<Source> files = new LinkedHashSet<>();
        names.forEach(n -> files.addAll(holding(n)));
        // importers name a default export as they like; any other name stands in their text
        boolean byDefault = wanted.equals(project.export(target.file(), "default"));
        if (names.contains("default") || byDefault) {
            files.addAll(importing(target.file()));
        }
        for (Source s : files) {
            useLeaves(s, localNames(s, target, wanted), out);
            names.forEach(n -> moduleUses(s, n, wanted, out));
            if (byDefault) {
                moduleUses(s, "default", wanted, out);
            }
        }
        if (byDefault) {
            lazyImports(files, target.file(), out);
        }
        for (Node d : project.decls(wanted)) {
            Component c = d.is(Scopes.CLASSES) ? components.all().get(d) : null;
            if (c != null) {
                templateUses(c, out);
            }
        }
    }

    /** Where a file reads the wanted declaration off a whole module by this name. */
    private void moduleUses(Source s, String name, Symbol wanted, Set<WebUse> out) {
        for (Node n : s.leaves(name)) {
            if (wanted.equals(viaModule(n))) {
                add(n, out);
            }
        }
    }

    /** The {@code () => import('./x')} handed to a lazy loader, which takes the default export. */
    private void lazyImports(Set<Source> files, String module, Set<WebUse> out) {
        for (Source s : files) {
            s.root.walk(n -> {
                if (handedOff(n) && loads(n, module)) {
                    add(n, out);
                }
            });
        }
    }

    private static boolean handedOff(Node call) {
        Node f = call.get("function");
        return f != null
                && f.is("import")
                && ("body".equals(call.field) && call.parent.is("arrow_function")
                        || call.parent.is("return_statement"));
    }

    private boolean loads(Node call, String module) {
        return types.of(call) instanceof Ty.Ext e
                && e.arg(0) instanceof Ty.Module m
                && m.file().equals(module);
    }

    /** Files that import or re-export the module, or a barrel passing it on. */
    private Set<Source> importing(String targetFile) {
        if (references == null) {
            references = references();
        }
        Map<String, Set<String>> refs = references;
        Set<Source> out = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>(Set.of(targetFile));
        Set<String> frontier = new HashSet<>(Set.of(targetFile));
        for (int depth = 0; depth <= Resolve.BARREL_DEPTH && !frontier.isEmpty(); depth++) {
            frontier = nextImporters(frontier, refs, seen, out);
        }
        return out;
    }

    private Set<String> nextImporters(
            Set<String> frontier,
            Map<String, Set<String>> refs,
            Set<String> seen,
            Set<Source> out) {
        Set<String> next = new HashSet<>();
        for (String mod : frontier) {
            for (String file : refs.getOrDefault(mod, Set.of())) {
                addImporter(file, mod, seen, out, next);
            }
        }
        return next;
    }

    private void addImporter(
            String file, String mod, Set<String> seen, Set<Source> out, Set<String> next) {
        Source s = project.source(file);
        if (s == null) {
            return;
        }
        out.add(s);
        if (passesOn(s, mod) && seen.add(file)) {
            next.add(file);
        }
    }

    /** The files whose imports or re-exports resolve to each module file. */
    private Map<String, Set<String>> references() {
        Map<String, Set<String>> out = new HashMap<>();
        for (Map.Entry<String, String> e : project.texts.entrySet()) {
            String file = e.getKey();
            if (!Project.code(file) || project.generated(file)) {
                continue;
            }
            Matcher m = MODULE_SPEC.matcher(e.getValue());
            while (m.find()) {
                Symbol mod = project.module(file, m.group(1));
                if (mod != null) {
                    out.computeIfAbsent(mod.file(), k -> new LinkedHashSet<>()).add(file);
                }
            }
        }
        return out;
    }

    private boolean passesOn(Source s, String moduleFile) {
        for (String star : s.stars) {
            Symbol m = project.module(s.path, star);
            if (m != null && m.file().equals(moduleFile)) {
                return true;
            }
        }
        for (Source.Import i : s.exports.values()) {
            if (!i.spec().isEmpty()) {
                Symbol m = project.module(s.path, i.spec());
                if (m != null && m.file().equals(moduleFile)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void useLeaves(Source s, Set<String> locals, Set<WebUse> out) {
        for (String local : locals) {
            for (Node n : s.leaves(local)) {
                if (standsFor(n)) {
                    add(n, out);
                }
            }
        }
    }

    /** The names a file uses the wanted declaration by. */
    private Set<String> localNames(Source s, WebSymbol target, Symbol wanted) {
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
            if (wanted.equals(project.top(s, local))) {
                locals.add(local);
            }
        });
        return locals;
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
        Node pattern = Scopes.around(n, "object_pattern", "array_pattern");
        boolean bound = pattern != null && Scopes.bound(pattern).contains(n);
        if (declares || bound || Scopes.around(n, "import_statement", "export_clause") != null) {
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
        Ty on = takenApart(n) ? readFrom(n) : null;
        return on instanceof Ty.Module m ? project.export(m.file(), n.text) : null;
    }

    private void templateUses(Component target, Set<WebUse> out) {
        for (Component c : components.all().values()) {
            if (c.template == null || !components.imported(c).contains(target)) {
                continue;
            }
            String home = c.decl.source.path;
            boolean test = project.test(home);
            for (Template.Element e : c.template.elements) {
                if (target.selector.matches(e)) {
                    out.add(new WebUse(c.file, e.line(), c.name, home, test, true));
                }
            }
            pipeUses(target, c, out);
        }
    }

    /** The places where the template of a component uses a pipe. */
    private void pipeUses(Component pipe, Component in, Set<WebUse> out) {
        String home = in.decl.source.path;
        for (Template.Pipe p : in.template.pipes) {
            if (p.name().equals(pipe.pipe)) {
                out.add(new WebUse(in.file, p.line(), in.name, home, project.test(home), true));
            }
        }
    }

    // ---- members

    private void memberUses(WebSymbol target, String owner, String name, Set<WebUse> out) {
        Set<Node> owners = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Node> decls = Collections.newSetFromMap(new IdentityHashMap<>());
        declaring(target, owner, name, owners, decls);
        if (owners.isEmpty()) {
            return;
        }
        for (Source s : mentioning(name)) {
            for (Node leaf : s.leaves(name)) {
                Node n = spelled(leaf);
                if (!isDeclaration(n) && reaches(n, name, owners, decls)) {
                    add(n, out);
                }
            }
        }
        bindingUses(owners, Bindings.names(name, decls), out);
        if ("transform".equals(name)) {
            transformUses(owners, out);
        }
    }

    /** A name as it stands in the tree: a text that is all of a string stands for the string. */
    private static Node spelled(Node leaf) {
        return leaf.is("string_fragment") && leaf.parent.parts().size() == 1 ? leaf.parent : leaf;
    }

    /** The templates that call the method of a pipe by the name of the pipe. */
    private void transformUses(Set<Node> owners, Set<WebUse> out) {
        for (Component pipe : components.all().values()) {
            if (pipe.pipe.isEmpty() || !owners.contains(pipe.decl)) {
                continue;
            }
            for (Component c : components.all().values()) {
                if (c.template != null && components.imported(c).contains(pipe)) {
                    pipeUses(pipe, c, out);
                }
            }
        }
    }

    /** The template bindings of the components that have the member. */
    private void bindingUses(Set<Node> owners, Set<String> bound, Set<WebUse> out) {
        for (Component c : components.all().values()) {
            for (Node o : owners) {
                if (c.decl == o || above(c.decl, o, 0)) {
                    hostInputs(c, bound, out);
                }
            }
        }
    }

    /** Finds what declares a member in the target's file, and the types that hold it. */
    private void declaring(
            WebSymbol target, String owner, String name, Set<Node> owners, Set<Node> decls) {
        for (Types.Member m : symbols.membersNamed(owner, name)) {
            if (m.decls().get(0).source.path.equals(target.file())) {
                owners.add(m.owner());
                decls.addAll(m.decls());
            }
        }
    }

    /** The files and templates that may name a member. */
    private List<Source> mentioning(String name) {
        List<Source> all = new ArrayList<>(holding(name));
        for (Component c : components.all().values()) {
            if (c.template != null) {
                all.addAll(holds(c, name) ? components.written(c) : List.of());
            }
        }
        return all;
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
        if (!takenApart(n) && !inObject(n) && n.is("identifier") && !isBinding(n)) {
            Node local = Scopes.local(n, name);
            if (local != null) {
                // a parameter that is a property too
                return decls.stream()
                        .anyMatch(d ->
                                d.is("required_parameter", "optional_parameter")
                                        && local.parent == d);
            }
        }
        Ty on = holderType(n);
        for (Types.Member m : types.members(on, name)) {
            // a store has the members of the interface of its state
            if (owners.contains(m.owner())
                    || m.decls().stream().anyMatch(decls::contains)
                    || related(m.owner(), owners)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a name is read off a value or a type: an access, or a pattern taking it apart. */
    private static boolean takenApart(Node n) {
        Node p = n.parent;
        return p.is("member_expression") && "property".equals(n.field)
                || p.is("subscript_expression") && "index".equals(n.field) && n.is("string")
                || p.is("nested_type_identifier") && "name".equals(n.field)
                || lookedUp(n)
                || spiedOn(n)
                || n.is("shorthand_property_identifier_pattern")
                || p.is("pair_pattern") && "key".equals(n.field);
    }

    /** Whether a string is the key in {@code T['key']}. */
    private static boolean lookedUp(Node n) {
        Node literal = n.parent;
        return n.is("string")
                && literal.is("literal_type")
                && literal.parent.is("lookup_type")
                && literal.parent.first() != literal;
    }

    /** Whether a string names the method in {@code spyOn(value, 'method')}. */
    private static boolean spiedOn(Node n) {
        Node p = n.parent;
        if (!n.is("string") || !p.is("arguments") || p.parts().indexOf(n) != 1) {
            return false;
        }
        Node called = p.parent.get("function");
        Node name =
                called != null && called.is("member_expression") ? called.get("property") : called;
        return name != null && "spyOn".equals(name.text);
    }

    /** The type of the value such a name is read off. */
    private @Nullable Ty readFrom(Node n) {
        Node p = n.parent;
        if (p.is("member_expression", "subscript_expression")) {
            return types.of(p.get("object"));
        }
        if (p.is("nested_type_identifier")) {
            return types.of(p.get("module"));
        }
        if (p.is("arguments")) {
            return types.of(p.first());
        }
        if (p.is("literal_type")) {
            return types.type(p.parent.first(), Types.NO_ENV);
        }
        if (n.is("shorthand_property_identifier_pattern")) {
            return types.pattern(p.is("object_pattern") ? p : p.parent);
        }
        return types.pattern(p.parent);
    }

    /** Whether a name stands in an object literal, where the type wanted there declares it. */
    private static boolean inObject(Node n) {
        Node p = n.parent;
        return (p.is("pair") && "key".equals(n.field)
                                || p.is("method_definition") && "name".equals(n.field))
                        && p.parent.is("object")
                || n.is("shorthand_property_identifier");
    }

    /** The type that may hold the member a name stands for, or null. */
    private @Nullable Ty holderType(Node n) {
        if (takenApart(n)) {
            return readFrom(n);
        }
        if (inObject(n)) {
            return types.expected(
                    n.is("shorthand_property_identifier") ? n.parent : n.parent.parent);
        }
        Ty props = types.props(n);
        if (props != null) {
            return props;
        }
        boolean bare = n.is("identifier") && !isBinding(n) && n.source.component != null;
        return bare ? new Ty.Inst(n.source.component, List.of()) : null;
    }

    private static boolean isBinding(Node n) {
        return "name".equals(n.field) && n.parent.is("variable_declarator")
                || "pattern".equals(n.field);
    }

    /**
     * Whether one of the owners stands above or below another type that declares the same member.
     */
    private boolean related(Node found, Set<Node> owners) {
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

    /** The templates that bind an input, output or model of a class, on its hosts too. */
    private void hostInputs(Component target, Set<String> bound, Set<WebUse> out) {
        for (Component on : components.all().values()) {
            for (Components.Stand s : components.stands(on)) {
                if (s.of() == target) {
                    inputs(on, s.outside(bound), out);
                }
            }
        }
    }

    /** The templates that bind one of the names on the element of a component. */
    private void inputs(Component target, Set<String> bound, Set<WebUse> out) {
        for (Component c : components.all().values()) {
            if (c.template == null || !components.imported(c).contains(target)) {
                continue;
            }
            for (Template.Element e : c.template.elements) {
                for (Template.Attribute a : e.attributes()) {
                    if (Bindings.binds(a.name(), bound) && target.selector.matches(e)) {
                        String home = c.decl.source.path;
                        out.add(
                                new WebUse(
                                        c.file, a.line(), c.name, home, project.test(home), true));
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
        out.add(new WebUse(s.path, s.line(n), who(n), owner, project.test(owner), template));
    }

    /** The class member or top-level declaration around a node, or the file's name. */
    String who(Node n) {
        if (n.source.component != null) {
            return n.source.component.textAt("name");
        }
        String member = "";
        String top = "";
        for (Node p = n; p != null; p = p.parent) {
            String owned = memberOf(p, n);
            if (owned != null) {
                member = owned;
                continue;
            }
            Node name = p.get("name");
            if (name != null && namesTop(p, name)) {
                top = name.text;
            }
        }
        if (top.isEmpty()) {
            String f = n.source.path;
            return f.substring(f.lastIndexOf('/') + 1);
        }
        return member.isEmpty() ? top : top + "." + member;
    }

    /** The listed member a node declares in a class, interface or object, or null. */
    private @Nullable String memberOf(Node p, Node n) {
        if (p.parent == null) {
            return null;
        }
        Node name;
        if (p.parent.is("class_body", "interface_body")) {
            name = p.get("name");
        } else if (p.parent.is("object")) {
            if (p.is("method_definition")) {
                name = p.get("name");
            } else if (p.is("pair") && holdsFunction(p, n)) {
                name = p.get("key");
            } else {
                return null;
            }
        } else {
            return null;
        }
        if (name == null) {
            return null;
        }
        String owned = Scopes.nameText(name);
        return symbols.listed(name, owned) ? owned : null;
    }

    /** Whether a pair's value is a function that holds a node. */
    private static boolean holdsFunction(Node pair, Node n) {
        Node value = pair.get("value");
        return value != null
                && value.is("arrow_function", "function_expression")
                && value.start <= n.start
                && n.end <= value.end;
    }

    /** Whether a node with this name declares a top-level name. */
    private static boolean namesTop(Node p, Node name) {
        return p.is("variable_declarator")
                ? name.is("identifier") && topLevel(p.parent)
                : topLevel(p);
    }

    private static boolean topLevel(Node n) {
        Node p = n.parent;
        return p != null
                && (p.parent == null || (p.is("export_statement") && p.parent.parent == null));
    }
}
