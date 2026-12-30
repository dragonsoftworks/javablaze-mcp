package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.UiRoute;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;
import com.dragonsoftworks.javablaze.rules.web.ReactRouter;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The React Router routes of a web file: {@code <Route>} elements and route objects, nested paths
 * joined to their parent's, and the {@code <Routes>} of a page shown under {@code /x/*} joined to
 * {@code /x}. A route whose path does not fold, or that shows no component, gives no row.
 */
final class Routes {

    /** One route as written: its range, its own path and what it shows. */
    private static final class Item {
        int start;
        int end;
        int line;
        boolean hasPath;
        @Nullable String path;
        boolean index;
        @Nullable String component;
        @Nullable String componentFile;
        int[] children;
        final List<String> childrenNames = new ArrayList<>();
        @Nullable String linkName;
        @Nullable String linkFile;
        @Nullable Item linkParent;
        boolean conflict;
        boolean joining;
        boolean joined;
        List<Item> peers = List.of();
        @Nullable String full;
    }

    /** What one file declares: its routes as written, the ranges that may hold route objects. */
    private static final class Parsed {
        final String file;
        final List<Item> objects = new ArrayList<>();
        final List<Item> elements = new ArrayList<>();
        final List<int[]> allowed = new ArrayList<>();
        final Map<String, int[]> decls = new HashMap<>();
        Set<String> linked = Set.of();
        List<Item> live = List.of();

        Parsed(String file) {
            this.file = Objects.requireNonNull(file);
        }
    }

    private final Syntax syntax;
    private final Resolve resolve;
    private final Path root;

