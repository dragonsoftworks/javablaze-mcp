package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Values.Any;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Arr;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Cls;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Field;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Fun;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Num;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Obj;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Value;
import com.dragonsoftworks.javablaze.model.web.UiRoute;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The screens of an Angular router: the tables given to {@code provideRouter} and {@code
 * RouterModule.forRoot}, with what they load. In code without such a call every table typed {@code
 * Routes} is a root. A route whose path cannot be told gives no row.
 */
final class Screens {
    private static final int DEPTH = 16;
    private static final List<String> OWN_GUARDS = List.of("canMatch", "canActivate", "canLoad");
    private static final List<String> CHILD_GUARDS =
            List.of("canMatch", "canActivate", "canActivateChild", "canLoad");

    private final Project project;
    private final Values values;
    private final Set<UiRoute> out = new LinkedHashSet<>();

    Screens(Project project) {
        this.project = project;
        this.values = new Values(project);
    }

    List<UiRoute> all() {
        List<Node> roots = arguments("provideRouter", "forRoot");
        List<Node> tables = tables();
        if (roots.isEmpty()) {
            addTables(tables, false, Set.of());
        } else {
            for (Node root : roots) {
                routes(tableValue(root), "", 0, List.of(), false, out);
            }
            started().forEach(m -> module(m, "", 0, List.of(), false, out));
            addTables(tables, true, places(out));
        }
        return out.stream()
                .sorted(
                        Comparator.comparing(UiRoute::file)
                                .thenComparingInt(UiRoute::line)
                                .thenComparing(UiRoute::path)
                                .thenComparing(UiRoute::component))
                .toList();
    }

    private List<Source> holding(String... words) {
        List<String> files = new ArrayList<>();
        project.texts.forEach((file, text) -> {
            if (routerFile(file, text, words)) {
                files.add(file);
            }
        });
        project.warm(files);
        return files.stream().map(project::source).filter(Objects::nonNull).toList();
    }

    /** Whether a file of the sources uses the router and holds one of the words. */
    private boolean routerFile(String file, String text, String[] words) {
        return Arrays.stream(words).anyMatch(text::contains)
                && Project.code(file)
                && !project.test(file)
                && text.contains("@angular/router");
    }

    /** The first arguments of the calls of a router function. */
    private List<Node> arguments(String... names) {
        List<Node> found = new ArrayList<>();
        for (Source s : holding(names)) {
            for (String name : names) {
                s.leaves(name).forEach(n -> addArgument(n, found));
            }
        }
        return found;
    }

    /** Adds the first argument of the call a name is called by, when it is one. */
    private static void addArgument(Node name, List<Node> found) {
        Node up = name.parent;
        Node call = up.is("member_expression") ? up.parent : up;
        if (call.is("call_expression") && !Types.arguments(call).isEmpty()) {
            found.add(Types.arguments(call).get(0));
        }
    }

    private static Set<String> places(Set<UiRoute> rows) {
        Set<String> found = new LinkedHashSet<>();
        for (UiRoute u : rows) {
            found.add(u.file() + ":" + u.line());
        }
        return found;
    }

    /** Adds the rows of the tables that neither a mounted route nor another table reaches. */
    private void addTables(List<Node> tables, boolean notMounted, Set<String> mounted) {
        List<Set<UiRoute>> found = new ArrayList<>();
        for (Node table : tables) {
            Set<UiRoute> rows = new LinkedHashSet<>();
            routes(tableValue(table), "", 0, List.of(), notMounted, rows);
            if (places(rows).stream().noneMatch(mounted::contains)) {
                found.add(rows);
            }
        }
        for (Set<UiRoute> rows : found) {
            if (found.stream().noneMatch(other -> partOf(rows, other))) {
                out.addAll(rows);
            }
        }
    }

    /**
     * Whether another table builds on this one: it holds all its routes and more, or the same ones
     * under a longer path or more guards. Alone, the part would miss the guards around it.
     */
    private static boolean partOf(Set<UiRoute> rows, Set<UiRoute> other) {
        Set<String> own = places(rows);
        Set<String> others = places(other);
        return others.containsAll(own)
                && (others.size() > own.size() || weight(rows) < weight(other));
    }

