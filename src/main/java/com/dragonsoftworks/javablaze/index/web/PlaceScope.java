package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The names at a place in a file: the parameters of the function around it as stand-ins, the one
 * local that declares what a name means there (kept only when its later assignments add a query),
 * the members of the class around it as an instance of {@code self} holds them, else the top of the
 * file. What is not known but comes from outside the function (a constant, a field, the
 * environment) is a base.
 */
final class PlaceScope implements Fold.Scope {

    private static final String THIS = "this";
    private static final String CONSTRUCTOR = "constructor";

    private final Requests requests;
    private final Resolve resolve;
    private final String file;
    private final int at;
    private final FileInfo.@Nullable Fn around;
    private final ClassFacts.@Nullable Type self;
    private final Map<String, String> bound;
    private final Set<String> active;

    /** The names at an offset; {@code around} is null where no parameter may stand in. */
    PlaceScope(
            Requests requests,
            String file,
            int at,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self) {
        this(requests, file, at, around, self, Map.of(), new HashSet<>());
    }

    private PlaceScope(
            Requests requests,
            String file,
            int at,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self,
            Map<String, String> bound,
            Set<String> active) {
        this.requests = Objects.requireNonNull(requests);
        this.resolve = requests.resolve();
        this.file = Objects.requireNonNull(file);
        this.at = at;
        this.around = around;
        this.self = self;
        this.bound = Objects.requireNonNull(bound);
        this.active = Objects.requireNonNull(active);
    }

    private PlaceScope moved(int to) {
        return new PlaceScope(requests, file, to, around, self, bound, active);
    }

    private PlaceScope holding(String name, String text) {
        Map<String, String> more = new HashMap<>(bound);
        more.put(name, text);
        return new PlaceScope(requests, file, at, around, self, more, active);
    }

    private FileInfo info() {
        return requests.info(file);
    }

    private boolean local(String name) {
        return at >= 0 && info().scopes().local(name, at);
    }

    /** What a node stands for, or null when nothing of it is known or it holds itself. */
    private @Nullable String fold(String key, WebNode node, PlaceScope names) {
        if (!active.add(key)) {
            return null;
        }
        try {
            String text = Fold.foldOpen(node, names);
            return Fold.ANY.equals(text) ? null : text;
        } finally {
            active.remove(key);
        }
    }

    private String key(WebNode node) {
        return file + ":" + node.start();
    }

    // ---- names

    @Override
    public @Nullable String value(String name) {
        String given = bound.get(name);
        if (given != null) {
            return given;
        }
        if (!local(name)) {
            return top(name);
        }
        FileInfo info = info();
        int slot = around == null ? -1 : around.params().indexOf(name);
        if (slot >= 0 && info.scopes().boundBy(name, around.start(), around.end(), at)) {
            return CONSTRUCTOR.equals(around.name()) ? parameter(slot) : Slots.of(slot);
        }
        List<FileInfo.Decl> hits = info.declared(name, at);
        if (hits.size() != 1) {
            return null;
        }
        FileInfo.Decl hit = hits.get(0);
        String base = fold(key(hit.value()), hit.value(), moved(hit.at()));
        return base != null && addsQueryOnly(name, hit.at(), base) ? base : null;
    }

