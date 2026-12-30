package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;

/**
 * Imports by path and name, no types: relative paths, tsconfig/jsconfig {@code paths}, {@code
 * baseUrl} and {@code extends}, barrels (named, {@code export *}, namespace) to {@link
 * #BARREL_DEPTH}. A name that two sources give differently, a path that two files answer, a cycle
 * or an unreadable part resolves to nothing. A relative path to no file means the one project file
 * that ends in most of it: code kept apart until an app is put together from it.
 */
public final class Resolve {

    /** How many re-exports are followed (codegraph's cap). */
    public static final int BARREL_DEPTH = 8;

    private static final String[] EXTENSIONS = {".ts", ".tsx", ".js", ".jsx", ".mjs", ".cjs"};
    private static final String[] JS_EXTENSIONS = {".js", ".jsx", ".mjs", ".cjs"};
    private static final String NAMESPACE = "*";
    private static final String FOLDABLE =
            "(string) (template_string) (binary_expression) (identifier) (member_expression)"
                    + " (parenthesized_expression) (as_expression) (satisfies_expression)"
                    + " (non_null_expression) (object) (new_expression)";

    /** A name declared in a file, or with {@code name} "*" the namespace of a whole file. */
    public record Binding(String file, String name) {}

    private static final java.util.regex.Pattern WORD = java.util.regex.Pattern.compile("[\\w$]+");
    private static final java.util.regex.Pattern STAR_EXPORT =
            java.util.regex.Pattern.compile("export\\s*\\*");

    private record Imp(String spec, String name) {}

    /** A re-export of {@code name} from {@code spec}, or a local export when spec is null. */
    private record Exp(@Nullable String spec, String name) {}

    private record Facts(
            Map<String, Imp> imports,
            Map<String, Exp> exports,
            List<String> stars,
            Set<String> decls,
            Map<String, WebNode> consts,
            Map<String, WebNode> calls,
            Map<String, WebNode> functions) {}

    private record Config(
            @Nullable String baseUrl, Map<String, List<String>> paths, String pathsDir) {}

    private final Syntax syntax;
    private final Path root;
    private final Map<String, Facts> facts = new ConcurrentHashMap<>();
    private final Map<String, Optional<String>> modules = new ConcurrentHashMap<>();
    private final Map<String, Optional<Set<String>>> barrels = new ConcurrentHashMap<>();
    private final Map<String, Facts> values = new ConcurrentHashMap<>();
    private final Map<String, Config> configs = new ConcurrentHashMap<>();

    /** The project's files by the last part of their path without its extension. */
    private final Map<String, List<String>> byName = new HashMap<>();

    public Resolve(Syntax syntax, Path root) {
        this(syntax, root, List.of());
    }

    public Resolve(Syntax syntax, Path root, List<String> files) {
        this.syntax = Objects.requireNonNull(syntax);
        this.root = Objects.requireNonNull(root);
        for (String f : files) {
            byName.computeIfAbsent(
                            stem(f.substring(f.lastIndexOf('/') + 1)), k -> new ArrayList<>())
                    .add(f);
        }
    }

    private static String stem(String name) {
        for (String ext : EXTENSIONS) {
            if (name.endsWith(ext)) {
                return name.substring(0, name.length() - ext.length());
            }
        }
        return name;
    }

    /**
     * The one file that shares the longest tail, of two parts or more, with a path that is no file;
     * of several the one nearest to the importing file.
     */
    private @Nullable String byTail(String from, @Nullable String path) {
        if (path == null) {
            return null;
        }
        String[] want = stem(path).split("/");
        String[] near = from.split("/");
        String best = null;
        int most = 1;
        int nearest = 0;
        boolean tie = false;
        for (String f : byName.getOrDefault(want[want.length - 1], List.of())) {
            String[] is = stem(f).split("/");
            int same = 0;
            while (same < Math.min(want.length, is.length)
                    && want[want.length - 1 - same].equals(is[is.length - 1 - same])) {
                same++;
            }
            if (same < 2 || same < most) {
                continue;
            }
            int lead = 0;
            while (lead < Math.min(near.length, is.length) && near[lead].equals(is[lead])) {
                lead++;
            }
            if (same > most || lead > nearest) {
                best = f;
                most = same;
                nearest = lead;
                tie = false;
            } else {
                tie |= lead == nearest;
            }
        }
        return tie ? null : best;
    }