    private static int weight(Set<UiRoute> rows) {
        return rows.stream().mapToInt(u -> u.path().length() + u.guards().size()).sum();
    }

    /** The top-level route tables of the sources. */
    private List<Node> tables() {
        List<Node> found = new ArrayList<>();
        for (Source s : tableSources()) {
            for (Node statement : s.root.children) {
                collect(statement, found);
            }
        }
        return found;
    }

    private List<Source> tableSources() {
        List<String> files = new ArrayList<>();
        project.texts.forEach((file, text) -> {
            if (Project.code(file)
                    && !project.test(file)
                    && (text.contains("Routes")
                            || text.contains("Route[]")
                            || text.contains("<Route>")
                            || text.contains("export default"))) {
                files.add(file);
            }
        });
        project.warm(files);
        return files.stream().map(project::source).filter(Objects::nonNull).toList();
    }

    private void collect(Node statement, List<Node> found) {
        if (!statement.is("export_statement")) {
            declaration(statement, found);
            return;
        }
        Node d = statement.get("declaration");
        if (statement.of("default") == null) {
            if (d != null) {
                declaration(d, found);
            }
            return;
        }
        Node value = d != null ? d : statement.get("value");
        if (value != null && defaultTable(value)) {
            found.add(value);
        }
    }

    private void declaration(Node d, List<Node> found) {
        if (d.is("lexical_declaration", "variable_declaration")) {
            for (Node p : d.parts()) {
                if (p.is("variable_declarator")) {
                    declarator(p, found);
                }
            }
        } else if (d.is("function_declaration") && isRoutesType(d.get("return_type"))) {
            found.add(d);
        }
    }

    private void declarator(Node p, List<Node> found) {
        Node value = p.get("value");
        if (value == null) {
            return;
        }
        if (isRoutesType(p.get("type"))
                || (isFunction(value) && isRoutesType(value.get("return_type")))
                || assertedRoutes(value)) {
            found.add(value);
        }
    }

    private static boolean isFunction(Node n) {
        return n.is("arrow_function", "function_expression", "function_declaration");
    }

    private static boolean isRoutesType(@Nullable Node n) {
        Node t = n;
        if (t != null && t.is("type_annotation")) {
            t = t.first();
        }
        while (t != null && t.is("parenthesized_type", "readonly_type")) {
            t = t.first();
        }
        if (t == null) {
            return false;
        }
        if (t.is("array_type")) {
            return isTypeName(t.first(), "Route");
        }
        if (t.is("generic_type")) {
            return Set.of("Array", "ReadonlyArray").contains(t.textAt("name"))
                    && isTypeName(t.firstAt("type_arguments"), "Route");
        }
        return isTypeName(t, "Routes");
    }

    private static boolean isTypeName(@Nullable Node n, String name) {
        return n != null && n.is("identifier", "type_identifier") && name.equals(n.text);
    }

    private static boolean assertedRoutes(Node value) {
        Node n = value;
        while (n != null && n.is("parenthesized_expression")) {
            n = n.first();
        }
        if (n == null || !n.is("satisfies_expression", "as_expression")) {
            return false;
        }
        List<Node> parts = n.parts();
        return parts.size() > 1 && isRoutesType(parts.get(1));
    }

    private boolean defaultTable(Node value) {
        Value v = values.of(value, Map.of());
        if (v instanceof Fun f) {
            v = values.apply(f, List.of());
        }
        return v != null
                && Values.each(v)
                        .anyMatch(x -> x instanceof Obj o && o.fields().containsKey("path"));
    }

    private @Nullable Value tableValue(Node n) {
        Value v = values.of(n, Map.of());
        return v instanceof Fun f ? values.apply(f, List.of()) : v;
    }