    /** Whether every later assignment to a name only appends a query to what it held. */
    private boolean addsQueryOnly(String name, int declared, String base) {
        for (FileInfo.Assign a : info().assigned(name, declared)) {
            PlaceScope here = moved(a.at());
            String text = Fold.foldOpen(a.value(), a.plus() ? here : here.holding(name, base));
            String tail = text == null ? null : a.plus() ? text : after(text, base);
            if (tail == null || !(tail.startsWith("?") || tail.startsWith("&"))) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable String after(String text, String base) {
        return text.startsWith(base) ? text.substring(base.length()) : null;
    }

    /** What a name at the top of the file holds: null when it is not declared or imported. */
    private @Nullable String top(String name) {
        Resolve.Binding b = resolve.bind(file, name);
        return b == null ? null : constant(b);
    }

    private String constant(Resolve.Binding b) {
        String text = resolve.constant(b.file(), b.name());
        if (text != null) {
            return text;
        }
        WebNode value = resolve.declared(b);
        return value != null && Tokens.isToken(value)
                ? injected(requests.tokens().of(b, value))
                : based(b.file(), value);
    }

    /** What the providers of a token agree on, else a base. */
    private String injected(List<Tokens.Value> values) {
        Set<String> texts = new HashSet<>();
        values.forEach(v -> texts.add(based(v.file(), v.node())));
        return texts.size() == 1 ? texts.iterator().next() : Requests.BASE;
    }

    /** What an expression at the top of a file says; the leading part it cannot read is a base. */
    private String based(String where, @Nullable WebNode node) {
        String text =
                node == null
                        ? null
                        : fold(
                                where + ":" + node.start(),
                                node,
                                new PlaceScope(
                                        requests,
                                        where,
                                        node.start(),
                                        null,
                                        null,
                                        Map.of(),
                                        active));
        if (text == null) {
            return Requests.BASE;
        }
        return text.startsWith(Fold.ANY)
                ? Requests.BASE + text.substring(Fold.ANY.length())
                : Requests.withoutUnknownHost(text);
    }

    @Override
    public String unread(WebNode part) {
        WebNode root = Fold.root(part);
        boolean outside =
                switch (root.kind()) {
                    case "this", "import", "meta_property" -> true;
                    case "identifier" ->
                            root.text() != null
                                    && !bound.containsKey(root.text())
                                    && !local(root.text());
                    default -> false;
                };
        return outside ? Requests.BASE : Fold.ANY;
    }

    // ---- members

    @Override
    public @Nullable String member(String object, String property) {
        if (THIS.equals(object)) {
            ClassFacts.Type type = instance();
            return type == null ? null : own(type, property);
        }
        // a local object is not the one of that name at the top
        return local(head(object)) ? localMember(object, property) : topMember(object, property);
    }

    private @Nullable String localMember(String object, String property) {
        WebNode value = inObject(object, property);
        return value == null || FileInfo.isFunction(value)
                ? null
                : fold(key(value), value, moved(value.start()));
    }

    /** The first name of a chain {@code a.b.c}. */
    private static String head(String chain) {
        int dot = chain.indexOf('.');
        return dot < 0 ? chain : chain.substring(0, dot);
    }

    /** What a chain on an object literal of this file holds, or null. */
    private @Nullable WebNode inObject(String object, String property) {
        List<String> names = List.of((object + "." + property).split("\\."));
        FileInfo.Decl held = info().object(names.get(0), at);
        return held == null ? null : Resolve.descend(held.value(), names.subList(1, names.size()));
    }

    /** What a chain on a top-level constant holds, in the file that declares it, or null. */
    private Tokens.@Nullable Value inConstant(String object, String property) {
        List<String> names = List.of((object + "." + property).split("\\."));
        Resolve.Binding b = resolve.bind(file, names.get(0));
        int next = 1;
        if (b != null && FileFacts.NAMESPACE.equals(b.name())) {
            b = resolve.export(b.file(), names.get(1));
            next = 2;
        }
        if (b == null || next == names.size()) {
            return null;
        }
        WebNode first = resolve.property(b, names.get(next));
        WebNode value = Resolve.descend(first, names.subList(next + 1, names.size()));
        return value == null ? null : new Tokens.Value(b.file(), value);
    }

    private @Nullable String topMember(String object, String property) {
        if (object.indexOf('.') >= 0) {
            Tokens.Value held = inConstant(object, property);
            return held == null ? null : based(held.file(), held.node());
        }
        Resolve.Binding b = resolve.bind(file, object);
        if (b == null) {
            return null;
        }
        if (FileFacts.NAMESPACE.equals(b.name())) {
            Resolve.Binding exported = resolve.export(b.file(), property);
            return exported == null ? null : constant(exported);
        }
        ClassFacts.Type type = requests.classes().type(b);
        if (type == null) {
            String text = resolve.scope(file).member(object, property);
            // an imported object whose property is not a constant (a runtime config value)
            return text == null ? based(b.file(), resolve.property(b, property)) : text;
        }
        String text = member(type, property, true);
        return text == null ? Requests.BASE : text;
    }

    /** The class whose instance {@code this} is here: {@code self}, or the class around. */
    private ClassFacts.@Nullable Type instance() {
        ClassFacts.Type here = at < 0 ? null : requests.classes().facts(file).at(at);
        return self != null && requests.classes().chain(self).contains(here) ? self : here;
    }

    /** What {@code this.name} holds; in a static method it is a static member. */
    private @Nullable String own(ClassFacts.Type type, String name) {
        String text = member(type, name, false);
        return text == null ? member(type, name, true) : text;
    }

    private @Nullable String member(ClassFacts.Type type, String name, boolean isStatic) {
        Classes.Source from = requests.classes().value(type, name, isStatic);
        if (from == null) {
            return null;
        }
        ClassFacts.Type owner = from.owner();
        WebNode node = from.member().node();
        if (node == null) {
            return parameter(type, owner, from.member().index());
        }
        return stated(owner, node, type, from.member().kind() == ClassFacts.Kind.ASSIGNED);
    }

    /** What an expression of a class says; the parameters of its constructor may stand in it. */
    private @Nullable String stated(
            ClassFacts.Type owner, WebNode node, ClassFacts.Type as, boolean constructor) {
        String key = owner.file() + ":" + node.start();
        FileInfo.Fn fn = constructor ? requests.info(owner.file()).enclosing(node.start()) : null;
        return fold(
                key,
                node,
                new PlaceScope(requests, owner.file(), node.start(), fn, as, Map.of(), active));
    }

    /** What a parameter of the constructor around this place holds. */
    private @Nullable String parameter(int index) {
        ClassFacts.Type here = requests.classes().facts(file).at(at);
        ClassFacts.Type type = instance();
        return here == null || type == null ? null : parameter(type, here, index);
    }

    private @Nullable String parameter(ClassFacts.Type type, ClassFacts.Type owner, int index) {
        Classes.Given given = requests.classes().given(type, owner, index);
        return given == null ? null : stated(given.owner(), given.node(), type, true);
    }

    // ---- calls

    @Override
    public @Nullable String call(String callee, List<String> args) {
        int dot = callee.lastIndexOf('.');
        String object = dot < 0 ? "" : callee.substring(0, dot);
        String name = callee.substring(dot + 1);
        if (THIS.equals(object)) {
            ClassFacts.Type type = instance();
            return type == null ? null : ownMethod(type, name, args);
        }
        if (HttpRules.INJECT.equals(callee) && !args.isEmpty() && !local(callee)) {
            return args.get(0);
        }
        FileInfo.Function here =
                dot < 0 ? info().function(name, at) : function(inObject(object, name));
        if (here != null) {
            return run(file, here.params(), here.body(), args, self);
        }
        if (local(head(callee))) {
            return null;
        }
        ClassFacts.Type type = dot < 0 ? null : classNamed(object);
        return type == null ? imported(object, name, args) : method(type, name, args, true);
    }

    private static FileInfo.@Nullable Function function(@Nullable WebNode value) {
        return value == null ? null : FileInfo.function(value);
    }

    /** What a function at the top of a file gives, or one a constant object there holds. */
    private @Nullable String imported(String object, String name, List<String> args) {
        Tokens.Value held = object.isEmpty() ? null : inConstant(object, name);
        if (held != null) {
            FileInfo.Function made = function(held.node());
            return made == null ? null : run(held.file(), made.params(), made.body(), args, null);
        }
        Resolve.Binding b = resolve.bind(file, object.isEmpty() ? name : object);
        if (b != null && FileFacts.NAMESPACE.equals(b.name())) {
            b = resolve.export(b.file(), name);
        } else if (!object.isEmpty()) {
            return null;
        }
        FileInfo.Function made = b == null ? null : requests.info(b.file()).function(b.name(), -1);
        return made == null ? null : run(b.file(), made.params(), made.body(), args, null);
    }

    private ClassFacts.@Nullable Type classNamed(String name) {
        return requests.classes().type(resolve.bind(file, name));
    }

    /** What {@code this.name(...)} gives; in a static method it is a static method. */
    private @Nullable String ownMethod(ClassFacts.Type type, String name, List<String> args) {
        String text = method(type, name, args, false);
        return text == null ? method(type, name, args, true) : text;
    }

    private @Nullable String method(
            ClassFacts.Type type, String name, List<String> args, boolean isStatic) {
        Classes.Source from = requests.classes().method(type, name, isStatic);
        return from == null
                ? null
                : run(
                        from.owner().file(),
                        from.member().params(),
                        from.member().node(),
                        args,
                        type);
    }

    /** What the one expression a function returns gives for these arguments. */
    private @Nullable String run(
            String where,
            List<String> params,
            @Nullable WebNode body,
            List<String> args,
            ClassFacts.@Nullable Type as) {
        if (body == null) {
            return null;
        }
        Map<String, String> given = new HashMap<>();
        for (int i = 0; i < params.size(); i++) {
            given.put(params.get(i), i < args.size() ? args.get(i) : Fold.ANY);
        }
        return fold(
                where + ":" + body.start(),
                body,
                new PlaceScope(requests, where, body.start(), null, as, given, active));
    }
}
