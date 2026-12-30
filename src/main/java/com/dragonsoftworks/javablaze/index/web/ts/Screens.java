package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Values.Any;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Arr;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Cls;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Field;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Fun;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Obj;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Str;
import com.dragonsoftworks.javablaze.index.web.ts.Values.Value;
import com.dragonsoftworks.javablaze.model.web.UiRoute;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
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
        if (roots.isEmpty()) {
            roots = tables();
        }
        for (Node r : roots) {
            routes(tableValue(r), "", 0, List.of(), out);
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

    /** The values of the top-level tables with the type {@code Routes}. */
    private List<Node> tables() {
        List<Node> found = new ArrayList<>();
        for (Source s : holding("Routes")) {
            for (Node n : s.leaves("Routes")) {
                if (n.parent.is("satisfies_expression")) {
                    found.add(n.parent.first());
                } else if (n.parent.is("type_annotation")
                        && n.parent.parent.is("variable_declarator")) {
                    found.add(n.parent.parent.get("value"));
                }
            }
        }
        return found;
    }

    private @Nullable Value tableValue(Node n) {
        Value v = values.of(n, Map.of());
        return v instanceof Fun f ? values.apply(f, List.of()) : v;
    }

    private void routes(
            @Nullable Value v, String base, int depth, List<String> inherited, Set<UiRoute> sink) {
        if (depth > DEPTH) {
            return;
        }
        if (v instanceof Arr a) {
            a.items().forEach(i -> routes(i, base, depth, inherited, sink));
        } else if (v instanceof Any any) {
            any.options().forEach(i -> routes(i, base, depth, inherited, sink));
        } else if (v instanceof Cls c) {
            module(c, base, depth + 1, inherited, sink);
        } else if (v instanceof Obj o) {
            route(o, base, depth, inherited, sink);
        }
    }

    private void route(Obj o, String base, int depth, List<String> inherited, Set<UiRoute> sink) {
        String full = base;
        if (o.fields().containsKey("path")) {
            if (!(values.member(o, "path") instanceof Str s)) {
                return;
            }
            full = tidy(base + "/" + s.text());
        }
        List<String> self = merge(inherited, guardNames(o, OWN_GUARDS));
        List<String> children = merge(inherited, guardNames(o, CHILD_GUARDS));
        shown(o, "component", values.member(o, "component"), full, self, sink);
        shown(o, "loadComponent", loaded(values.member(o, "loadComponent")), full, self, sink);
        routes(values.member(o, "children"), full, depth + 1, children, sink);
        routes(loaded(values.member(o, "loadChildren")), full, depth + 1, children, sink);
    }

    private static List<String> guardNames(Obj o, List<String> keys) {
        List<String> names = new ArrayList<>();
        for (String key : keys) {
            Field f = o.fields().get(key);
            if (f != null) {
                readGuard(f.at(), names);
            }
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
            Node prop = e.get("property");
            return prop != null && prop.is("identifier") ? prop.text : null;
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
            Set<UiRoute> sink) {
        if (v instanceof Any any) {
            any.options().forEach(x -> shown(o, key, x, full, guards, sink));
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
                            false));
        }
    }

    /** The tables of an NgModule: its own {@code forChild} and those of the modules it imports. */
    private void module(Cls c, String base, int depth, List<String> inherited, Set<UiRoute> sink) {
        Node d = c.decl();
        if (d == null || depth > DEPTH) {
            return;
        }
        Node holder = d.parent.is("export_statement") ? d.parent : d;
        for (Node deco :
                Stream.concat(holder.children.stream(), d.children.stream()).distinct().toList()) {
            Node call = deco.is("decorator") ? deco.first() : null;
            if (call == null || !call.is("call_expression") || Types.arguments(call).isEmpty()) {
                continue;
            }
            Node imports = Components.value(Types.arguments(call).get(0), "imports");
            for (Node i : imports == null ? List.<Node>of() : imports.parts()) {
                imported(i, base, depth, inherited, sink);
            }
        }
    }

    /** One import of a module: its {@code forChild} table, or the tables of a further module. */
    private void imported(
            Node i, String base, int depth, List<String> inherited, Set<UiRoute> sink) {
        Node f = i.is("call_expression") ? i.get("function") : null;
        boolean child =
                f != null && f.is("member_expression") && "forChild".equals(f.get("property").text);
        if (child && !Types.arguments(i).isEmpty()) {
            routes(
                    values.of(Types.arguments(i).get(0), Map.of()),
                    base,
                    depth + 1,
                    inherited,
                    sink);
        } else if (i.is("identifier") && values.of(i, Map.of()) instanceof Cls next) {
            module(next, base, depth + 1, inherited, sink);
        }
    }

    private static String tidy(String path) {
        String p = ("/" + path).replaceAll("/{2,}", "/");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }
}