    private void routes(
            @Nullable Value v,
            String base,
            int depth,
            List<String> inherited,
            boolean notMounted,
            Set<UiRoute> sink) {
        if (depth > DEPTH) {
            return;
        }
        if (v instanceof Arr a) {
            a.items().forEach(i -> routes(i, base, depth, inherited, notMounted, sink));
        } else if (v instanceof Any any) {
            any.options().forEach(i -> routes(i, base, depth, inherited, notMounted, sink));
        } else if (v instanceof Cls c) {
            module(c.decl(), base, depth + 1, inherited, notMounted, sink);
        } else if (v instanceof Obj o) {
            route(o, base, depth, inherited, notMounted, sink);
        }
    }

    private void route(
            Obj o,
            String base,
            int depth,
            List<String> inherited,
            boolean notMounted,
            Set<UiRoute> sink) {
        if (!o.fields().containsKey("path")) {
            at(base, o, depth, inherited, notMounted, sink);
        }
        Value written = values.member(o, "path");
        for (String path : written instanceof Num ? List.<String>of() : Values.texts(written)) {
            at(tidy(base + "/" + path), o, depth, inherited, notMounted, sink);
        }
    }

    /** The rows of a route at one of its full paths. */
    private void at(
            String full,
            Obj o,
            int depth,
            List<String> inherited,
            boolean notMounted,
            Set<UiRoute> sink) {
        List<String> self = merge(inherited, guardNames(o, OWN_GUARDS));
        List<String> children = merge(inherited, guardNames(o, CHILD_GUARDS));
        shown(o, "component", values.member(o, "component"), full, self, notMounted, sink);
        shown(
                o,
                "loadComponent",
                loaded(values.member(o, "loadComponent")),
                full,
                self,
                notMounted,
                sink);
        routes(values.member(o, "children"), full, depth + 1, children, notMounted, sink);
        routes(
                loaded(values.member(o, "loadChildren")),
                full,
                depth + 1,
                children,
                notMounted,
                sink);
    }

    private static List<String> guardNames(Obj o, List<String> keys) {
        List<String> names = new ArrayList<>();
        for (String key : keys) {
            Field f = o.fields().get(key);
            if (f != null) {
                readGuard(f.at(), names);
            }
        }
        if (o.fields().containsKey(Values.UNREAD_SPREAD)) {
            // the spread may bring a guard: without a word the route would read as open
            names.add("unread");
        }
        return names;
    }

    private static void readGuard(@Nullable Node n, List<String> names) {
        Node e = unwrap(n);
        if (e == null) {
            names.add("unread");
            return;
        }
        if (!e.is("array")) {
            addGuard(e, names);
            return;
        }
        for (Node p : e.parts()) {
            if (p.is("spread_element")) {
                readSpread(p, names);
            } else {
                readGuard(p, names);
            }
        }
    }

    private static void readSpread(Node p, List<String> names) {
        Node arg = unwrap(p.first());
        if (arg != null && arg.is("array")) {
            readGuard(arg, names);
        } else {
            names.add("unread");
        }
    }

    private static void addGuard(Node e, List<String> names) {
        String name = guardName(e);
        names.add(name == null ? "unread" : name);
    }

    private static @Nullable Node unwrap(@Nullable Node n) {
        Node at = n;
        while (at != null
                && at.is(
                        "parenthesized_expression",
                        "as_expression",
                        "satisfies_expression",
                        "non_null_expression")) {
            Node inner = at.first();
            if (inner == null || inner == at) {
                break;
            }
            at = inner;
        }
        return at;
    }

    private static @Nullable String guardName(@Nullable Node e) {
        if (e == null) {
            return null;
        }
        if (e.is("identifier")) {
            return e.text;
        }
        if (e.is("arrow_function", "function_expression", "function_declaration")) {
            return "inline";
        }
        if (e.is("member_expression")) {
            return e.get("property").text;
        }
        if (e.is("call_expression")) {
            return guardName(unwrap(e.get("function")));
        }
        return null;
    }

    private static List<String> merge(List<String> inherited, List<String> own) {
        Set<String> all = new LinkedHashSet<>(inherited);
        all.addAll(own);
        return List.copyOf(all);
    }

    /** What a loader gives; a module stands for its default export. */
    private @Nullable Value loaded(@Nullable Value loader) {
        Value v = loader instanceof Fun f ? values.apply(f, List.of()) : null;
        return v instanceof Values.Mod m ? values.member(m, "default") : v;
    }

