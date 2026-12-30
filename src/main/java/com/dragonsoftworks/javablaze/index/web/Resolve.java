package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    // regex: the names a file mentions, and a re-export of all of another file
    private static final Pattern WORD = Pattern.compile("[\\w$]+");
    private static final Pattern STAR_EXPORT = Pattern.compile("export\\s*\\*");

    /** A name declared in a file, or with {@code name} "*" the namespace of a whole file. */
    public record Binding(String file, String name) {}

    private final Syntax syntax;
    private final Path root;
    private final Modules modules;
    private final Map<String, FileFacts> facts = new ConcurrentHashMap<>();
    private final Map<String, FileFacts> values = new ConcurrentHashMap<>();
    private final Map<String, Optional<Set<String>>> words = new ConcurrentHashMap<>();

    public Resolve(Syntax syntax, Path root) {
        this(syntax, root, List.of());
    }

    public Resolve(Syntax syntax, Path root, List<String> files) {
        this.syntax = Objects.requireNonNull(syntax);
        this.root = Objects.requireNonNull(root);
        this.modules = new Modules(root, files);
    }

    /** The file an import specifier names from a file, or null (external, missing, ambiguous). */
    public @Nullable String module(String from, String spec) {
        return modules.module(from, spec);
    }

    /** What a name used at the top level of a file refers to, or null. */
    public @Nullable Binding bind(String file, String name) {
        return bind(file, name, 0);
    }

    private @Nullable Binding bind(String file, String name, int depth) {
        FileFacts f = facts(file);
        if (f.decls().contains(name)) {
            return new Binding(file, name);
        }
        FileFacts.Imp imp = f.imports().get(name);
        if (imp == null) {
            return null;
        }
        String target = modules.module(file, imp.spec());
        if (target == null) {
            return null;
        }
        return FileFacts.NAMESPACE.equals(imp.name())
                ? new Binding(target, FileFacts.NAMESPACE)
                : export(target, imp.name(), depth);
    }

    /**
     * The class a top-level {@code const name = new Cls(...)} makes, as the name is used in a file
     * (here or imported); null when the name holds anything else or the class is not found.
     */
    public @Nullable Binding instanceOf(String file, String name) {
        Binding b = bind(file, name);
        WebNode value = b == null ? null : declared(b);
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
        FileFacts f = values(b.file());
        Binding home = b;
        WebNode value = declared(b);
        // a constant made by calling a function by name holds what that function returns
        if (f.calls().containsKey(b.name())) {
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

    /** The value at the end of a property chain through nested objects and arrays, or null. */
    static @Nullable WebNode descend(@Nullable WebNode start, List<String> props) {
        WebNode value = start;
        for (String p : props) {
            WebNode object = value == null ? null : Fold.unwrap(value);
            if (object == null) {
                return null;
            }
            if ("object".equals(object.kind())) {
                value = Requests.pair(object, p);
            } else if ("array".equals(object.kind()) && p.matches("\\d+")) {
                List<WebNode> items = FileInfo.named(object);
                int index = Integer.parseInt(p);
                value = index < items.size() ? items.get(index) : null;
            } else {
                return null;
            }
        }
        return value;
    }

    /**
     * The chain {@code object.key} that names the function starting at an offset, when it is a
     * value in a top-level constant object literal; else null.
     */
    @Nullable String objectKey(String file, int function) {
        for (Map.Entry<String, WebNode> c : values(file).consts().entrySet()) {
            String key = objectKey(c.getKey(), c.getValue(), function);
            if (key != null) {
                return key;
            }
        }
        return null;
    }

    private static @Nullable String objectKey(String name, WebNode value, int function) {
        WebNode object = Fold.unwrap(value);
        if (!"object".equals(object.kind())) {
            return FileInfo.isFunction(object) && object.start() == function ? name : null;
        }
        return object.children().stream()
                .map(c -> entryKey(name, c, function))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /** The same for one property or method of the object {@code name}. */
    private static @Nullable String entryKey(String name, WebNode entry, int function) {
        boolean method = "method_definition".equals(entry.kind());
        String key = Requests.keyOf(entry.child(method ? "name" : "key"));
        WebNode held = method ? entry : entry.child("value");
        return key == null || held == null ? null : objectKey(name + "." + key, held, function);
    }

    /** The object literal the one top-level {@code return} of a body gives, or null. */
    private static @Nullable WebNode returnedObject(WebNode body) {
        List<WebNode> returns =
                body.children().stream().filter(c -> "return_statement".equals(c.kind())).toList();
        if (returns.size() != 1) {
            return null;
        }
        return returns.get(0).children().stream()
                .filter(WebNode::named)
                .map(Fold::unwrap)
                .filter(c -> "object".equals(c.kind()))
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
        FileFacts f = facts(file);
        FileFacts.Exp own = f.exports().get(name);
        if (own != null) {
            return own(file, own, depth);
        }
        if (FileFacts.DEFAULT.equals(name)) {
            return null;
        }
        Set<Binding> found = new HashSet<>();
        for (String star : f.stars()) {
            String target = modules.module(file, star);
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
        // the words are kept per file: a barrel is asked once per name
        return words.computeIfAbsent(file, this::wordsOf).map(w -> w.contains(name)).orElse(true);
    }

    /** The words of a file; empty when it re-exports all of another file or cannot be read. */
    private Optional<Set<String>> wordsOf(String file) {
        String text = RepoFiles.read(root, file);
        if (text == null || STAR_EXPORT.matcher(text).find()) {
            return Optional.empty();
        }
        Set<String> out = new HashSet<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return Optional.of(out);
    }

    private @Nullable Binding own(String file, FileFacts.Exp exp, int depth) {
        if (exp.spec() == null) {
            return bind(file, exp.name(), depth + 1);
        }
        String target = modules.module(file, exp.spec());
        if (target == null) {
            return null;
        }
        return FileFacts.NAMESPACE.equals(exp.name())
                ? new Binding(target, FileFacts.NAMESPACE)
                : export(target, exp.name(), depth + 1);
    }

    /** The string a top-level constant holds, folded through its own imports, or null. */
    public @Nullable String constant(String file, String name) {
        Binding b = bind(file, name);
        return b == null ? null : constant(b, new HashSet<>());
    }

    /** The value a top-level constant is declared with, or null when it is not read. */
    @Nullable WebNode declared(Binding b) {
        WebNode value = stored(b);
        return value == null
                ? null
                : new Nodes(this, null).value(new Nodes.At(b.file(), value, null, false)).node();
    }

    /** The same as the file keeps it, a destructuring default not yet chosen. */
    @Nullable WebNode stored(Binding b) {
        return values(b.file()).consts().get(b.name());
    }

    /** The value of a property of a top-level constant object literal or an enum, or null. */
    @Nullable WebNode property(Binding object, String property) {
        WebNode value = declared(object);
        return value == null ? null : property(value, property);
    }

    /** The same for an object, array or enum itself. */
    static @Nullable WebNode property(WebNode value, String property) {
        return "enum_declaration".equals(value.kind())
                ? enumMember(value, property)
                : descend(value, List.of(property));
    }

    private static @Nullable WebNode enumMember(WebNode declared, String name) {
        WebNode body = declared.child("body");
        for (WebNode c : body == null ? List.<WebNode>of() : body.children()) {
            if ("enum_assignment".equals(c.kind())
                    && name.equals(Requests.keyOf(c.child("name")))) {
                return c.child("value");
            }
        }
        return null;
    }

    private @Nullable String constant(Binding b, Set<Binding> active) {
        WebNode value = declared(b);
        if (value == null || !active.add(b)) {
            return null;
        }
        try {
            return Fold.fold(value, new FileScope(b.file(), active));
        } finally {
            active.remove(b);
        }
    }

    /** An enum member folded with the other members of its enum in scope. */
    private @Nullable String enumValue(
            Binding object, WebNode declared, String name, Set<Binding> active) {
        WebNode member = enumMember(declared, name);
        Binding key = new Binding(object.file(), "#enum:" + declared.start() + ":" + name);
        if (member == null || !active.add(key)) {
            return null;
        }
        try {
            return Fold.fold(member, new FileScope(object.file(), active, declared, object));
        } finally {
            active.remove(key);
        }
    }

    /** The names visible at the top level of a file, for {@link Fold}. */
    public Fold.Scope scope(String file) {
        return new FileScope(file, new HashSet<>());
    }

    private final class FileScope implements Fold.Scope {
        private final String file;
        private final Set<Binding> active;
        private final @Nullable WebNode enumDecl;
        private final @Nullable Binding enumOwner;

        FileScope(String file, Set<Binding> active) {
            this(file, active, null, null);
        }

        FileScope(
                String file,
                Set<Binding> active,
                @Nullable WebNode enumDecl,
                @Nullable Binding enumOwner) {
            this.file = Objects.requireNonNull(file);
            this.active = Objects.requireNonNull(active);
            this.enumDecl = enumDecl;
            this.enumOwner = enumOwner;
        }

        @Override
        public @Nullable String value(String name) {
            if (enumDecl != null && enumOwner != null && enumMember(enumDecl, name) != null) {
                return enumValue(enumOwner, enumDecl, name, active);
            }
            Binding b = bind(file, name);
            return b == null ? null : constant(b, active);
        }

        /** A property of a constant object literal or an enum, folded in its own file. */
        private @Nullable String objectMember(Binding object, String property) {
            WebNode declared = declared(object);
            if (declared != null && "enum_declaration".equals(declared.kind())) {
                return enumValue(object, declared, property, active);
            }
            WebNode member = property(object, property);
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
            if (ns != null && !FileFacts.NAMESPACE.equals(ns.name())) {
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

    private FileFacts facts(String file) {
        return facts.computeIfAbsent(file, f -> FileFacts.names(syntax, root, f));
    }

    private FileFacts values(String file) {
        return values.computeIfAbsent(file, f -> FileFacts.values(syntax, root, f));
    }

    /** Compiles the cheap query for each language of the files ahead of its first use. */
    public void warm(List<String> files) {
        Map<Syntax.Lang, String> sample = new EnumMap<>(Syntax.Lang.class);
        for (String f : files) {
            Syntax.Lang lang = Syntax.langOf(f);
            if (lang != null && lang != Syntax.Lang.HTML) {
                sample.putIfAbsent(lang, f);
            }
        }
        sample.values().parallelStream().forEach(f -> syntax.warm(f, FileFacts.lightPatterns()));
    }
}