    Routes(Syntax syntax, Resolve resolve, Path root) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.root = Objects.requireNonNull(root);
    }

    /** Compiles the route queries of one sample file per language, to run beside other work. */
    void warm(List<String> files) {
        Map<Syntax.Lang, String> sample = new EnumMap<>(Syntax.Lang.class);
        for (String f : files) {
            Syntax.Lang lang = Syntax.langOf(f);
            if (lang != null && lang != Syntax.Lang.HTML) {
                sample.putIfAbsent(lang, f);
            }
        }
        sample.values().parallelStream()
                .forEach(f -> {
                    syntax.warm(f, ReactRouter.objects());
                    syntax.warm(f, ReactRouter.decls());
                    syntax.warm(f, ReactRouter.calls());
                    syntax.warm(f, HttpRules.wrapperContext());
                    syntax.warm(f, HttpRules.wrapperTypes());
                    if (Syntax.langOf(f) != Syntax.Lang.TS) {
                        syntax.warm(f, ReactRouter.jsx());
                    }
                });
    }

    /** The routes of the listed files; a file's routes join the parent that links to them. */
    List<UiRoute> all(List<String> files) {
        Map<String, Parsed> parsed = new HashMap<>();
        // parse per file is independent; the map is filled in file order after
        List<@Nullable Parsed> read = files.parallelStream().map(this::parse).toList();
        for (Parsed p : read) {
            if (p != null) {
                parsed.put(p.file, p);
            }
        }
        settle(parsed);
        parsed.values().forEach(p -> p.live.forEach(i -> i.peers = p.live));
        link(parsed);
        List<UiRoute> out = new ArrayList<>();
        for (Parsed p : parsed.values()) {
            for (Item it : p.live) {
                join(it, p.live);
                boolean row =
                        it.full != null
                                && !it.conflict
                                && it.component != null
                                && (it.hasPath || it.index);
                if (row) {
                    out.add(new UiRoute(it.full, it.component, it.componentFile, p.file, it.line));
                }
            }
        }
        return out;
    }

    private @Nullable Parsed parse(String file) {
        Syntax.Lang lang = Syntax.langOf(file);
        String text = text(file);
        if (text == null || lang == null || lang == Syntax.Lang.HTML) {
            return null;
        }
        if (!ReactRouter.HINT.matcher(text).find() || text.contains("@angular/router")) {
            return null;
        }
        Parsed p = new Parsed(file);
        read(p, text, lang);
        return p;
    }

    /** Fills a parsed file with its route objects and elements, constants and router calls. */
    private void read(Parsed p, String text, Syntax.Lang lang) {
        String file = p.file;
        p.objects.addAll(objects(file, text));
        if (lang != Syntax.Lang.TS) {
            p.elements.addAll(elements(file, text));
        }
        Map<String, @Nullable String> lazies = new HashMap<>();
        for (Map<String, WebNode> m : syntax.query(file, text, ReactRouter.decls())) {
            WebNode v = m.get("dv");
            p.decls.put(m.get("dn").text(), new int[] {v.start(), v.end()});
            if (isLazy(v)) {
                lazies.put(m.get("dn").text(), lazyFile(file, v));
            }
        }
        Set<String> passed = new HashSet<>();
        for (Map<String, WebNode> m : syntax.query(file, text, ReactRouter.calls())) {
            WebNode args = m.get("args");
            p.allowed.add(new int[] {args.start(), args.end()});
            for (WebNode a : args.children()) {
                if ("identifier".equals(a.kind())) {
                    passed.add(a.text());
                }
            }
        }
        passed.forEach(n -> addDecl(p, n));
        Stream.concat(p.objects.stream(), p.elements.stream())
                .filter(it -> it.linkName != null && lazies.get(it.linkName) != null)
                .forEach(it -> {
                    it.linkFile = lazies.get(it.linkName);
                    it.componentFile = it.linkFile;
                });
    }

    private static void addDecl(Parsed p, String name) {
        int[] r = p.decls.get(name);
        if (r != null) {
            p.allowed.add(r);
        }
    }

    /**
     * Keeps the route objects that sit in a router call or in a constant given to one, or that
     * another file links to as its children; repeats while new links appear.
     */
    private void settle(Map<String, Parsed> parsed) {
        for (int round = 0; round <= Resolve.BARREL_DEPTH; round++) {
            Map<String, Set<String>> incoming = new HashMap<>();
            for (Parsed p : parsed.values()) {
                p.live = live(p);
                for (Item it : p.live) {
                    childrenTarget(p, it, parsed, incoming);
                }
            }
            boolean same = true;
            for (Parsed p : parsed.values()) {
                Set<String> now = incoming.getOrDefault(p.file, Set.of());
                same &= now.equals(p.linked);
                p.linked = now;
            }
            if (same) {
                return;
            }
        }
    }

    /** Notes the constant another file holds that this route names as its children. */
    private void childrenTarget(
            Parsed p, Item it, Map<String, Parsed> parsed, Map<String, Set<String>> incoming) {
        for (String name : it.childrenNames) {
            Resolve.Binding b = resolve.bind(p.file, name);
            Parsed t = b == null ? null : parsed.get(b.file());
            if (t != null && t.decls.containsKey(b.name())) {
                incoming.computeIfAbsent(t.file, k -> new HashSet<>()).add(b.name());
            }
        }
    }

    private static List<Item> live(Parsed p) {
        List<int[]> ranges = new ArrayList<>(p.allowed);
        p.linked.forEach(n -> ranges.add(p.decls.get(n)));
        List<Item> out = new ArrayList<>(p.elements);
        for (Item o : p.objects) {
            if (ranges.stream().anyMatch(r -> r[0] <= o.start && o.end <= r[1])) {
                out.add(o);
            }
        }
        return out;
    }

    /** Sets each linking route as parent of its target's roots; two parents leave none. */
    private void link(Map<String, Parsed> parsed) {
        for (Parsed p : parsed.values()) {
            for (Item it : p.live) {
                link(p, it, parsed);
            }
        }
    }

    private void link(Parsed p, Item it, Map<String, Parsed> parsed) {
        if (it.childrenNames.isEmpty()) {
            link(p, it, parsed, it.linkName, false);
        }
        it.childrenNames.forEach(n -> link(p, it, parsed, n, true));
    }

    private void link(
            Parsed p,
            Item it,
            Map<String, Parsed> parsed,
            @Nullable String name,
            boolean byChildren) {
        Resolve.Binding b = name == null ? null : resolve.bind(p.file, name);
        String file = it.linkFile != null ? it.linkFile : b == null ? null : b.file();
        Parsed t = file == null ? null : parsed.get(file);
        int[] range = byChildren && b != null && t != null ? t.decls.get(b.name()) : null;
        if (t == null || t.file.equals(p.file) || (byChildren && range == null)) {
            return;
        }
        adopt(t, range, it);
    }

    /** Makes the item the parent of the roots of a file, within a range when given. */
    private static void adopt(Parsed t, int @Nullable [] range, Item parent) {
        for (Item root : t.live) {
            boolean in = range == null || (range[0] <= root.start && root.end <= range[1]);
            if (in && parentOf(root, t.live) == null) {
                root.conflict |= root.linkParent != null && !root.linkParent.equals(parent);
                root.linkParent = parent;
            }
        }
    }

    private @Nullable String text(String file) {
        return RepoFiles.read(root, file);
    }

    // ---- nesting

    /** Sets the full path of an item from its parent's; null when any link does not fold. */
    private void join(Item it, List<Item> all) {
        if (it.joined) {
            return;
        }
        if (it.joining) {
            it.full = null;
            return;
        }
        it.joining = true;
        Item parent = parentOf(it, all);
        if (parent == null) {
            parent = it.linkParent;
        }
        String above = "";
        if (parent != null) {
            join(parent, parent.peers);
            above = parent.full;
            // one of two parents' paths is no answer for what hangs below either
            it.conflict |= parent.conflict;
        }
        it.full = fullPath(it, above);
        it.joining = false;
        it.joined = true;
    }

    private static @Nullable String fullPath(Item it, @Nullable String above) {
        if (above == null || (it.hasPath && it.path == null)) {
            return null;
        }
        boolean splat = above.endsWith("/*");
        String base = splat ? above.substring(0, above.length() - 2) : above;
        String full = base;
        if (it.hasPath) {
            // a <Routes> further down matches what the splat left, with or without a leading slash
            boolean whole = !splat && it.path.startsWith("/");
            full = tidy(whole ? it.path : base + "/" + it.path);
        }
        return full.isEmpty() ? "/" : full;
    }

    /** The innermost route that holds this one, as a child array for objects. */
    private static @Nullable Item parentOf(Item it, List<Item> all) {
        Item parent = null;
        for (Item o : all) {
            boolean inside = o.start < it.start && o.end >= it.end;
            if (inside && holds(o, it) && (parent == null || o.start > parent.start)) {
                parent = o;
            }
        }
        return parent;
    }

    private static boolean holds(Item outer, Item it) {
        return outer.children == null
                || (outer.children[0] <= it.start && it.end <= outer.children[1]);
    }

    private static String tidy(String path) {
        String p = path.replaceAll("/{2,}", "/");
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    // ---- objects

    private List<Item> objects(String file, String text) {
        Map<Integer, Item> byObject = new HashMap<>();
        for (Map<String, WebNode> m : syntax.query(file, text, ReactRouter.objects())) {
            WebNode o = m.get("span_o");
            Item it = byObject.computeIfAbsent(o.start(), s -> object(o));
            WebNode named = m.get("cl");
            if (named != null) {
                it.childrenNames.add(named.text());
                continue;
            }
            WebNode array = m.get("span_a");
            if (array != null) {
                it.children = new int[] {array.start(), array.end()};
                continue;
            }
            property(file, it, m.get("k").text(), m.get("v"));
        }
        List<Item> out = new ArrayList<>(byObject.values());
        out.removeIf(i ->
                i.component == null
                        && i.children == null
                        && i.childrenNames.isEmpty()
                        && i.linkFile == null);
        return out;
    }

    private static Item object(WebNode o) {
        Item it = new Item();
        it.start = o.start();
        it.end = o.end();
        it.line = o.line();
        return it;
    }

    private void property(String file, Item it, String key, WebNode v) {
        switch (key) {
            case ReactRouter.PATH -> {
                it.hasPath = true;
                it.path = Fold.fold(v, resolve.scope(file));
            }
            case ReactRouter.INDEX -> it.index = "true".equals(v.text());
            case ReactRouter.ELEMENT -> shows(file, it, elementName(v));
            case ReactRouter.COMPONENT -> shows(file, it, componentName(v));
            case ReactRouter.LAZY -> {
                it.component = lazyName(file, v);
                it.linkFile = lazyFile(file, v);
                it.componentFile = it.linkFile;
            }
            default -> {}
        }
    }

    /** The name a {@code Component} value gives: an identifier or a member expression. */
    private static @Nullable String componentName(WebNode v) {
        if (!"identifier".equals(v.kind()) && !"member_expression".equals(v.kind())) {
            return null;
        }
        String name = leaves(v);
        return name.isEmpty() ? null : name;
    }

    /** Sets what a route shows; a plain name is also the link to a file with nested routes. */
    private void shows(String file, Item it, @Nullable String name) {
        it.component = name;
        boolean plain = name != null && name.matches("[A-Za-z_$][\\w$]*");
        it.linkName = plain ? name : null;
        Resolve.Binding b = plain ? resolve.bind(file, name) : null;
        it.componentFile = null;
        if (b != null) {
            it.componentFile = b.file();
        }
    }

    // ---- elements

    private List<Item> elements(String file, String text) {
        List<WebNode> containers = new ArrayList<>();
        List<WebNode> tags = new ArrayList<>();
        for (Map<String, WebNode> m : syntax.query(file, text, ReactRouter.jsx())) {
            if (m.containsKey("span_c")) {
                containers.add(m.get("span_c"));
            } else {
                tags.add(m.get("el"));
            }
        }
        List<Item> out = new ArrayList<>();
        for (WebNode tag : tags) {
            WebNode box = boxOf(tag, containers);
            Item it = new Item();
            it.start = box.start();
            it.end = box.end();
            it.line = tag.line();
            tag.children().stream()
                    .filter(a -> "jsx_attribute".equals(a.kind()))
                    .forEach(a -> attribute(file, it, a));
            out.add(it);
        }
        return out;
    }

    /** The whole element of an opening tag, or the tag itself when it closes on its own. */
    private static WebNode boxOf(WebNode tag, List<WebNode> containers) {
        return containers.stream().filter(c -> c.start() == tag.start()).findFirst().orElse(tag);
    }

    private void attribute(String file, Item it, WebNode attr) {
        List<WebNode> parts = attr.children().stream().filter(WebNode::named).toList();
        String name = parts.get(0).text();
        WebNode value = parts.size() > 1 ? parts.get(1) : null;
        if (value != null && "jsx_expression".equals(value.kind())) {
            value = value.children().stream().filter(WebNode::named).findFirst().orElse(null);
        }
        if (ReactRouter.INDEX.equals(name)) {
            it.index = value == null || "true".equals(value.text());
        } else if (value != null) {
            property(file, it, ReactRouter.V5.getOrDefault(name, name), value);
        } else if (ReactRouter.PATH.equals(name)) {
            it.hasPath = true;
        }
    }

    // ---- components

    /**
     * The component an {@code element} value shows. An element around exactly one other is a guard
     * or a layout and is looked through.
     */
    private static @Nullable String elementName(WebNode value) {
        if ("jsx_self_closing_element".equals(value.kind())) {
            return shown(value);
        }
        if ("jsx_element".equals(value.kind())) {
            List<WebNode> inner = value.children().stream().filter(Routes::isElement).toList();
            String within = inner.isEmpty() ? null : elementName(inner.get(0));
            String around = value.children().isEmpty() ? null : shown(value.children().get(0));
            return within != null && (inner.size() == 1 || around == null) ? within : around;
        }
        return value.children().stream()
                .map(Routes::elementName)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private static boolean isElement(WebNode n) {
        return "jsx_element".equals(n.kind()) || "jsx_self_closing_element".equals(n.kind());
    }

    /** The name of a tag, or null for a fragment or a wrapper of the library. */
    private static @Nullable String shown(WebNode tag) {
        WebNode name = tag.child("name");
        String text = name == null ? null : leaves(name);
        return text == null || ReactRouter.WRAPPERS.contains(text) ? null : text;
    }

    private static String leaves(WebNode n) {
        if (n.children().isEmpty()) {
            return n.text() == null ? "" : n.text();
        }
        StringBuilder b = new StringBuilder();
        n.children().forEach(c -> b.append(leaves(c)));
        return b.toString();
    }

    /** Whether a constant holds {@code lazy(() => import(...))}. */
    private static boolean isLazy(WebNode value) {
        WebNode fn = "call_expression".equals(value.kind()) ? value.child("function") : null;
        return fn != null && leaves(fn).matches("(React\\.)?lazy");
    }

    /** The component a {@code lazy} loader imports: the stem of the file its specifier names. */
    private @Nullable String lazyFile(String file, WebNode loader) {
        String spec = importSpec(loader);
        return spec == null ? null : resolve.module(file, spec);
    }

    private @Nullable String lazyName(String file, WebNode loader) {
        String target = lazyFile(file, loader);
        if (target == null) {
            return null;
        }
        String base = target.substring(target.lastIndexOf('/') + 1);
        String stem = base.substring(0, base.indexOf('.') < 0 ? base.length() : base.indexOf('.'));
        return "index".equals(stem) ? parentStem(target) : stem;
    }

    private static String parentStem(String target) {
        String[] parts = target.split("/");
        return parts.length > 1 ? parts[parts.length - 2] : "index";
    }

    private static @Nullable String importSpec(WebNode n) {
        WebNode fn = "call_expression".equals(n.kind()) ? n.child("function") : null;
        if (fn != null && "import".equals(fn.kind())) {
            WebNode args = n.child("arguments");
            WebNode first =
                    args == null
                            ? null
                            : args.children().stream()
                                    .filter(WebNode::named)
                                    .findFirst()
                                    .orElse(null);
            return first == null ? null : Fold.fold(first, Fold.Scope.NONE);
        }
        for (WebNode c : n.children()) {
            String spec = importSpec(c);
            if (spec != null) {
                return spec;
            }
        }
        return null;
    }
}