    private void shown(
            Obj o,
            String key,
            @Nullable Value v,
            String full,
            List<String> guards,
            boolean notMounted,
            Set<UiRoute> sink) {
        if (v instanceof Any any) {
            any.options().forEach(x -> shown(o, key, x, full, guards, notMounted, sink));
        }
        if (v instanceof Cls c && !c.name().isEmpty()) {
            Field f = o.fields().get(key);
            Node at = f.at();
            while (!at.is("object")) {
                at = at.parent;
            }
            String file = c.decl() == null ? null : c.decl().source.path;
            sink.add(
                    new UiRoute(
                            full.isEmpty() ? "/" : full,
                            c.name(),
                            file,
                            at.source.path,
                            at.line,
                            guards,
                            notMounted));
        }
    }

    /** The modules an app starts with: the routes of what they import stand at the root. */
    private List<Node> started() {
        List<Node> found = new ArrayList<>();
        project.texts.forEach((file, text) -> {
            if (Project.code(file)
                    && !project.test(file)
                    && text.contains("@NgModule(")
                    && text.contains("bootstrap:")) {
                Source s = project.source(file);
                (s == null ? List.<Node>of() : s.root.children)
                        .stream()
                                .map(c -> c.is("export_statement") ? c.get("declaration") : c)
                                .filter(c -> c != null && metadata(c, "bootstrap") != null)
                                .forEach(found::add);
            }
        });
        return found;
    }

    /** The tables of an NgModule: its own {@code forChild} and those of the modules it imports. */
    private void module(
            @Nullable Node d,
            String base,
            int depth,
            List<String> inherited,
            boolean notMounted,
            Set<UiRoute> sink) {
        if (d == null || depth > DEPTH) {
            return;
        }
        List<Node> tables = new ArrayList<>();
        imported(metadata(d, "imports"), tables, new HashSet<>(Set.of(d)));
        for (Node table : tables) {
            routes(tableValue(table), base, depth + 1, inherited, notMounted, sink);
        }
    }

    /** What the decorator of a class says under a name, or null. */
    private static @Nullable Node metadata(Node d, String name) {
        Node holder = d.parent.is("export_statement") ? d.parent : d;
        for (Node c : Stream.concat(holder.children.stream(), d.children.stream()).toList()) {
            Node call = c.is("decorator") ? c.first() : null;
            List<Node> args =
                    call != null && call.is("call_expression") ? Types.arguments(call) : List.of();
            Node said = args.isEmpty() ? null : Components.value(args.get(0), name);
            if (said != null) {
                return said;
            }
        }
        return null;
    }

    /** Adds the {@code forChild} tables that the imports of a module bring in, each module once. */
    private void imported(@Nullable Node e, List<Node> tables, Set<Node> seen) {
        Node i = e != null && e.is("spread_element") ? unwrap(e.first()) : unwrap(e);
        if (i == null) {
            return;
        }
        if (i.is("array")) {
            i.parts().forEach(p -> imported(p, tables, seen));
        } else if (i.is("identifier")) {
            project.decls(project.top(i.source, i.text)).stream()
                    .filter(seen::add)
                    .forEach(d -> imported(listed(d), tables, seen));
        } else if (i.is("call_expression")) {
            handedOut(i, tables, seen);
        }
    }

    /** The list a constant holds, or the imports of a module. */
    private static @Nullable Node listed(Node d) {
        return d.is("identifier") && d.parent.is("variable_declarator")
                ? d.parent.get("value")
                : metadata(d, "imports");
    }

    /** {@code RouterModule.forChild(table)}, or a module that a static method hands out. */
    private void handedOut(Node call, List<Node> tables, Set<Node> seen) {
        Node f = call.get("function");
        if (!f.is("member_expression")) {
            return;
        }
        if ("forChild".equals(f.get("property").text)) {
            tables.addAll(Types.arguments(call).stream().limit(1).toList());
        } else {
            imported(f.get("object"), tables, seen);
        }
    }

    private static String tidy(String path) {
        String p = ("/" + path).replaceAll("/{2,}", "/");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }
}