    // ---- modules

    /** The file an import specifier names from a file, or null (external, missing, ambiguous). */
    public @Nullable String module(String from, String spec) {
        // a barrel asks the same specifiers once per name: the file system is probed once
        return modules.computeIfAbsent(
                        from + "\0" + spec, k -> Optional.ofNullable(resolveModule(from, spec)))
                .orElse(null);
    }

    private @Nullable String resolveModule(String from, String spec) {
        if (spec.startsWith("./")
                || spec.startsWith("../")
                || ".".equals(spec)
                || "..".equals(spec)) {
            String path = join(dir(from), spec);
            String hit = file(path);
            return hit != null ? hit : byTail(from, path);
        }
        Config config = configFor(dir(from));
        if (config == null) {
            return null;
        }
        String viaPaths = viaPaths(config, spec);
        if (viaPaths != null) {
            return viaPaths;
        }
        return config.baseUrl() == null ? null : file(join(config.baseUrl(), spec));
    }

    private @Nullable String viaPaths(Config config, String spec) {
        String bestKey = null;
        String bestStar = null;
        for (String key : config.paths().keySet()) {
            String hit = starOf(key, spec);
            // the longest prefix wins, as TypeScript picks it
            if (hit != null && (bestKey == null || key.length() > bestKey.length())) {
                bestKey = key;
                bestStar = hit;
            }
        }
        if (bestKey == null) {
            return null;
        }
        String base = config.baseUrl() != null ? config.baseUrl() : config.pathsDir();
        Set<String> found = new TreeSet<>();
        for (String target : config.paths().get(bestKey)) {
            String path = join(base, target.replace("*", bestStar));
            String hit = file(path);
            hit = hit == null ? sourceTwin(path) : hit;
            if (hit != null) {
                found.add(hit);
            }
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /**
     * What the {@code *} of a paths key matched in the specifier ("" for a key with none), or null.
     */
    private static @Nullable String starOf(String key, String spec) {
        int star = key.indexOf('*');
        if (star < 0) {
            return key.equals(spec) ? "" : null;
        }
        String tail = key.substring(star + 1);
        if (spec.length() < key.length() - 1
                || !spec.startsWith(key.substring(0, star))
                || !spec.endsWith(tail)) {
            return null;
        }
        return spec.substring(star, spec.length() - tail.length());
    }

    private static final Set<String> OUTPUT_FOLDERS = Set.of("dist", "build", "out", "lib");

    /**
     * The source file of a package entry that exists only as build output: the path is under an
     * output folder of a package, and exactly one entry the package.json declares (main, module,
     * types, typesVersions, exports), with that folder and the extension taken off, is a source
     * file.
     */
    private @Nullable String sourceTwin(@Nullable String path) {
        String pkg = path == null ? null : packageOf(path);
        if (pkg == null) {
            return null;
        }
        String rest = path.substring(pkg.isEmpty() ? 0 : pkg.length() + 1);
        String folder = rest.contains("/") ? rest.substring(0, rest.indexOf('/')) : "";
        Set<String> found = new TreeSet<>();
        for (String declared : OUTPUT_FOLDERS.contains(folder) ? entries(pkg) : List.<String>of()) {
            String prefix = "./" + folder + "/";
            String hit = null;
            if (declared.startsWith(prefix) && !declared.contains("*")) {
                String bare =
                        declared.substring(prefix.length()).replaceAll("(\\.d)?\\.[cm]?[jt]s$", "");
                hit = file(join(pkg, bare));
            }
            if (hit != null) {
                found.add(hit);
            }
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /** Every string of a package's package.json, empty when it cannot be read. */
    private List<String> entries(String pkg) {
        try {
            String file = pkg.isEmpty() ? "package.json" : pkg + "/package.json";
            return allStrings(Jsonc.parse(Files.readString(root.resolve(file))));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** The nearest folder at or above a path's folder that holds a package.json, or null. */
    private @Nullable String packageOf(String path) {
        String d = dir(path);
        while (true) {
            if (Files.isRegularFile(
                    root.resolve(d.isEmpty() ? "package.json" : d + "/package.json"))) {
                return d;
            }
            if (d.isEmpty()) {
                return null;
            }
            d = dir(d);
        }
    }

    /** Every string in a parsed JSON value. */
    private static List<String> allStrings(@Nullable Object json) {
        List<String> out = new ArrayList<>();
        if (json instanceof String s) {
            out.add(s);
        } else if (json instanceof Map<?, ?> map) {
            map.values().forEach(v -> out.addAll(allStrings(v)));
        } else if (json instanceof List<?> list) {
            list.forEach(v -> out.addAll(allStrings(v)));
        }
        return out;
    }

    /** The repo-relative file for a path without or with extension, or null. */
    private @Nullable String file(@Nullable String path) {
        if (path == null) {
            return null;
        }
        List<String> tries = new ArrayList<>();
        String bare = path;
        for (String js : JS_EXTENSIONS) {
            if (path.endsWith(js)) {
                // TypeScript writes the compiled extension in the specifier
                bare = path.substring(0, path.length() - js.length());
                for (String ext : EXTENSIONS) {
                    tries.add(bare + ext);
                }
            }
        }
        tries.add(path);
        for (String ext : EXTENSIONS) {
            tries.add(path + ext);
        }
        for (String ext : EXTENSIONS) {
            tries.add(path + "/index" + ext);
        }
        for (String t : tries) {
            if (Files.isRegularFile(root.resolve(t)) && Syntax.langOf(t) != null) {
                return t;
            }
        }
        return null;
    }

    private static String dir(String file) {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? "" : file.substring(0, slash);
    }

    /** A normalised repo-relative path, or null when it leaves the root. */
    private static @Nullable String join(String dir, String rel) {
        Path p = Path.of(dir.isEmpty() ? "." : dir).resolve(rel).normalize();
        String s = p.toString().replace('\\', '/');
        return s.startsWith("..") ? null : "".equals(s) || ".".equals(s) ? "" : s;
    }

    // ---- tsconfig

    /** The effective config of the nearest tsconfig/jsconfig at or above a folder, or null. */
    private @Nullable Config configFor(String dir) {
        String d = dir;
        while (true) {
            for (String name : new String[] {"tsconfig.json", "jsconfig.json"}) {
                String candidate = d.isEmpty() ? name : d + "/" + name;
                if (Files.isRegularFile(root.resolve(candidate))) {
                    return load(candidate, 0);
                }
            }
            if (d.isEmpty()) {
                return null;
            }
            d = dir(d);
        }
    }

    private @Nullable Config load(String path, int depth) {
        Config known = configs.get(path);
        if (known != null) {
            return known;
        }
        Object json;
        try {
            json = Jsonc.parse(Files.readString(root.resolve(path)));
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (!(json instanceof Map<?, ?> top)) {
            return null;
        }
        String here = dir(path);
        Config inherited = inherited(here, top, depth);
        Config config =
                top.get("compilerOptions") instanceof Map<?, ?> options
                        ? overlay(inherited, own(here, options))
                        : inherited;
        configs.put(path, config);
        return config;
    }

    /** What a config takes from the configs it extends, and from the projects it references. */
    private Config inherited(String here, Map<?, ?> top, int depth) {
        Config inherited = new Config(null, new LinkedHashMap<>(), here);
        if (depth >= BARREL_DEPTH) {
            return inherited;
        }
        for (String name : strings(top.get("extends"))) {
            Config parent = parentConfig(here, name, depth + 1);
            if (parent != null) {
                inherited = overlay(inherited, parent);
            }
        }
        // a solution-style config (files: [], references) keeps its paths in the project it points
        // to
        if (top.get("references") instanceof List<?> refs) {
            for (Object ref : refs) {
                Config referenced = ref instanceof Map<?, ?> r ? referenced(here, r, depth) : null;
                if (referenced != null && inherited.paths().isEmpty()) {
                    inherited = overlay(inherited, referenced);
                }
            }
        }
        return inherited;
    }

    private @Nullable Config referenced(String here, Map<?, ?> ref, int depth) {
        if (!(ref.get("path") instanceof String path)) {
            return null;
        }
        String target = join(here, path);
        return load(target.endsWith(".json") ? target : target + "/tsconfig.json", depth + 1);
    }

    /** What a config file sets itself: a base URL and a whole paths table, each only if present. */
    private static Config own(String here, Map<?, ?> options) {
        String baseUrl = options.get("baseUrl") instanceof String b ? join(here, b) : null;
        Map<String, List<String>> paths = new LinkedHashMap<>();
        if (options.get("paths") instanceof Map<?, ?> given) {
            for (var e : given.entrySet()) {
                paths.put(String.valueOf(e.getKey()), strings(e.getValue()));
            }
        }
        return new Config(baseUrl, paths, here);
    }

    /** The base with what the over config sets: its base URL, and its paths table whole. */
    private static Config overlay(Config base, Config over) {
        boolean paths = !over.paths().isEmpty();
        return new Config(
                over.baseUrl() != null ? over.baseUrl() : base.baseUrl(),
                paths ? over.paths() : base.paths(),
                paths ? over.pathsDir() : base.pathsDir());
    }

    /** A string or a list of strings as a list. */
    private static List<String> strings(@Nullable Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof String one) {
            out.add(one);
        } else if (value instanceof List<?> many) {
            for (Object o : many) {
                if (o instanceof String str) {
                    out.add(str);
                }
            }
        }
        return out;
    }

    private @Nullable Config parentConfig(String here, String name, int depth) {
        // a package name (no leading dot) is not read: it lives in node_modules
        if (!name.startsWith(".")) {
            return null;
        }
        String joined = join(here, name);
        if (joined == null) {
            return null;
        }
        String path = joined.endsWith(".json") ? joined : joined + ".json";
        return Files.isRegularFile(root.resolve(path)) ? load(path, depth) : null;
    }

    // ---- names

    /** What a name used at the top level of a file refers to, or null. */
    public @Nullable Binding bind(String file, String name) {
        return bind(file, name, 0);
    }

    private @Nullable Binding bind(String file, String name, int depth) {
        Facts f = facts(file);
        if (f.decls().contains(name)) {
            return new Binding(file, name);
        }
        Imp imp = f.imports().get(name);
        if (imp == null) {
            return null;
        }
        String target = module(file, imp.spec());
        if (target == null) {
            return null;
        }
        return NAMESPACE.equals(imp.name())
                ? new Binding(target, NAMESPACE)
                : export(target, imp.name(), depth);
    }

    /**
     * The class a top-level {@code const name = new Cls(...)} makes, as the name is used in a file
     * (here or imported); null when the name holds anything else or the class is not found.
     */
    public @Nullable Binding instanceOf(String file, String name) {
        Binding b = bind(file, name);
        WebNode value = b == null ? null : values(b.file()).consts().get(b.name());
        WebNode ctor =
                value != null && "new_expression".equals(value.kind())
                        ? value.child("constructor")
                        : null;
        return ctor == null || !"identifier".equals(ctor.kind())
                ? null
                : bind(b.file(), ctor.text());
    }

    /**
     * The class a property chain on a top-level name holds: the name is {@code new Cls(...)}, an
     * object literal, or a call of a function whose one {@code return} is an object literal; each
     * property is a key of that object (nested objects follow) and the last value is {@code new
     * Cls(...)}. Null when any step is not exactly that.
     */
    public @Nullable Binding classAt(String file, String name, List<String> props) {
        Binding b = bind(file, name);
        if (b == null) {
            return null;
        }
        Facts f = values(b.file());
        Binding home = b;
        WebNode value = f.consts().get(b.name());
        if (value == null && f.calls().containsKey(b.name())) {
            WebNode callee = f.calls().get(b.name()).child("function");
            home = callee == null ? null : bind(b.file(), callee.text());
            WebNode body = home == null ? null : values(home.file()).functions().get(home.name());
            value = body == null ? null : returnedObject(body);
        }
        value = descend(value, props);
        WebNode ctor =
                value != null && "new_expression".equals(value.kind())
                        ? value.child("constructor")
                        : null;
        boolean named = home != null && ctor != null && "identifier".equals(ctor.kind());
        return named ? bind(home.file(), ctor.text()) : null;
    }

    /** The value at the end of a property chain through nested object literals, or null. */
    private static @Nullable WebNode descend(@Nullable WebNode start, List<String> props) {
        WebNode value = start;
        for (String p : props) {
            value =
                    value == null || !"object".equals(value.kind())
                            ? null
                            : Requests.pair(value, p);
        }
        return value;
    }

    /** The object literal the one top-level {@code return} of a body gives, or null. */
    private static @Nullable WebNode returnedObject(WebNode body) {
        List<WebNode> returns =
                body.children().stream().filter(c -> "return_statement".equals(c.kind())).toList();
        if (returns.size() != 1) {
            return null;
        }
        return returns.get(0).children().stream()
                .filter(c -> c.named() && "object".equals(c.kind()))
                .findFirst()
                .orElse(null);
    }

    /** What a file exports as {@code name}, or null. */
    public @Nullable Binding export(String file, String name) {
        return export(file, name, 0);
    }

    private @Nullable Binding export(String file, String name, int depth) {
        if (depth > BARREL_DEPTH) {
            return null;
        }
        Facts f = facts(file);
        Exp own = f.exports().get(name);
        if (own != null) {
            return own(file, own, depth);
        }
        if ("default".equals(name)) {
            return null;
        }
        Set<Binding> found = new HashSet<>();
        for (String star : f.stars()) {
            String target = module(file, star);
            Binding b =
                    target == null || !mayExport(target, name)
                            ? null
                            : export(target, name, depth + 1);
            if (b != null) {
                found.add(b);
            }
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /**
     * False when a file's text proves it exports no {@code name}: no mention and no star re-export.
     */
    private boolean mayExport(String file, String name) {
        // the words are kept per file: a barrel is asked once per name; null means a star re-export
        Optional<Set<String>> words =
                barrels.computeIfAbsent(
                        file,
                        f -> {
                            try {
                                String read = Files.readString(root.resolve(f));
                                if (STAR_EXPORT.matcher(read).find()) {
                                    return Optional.empty();
                                }
                                Set<String> out = new HashSet<>();
                                Matcher m = WORD.matcher(read);
                                while (m.find()) {
                                    out.add(m.group());
                                }
                                return Optional.of(out);
                            } catch (IOException | RuntimeException e) {
                                return Optional.empty();
                            }
                        });
        return words.isEmpty() || words.get().contains(name);
    }

    private @Nullable Binding own(String file, Exp exp, int depth) {
        if (exp.spec() == null) {
            return bind(file, exp.name(), depth + 1);
        }
        String target = module(file, exp.spec());
        if (target == null) {
            return null;
        }
        return NAMESPACE.equals(exp.name())
                ? new Binding(target, NAMESPACE)
                : export(target, exp.name(), depth + 1);
    }

    /** The string a top-level constant holds, folded through its own imports, or null. */
    public @Nullable String constant(String file, String name) {
        Binding b = bind(file, name);
        return b == null ? null : constant(b, new HashSet<>());
    }

    private @Nullable String constant(Binding b, Set<Binding> active) {
        WebNode value = values(b.file()).consts().get(b.name());
        if (value == null || !active.add(b)) {
            return null;
        }
        try {
            return Fold.fold(value, new FileScope(b.file(), active));
        } finally {
            active.remove(b);
        }
    }

    /** The names visible at the top level of a file, for {@link Fold}. */
    public Fold.Scope scope(String file) {
        return new FileScope(file, new HashSet<>());
    }

    private final class FileScope implements Fold.Scope {
        private final String file;
        private final Set<Binding> active;

        FileScope(String file, Set<Binding> active) {
            this.file = Objects.requireNonNull(file);
            this.active = Objects.requireNonNull(active);
        }

        @Override
        public @Nullable String value(String name) {
            Binding b = bind(file, name);
            return b == null ? null : constant(b, active);
        }

        /** A property of a constant object literal, folded in the file that declares it. */
        private @Nullable String objectMember(Binding object, String property) {
            WebNode value = values(object.file()).consts().get(object.name());
            WebNode member =
                    value == null || !"object".equals(value.kind())
                            ? null
                            : Requests.pair(value, property);
            if (member == null || !active.add(object)) {
                return null;
            }
            try {
                return Fold.fold(member, new FileScope(object.file(), active));
            } finally {
                active.remove(object);
            }
        }

        @Override
        public @Nullable String member(String object, String property) {
            Binding ns = bind(file, object);
            if (ns != null && !NAMESPACE.equals(ns.name())) {
                return objectMember(ns, property);
            }
            if (ns == null) {
                return null;
            }
            Binding b = export(ns.file(), property);
            return b == null ? null : constant(b, active);
        }
    }

    // ---- facts of one file

    private Facts facts(String file) {
        return facts.computeIfAbsent(file, f -> read(f, false));
    }

    private Facts values(String file) {
        return values.computeIfAbsent(file, f -> read(f, true));
    }

    /** What a name resolves through: imports, exports and top-level names; cheap, no bodies. */
    /** Compiles the cheap query for each language of the files ahead of its first use. */
    public void warm(List<String> files) {
        Map<Syntax.Lang, String> sample = new java.util.EnumMap<>(Syntax.Lang.class);
        for (String f : files) {
            Syntax.Lang lang = Syntax.langOf(f);
            if (lang != null && lang != Syntax.Lang.HTML) {
                sample.putIfAbsent(lang, f);
            }
        }
        sample.values().parallelStream().forEach(f -> syntax.warm(f, lightPatterns()));
    }

    private static String lightPatterns() {
        return "(program (import_statement) @i)"
                // what is exported without a declaration or a value (those carry bodies)
                + " (program (export_statement !declaration !value) @e) (program (export_statement"
                + " declaration: (lexical_declaration (variable_declarator name: (identifier)"
                + " @xn)))) (program (export_statement declaration: [(function_declaration name:"
                + " (_) @xn) (class_declaration name: (_) @xn)])) (program (lexical_declaration"
                + " (variable_declarator name: (identifier) @n))) (program [(function_declaration"
                + " name: (_) @n) (class_declaration name: (_) @n)])";
    }

    /** The values and bodies of a file, read only for a file whose values are asked. */
    private static String heavyPatterns() {
        return "(program (lexical_declaration kind: \"const\" (variable_declarator"
                + " name: (identifier) @cn value: ["
                + FOLDABLE
                + "] @cv)))"
                + " (program (export_statement declaration: (lexical_declaration kind: \"const\""
                + " (variable_declarator name: (identifier) @xcn value: ["
                + FOLDABLE
                + "] @xcv))))"
                // a constant made by calling a function by name, and the functions with a body
                + " (program (lexical_declaration kind: \"const\" (variable_declarator"
                + " name: (identifier) @kn value: (call_expression function: (identifier))"
                + " @kv)))"
                + " (program (function_declaration name: (identifier) @dn body: (statement_block)"
                + " @db))"
                + " (program (export_statement declaration: (function_declaration"
                + " name: (identifier) @dn body: (statement_block) @db)))";
    }

    private Facts read(String file, boolean heavy) {
        Map<String, Imp> imports = new LinkedHashMap<>();
        Map<String, Exp> exports = new LinkedHashMap<>();
        List<String> stars = new ArrayList<>();
        Set<String> decls = new HashSet<>();
        Map<String, WebNode> consts = new LinkedHashMap<>();
        Map<String, WebNode> calls = new LinkedHashMap<>();
        Map<String, WebNode> functions = new LinkedHashMap<>();
        Syntax.Lang lang = Syntax.langOf(file);
        String text;
        try {
            text = Files.readString(root.resolve(file));
        } catch (IOException | RuntimeException e) {
            return new Facts(imports, exports, stars, decls, consts, calls, functions);
        }
        if (lang == null || lang == Syntax.Lang.HTML) {
            return new Facts(imports, exports, stars, decls, consts, calls, functions);
        }
        for (Map<String, WebNode> row :
                syntax.query(file, text, heavy ? heavyPatterns() : lightPatterns())) {
            if (row.containsKey("i")) {
                readImport(row.get("i"), imports);
            } else if (row.containsKey("e")) {
                readExport(row.get("e"), exports, stars);
            } else if (row.containsKey("kn")) {
                calls.put(row.get("kn").text(), row.get("kv"));
            } else if (row.containsKey("dn")) {
                functions.put(row.get("dn").text(), row.get("db"));
            } else if (row.containsKey("xcn")) {
                String name = row.get("xcn").text();
                exports.put(name, new Exp(null, name));
                decls.add(name);
                consts.put(name, row.get("xcv"));
            } else if (row.containsKey("xn")) {
                String name = row.get("xn").text();
                exports.put(name, new Exp(null, name));
                decls.add(name);
            } else if (row.containsKey("cn")) {
                decls.add(row.get("cn").text());
                consts.put(row.get("cn").text(), row.get("cv"));
            } else if (row.containsKey("n")) {
                decls.add(row.get("n").text());
            }
        }
        return new Facts(imports, exports, stars, decls, consts, calls, functions);
    }

    private static @Nullable String source(WebNode statement) {
        WebNode source = statement.child("source");
        return source == null ? null : Fold.fold(source, Fold.Scope.NONE);
    }

    private static void readImport(WebNode statement, Map<String, Imp> imports) {
        String spec = source(statement);
        if (spec == null) {
            return;
        }
        for (WebNode clause : statement.children()) {
            if ("import_clause".equals(clause.kind())) {
                clause.children().forEach(part -> importPart(part, spec, imports));
            }
        }
    }

    private static void importPart(WebNode part, String spec, Map<String, Imp> imports) {
        switch (part.kind()) {
            case "identifier" -> imports.put(part.text(), new Imp(spec, "default"));
            case "namespace_import" -> {
                for (WebNode id : part.children()) {
                    if ("identifier".equals(id.kind())) {
                        imports.put(id.text(), new Imp(spec, NAMESPACE));
                    }
                }
            }
            case "named_imports" -> part.children().forEach(s -> importSpecifier(s, spec, imports));
            default -> {}
        }
    }

    private static void importSpecifier(WebNode s, String spec, Map<String, Imp> imports) {
        WebNode name = s.child("name");
        WebNode alias = s.child("alias");
        if ("import_specifier".equals(s.kind())
                && name != null
                && "identifier".equals(name.kind())) {
            imports.put(alias == null ? name.text() : alias.text(), new Imp(spec, name.text()));
        }
    }

    private static void readExport(
            WebNode statement, Map<String, Exp> exports, List<String> stars) {
        String spec = source(statement);
        for (WebNode part : statement.children()) {
            if ("*".equals(part.kind()) && spec != null) {
                stars.add(spec);
            } else if ("namespace_export".equals(part.kind()) && spec != null) {
                for (WebNode id : part.children()) {
                    if ("identifier".equals(id.kind())) {
                        exports.put(id.text(), new Exp(spec, NAMESPACE));
                    }
                }
            } else if ("export_clause".equals(part.kind())) {
                part.children().forEach(s -> exportSpecifier(s, spec, exports));
            }
        }
    }

    private static void exportSpecifier(
            WebNode s, @Nullable String spec, Map<String, Exp> exports) {
        WebNode name = s.child("name");
        WebNode alias = s.child("alias");
        if ("export_specifier".equals(s.kind()) && name != null && name.text() != null) {
            exports.put(alias == null ? name.text() : alias.text(), new Exp(spec, name.text()));
        }
    }
}
