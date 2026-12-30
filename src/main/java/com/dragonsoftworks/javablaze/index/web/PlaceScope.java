package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The names at a place in a file: the parameters of the function around it as stand-ins, the one
 * local that declares what a name means there with the assignments before that place, the members
 * of the class around it as an instance of {@code self} holds them, else the top of the file. What
 * is not known but comes from outside the function (a constant, a field, the environment) is a
 * base.
 */
final class PlaceScope implements Fold.Values {

    private static final String THIS = "this";
    private static final String CONSTRUCTOR = "constructor";

    /** Marks an assignment among what is being read. */
    private static final String ASSIGN = "=";

    /** How many assignments to a name are followed, and how many deep one leads to another. */
    private static final int ASSIGNED = 12;

    private static final int DEPTH = 2;

    private static final List<String> UNKNOWN = List.of(Fold.ANY);
    private static final List<String> BASE = List.of(Requests.BASE);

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

    /** What a node can stand for: none when nothing of it is known or it holds itself. */
    private List<String> fold(String key, WebNode node, PlaceScope names) {
        if (!active.add(key)) {
            return List.of();
        }
        try {
            List<String> texts = Fold.foldOpen(node, names);
            return UNKNOWN.equals(texts) ? List.of() : texts;
        } finally {
            active.remove(key);
        }
    }

    private String key(WebNode node) {
        return file + ":" + node.start();
    }

    // ---- names

    @Override
    public List<String> values(String name) {
        String given = bound.get(name);
        if (given != null) {
            return List.of(given);
        }
        if (!local(name)) {
            return top(name);
        }
        FileInfo info = info();
        int slot = around == null ? -1 : around.params().indexOf(name);
        if (slot >= 0 && info.scopes().boundBy(name, around.start(), around.end(), at)) {
            return CONSTRUCTOR.equals(around.name()) ? parameter(slot) : List.of(Slots.of(slot));
        }
        List<FileInfo.Decl> hits = info.declared(name, at);
        if (hits.size() > 1) {
            return List.of();
        }
        if (hits.isEmpty()) {
            int unset = info.unset(name, at);
            return unset < 0 ? List.of() : assigned(name, unset, List.of());
        }
        FileInfo.Decl hit = hits.get(0);
        List<String> held = fold(key(hit.value()), hit.value(), moved(hit.at()));
        return assigned(name, hit.at(), held.isEmpty() ? UNKNOWN : held);
    }

    /**
     * What a name can hold here when it was declared with {@code first}: an assignment before this
     * place replaces that when it always runs, else it adds to it. One that only appends a query
     * leaves the path as it is.
     */
    private List<String> assigned(String name, int declared, List<String> first) {
        List<FileInfo.Assign> before =
                info().assigned(name, declared).stream()
                        .filter(a -> a.value().end() <= at)
                        .toList();
        if (before.stream().filter(a -> !a.plus()).count() > ASSIGNED) {
            return List.of();
        }
        List<String> held = first;
        for (FileInfo.Assign a : before) {
            List<String> next = after(a, held.isEmpty() ? UNKNOWN : held);
            held = Fold.either(info().always(a, at) ? next : concat(held, next));
        }
        return UNKNOWN.equals(held) ? List.of() : held;
    }

    /** What a name can hold after an assignment, for each value it had. */
    private List<String> after(FileInfo.Assign a, List<String> held) {
        String key = ASSIGN + file + ":" + a.at();
        long deep = active.stream().filter(k -> k.startsWith(ASSIGN)).count();
        if (deep >= DEPTH || !active.add(key)) {
            return UNKNOWN;
        }
        try {
            List<String> out = new ArrayList<>();
            PlaceScope here = moved(a.at());
            List<String> added = a.plus() ? Fold.foldOpen(a.value(), here) : List.of();
            for (String h : held) {
                List<String> texts =
                        a.plus()
                                ? added.stream().map(t -> h + t).toList()
                                : Fold.foldOpen(a.value(), here.holding(a.name(), h));
                texts.forEach(t -> out.add(addsQuery(h, t) ? h : t));
            }
            return out;
        } finally {
            active.remove(key);
        }
    }

    private static List<String> concat(List<String> some, List<String> more) {
        return Stream.concat(some.stream(), more.stream()).toList();
    }

    private static boolean addsQuery(String before, String text) {
        return text.startsWith(before + "?") || text.startsWith(before + "&");
    }

    /** What a name at the top of the file can hold: none when not declared or imported. */
    private List<String> top(String name) {
        Resolve.Binding b = resolve.bind(file, name);
        return b == null ? List.of() : constant(b);
    }

    private List<String> constant(Resolve.Binding b) {
        String text = resolve.constant(b.file(), b.name());
        if (text != null) {
            return List.of(text);
        }
        WebNode value = resolve.declared(b);
        return value != null && Tokens.isToken(value)
                ? injected(requests.tokens().of(b, value))
                : based(b.file(), value);
    }

    /** What the providers of a token agree on, else a base. */
    private List<String> injected(List<Tokens.Value> values) {
        Set<List<String>> texts = new HashSet<>();
        values.forEach(v -> texts.add(based(v.file(), v.node())));
        return texts.size() == 1 ? texts.iterator().next() : BASE;
    }

    /** What an expression at the top of a file says; the leading part it cannot read is a base. */
    private List<String> based(String where, @Nullable WebNode node) {
        List<String> texts =
                node == null
                        ? List.of()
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
        return texts.isEmpty()
                ? BASE
                : Fold.certain(texts).stream()
                        .map(t ->
                                t.startsWith(Fold.ANY)
                                        ? Requests.BASE + t.substring(Fold.ANY.length())
                                        : Requests.withoutUnknownHost(t))
                        .distinct()
                        .toList();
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
    public List<String> members(String object, String property) {
        if (THIS.equals(object)) {
            ClassFacts.Type type = instance();
            return type == null ? List.of() : own(type, property);
        }
        // a local object is not the one of that name at the top
        return local(head(object)) ? localMember(object, property) : topMember(object, property);
    }

    private List<String> localMember(String object, String property) {
        WebNode value = inObject(object, property);
        return value == null || FileInfo.isFunction(value)
                ? List.of()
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

    private List<String> topMember(String object, String property) {
        if (object.indexOf('.') >= 0) {
            Tokens.Value held = inConstant(object, property);
            return held == null ? List.of() : based(held.file(), held.node());
        }
        Resolve.Binding b = resolve.bind(file, object);
        if (b == null) {
            return List.of();
        }
        if (FileFacts.NAMESPACE.equals(b.name())) {
            Resolve.Binding exported = resolve.export(b.file(), property);
            return exported == null ? List.of() : constant(exported);
        }
        ClassFacts.Type type = requests.classes().type(b);
        if (type == null) {
            String text = resolve.scope(file).member(object, property);
            // an imported object whose property is not a constant (a runtime config value)
            return text == null ? based(b.file(), resolve.property(b, property)) : List.of(text);
        }
        List<String> texts = member(type, property, true);
        return texts.isEmpty() ? BASE : texts;
    }

    /** The class whose instance {@code this} is here: {@code self}, or the class around. */
    private ClassFacts.@Nullable Type instance() {
        ClassFacts.Type here = at < 0 ? null : requests.classes().facts(file).at(at);
        return self != null && requests.classes().chain(self).contains(here) ? self : here;
    }

    /** What {@code this.name} holds; in a static method it is a static member. */
    private List<String> own(ClassFacts.Type type, String name) {
        List<String> texts = member(type, name, false);
        return texts.isEmpty() ? member(type, name, true) : texts;
    }

    private List<String> member(ClassFacts.Type type, String name, boolean isStatic) {
        Classes.Source from = requests.classes().value(type, name, isStatic);
        if (from == null) {
            return List.of();
        }
        ClassFacts.Type owner = from.owner();
        WebNode node = from.member().node();
        if (node == null) {
            return parameter(type, owner, from.member().index());
        }
        return stated(owner, node, type, from.member().kind() == ClassFacts.Kind.ASSIGNED);
    }

    /** What an expression of a class says; the parameters of its constructor may stand in it. */
    private List<String> stated(
            ClassFacts.Type owner, WebNode node, ClassFacts.Type as, boolean constructor) {
        String key = owner.file() + ":" + node.start();
        FileInfo.Fn fn = constructor ? requests.info(owner.file()).enclosing(node.start()) : null;
        return fold(
                key,
                node,
                new PlaceScope(requests, owner.file(), node.start(), fn, as, Map.of(), active));
    }

    /** What a parameter of the constructor around this place holds. */
    private List<String> parameter(int index) {
        ClassFacts.Type here = requests.classes().facts(file).at(at);
        ClassFacts.Type type = instance();
        return here == null || type == null ? List.of() : parameter(type, here, index);
    }

    private List<String> parameter(ClassFacts.Type type, ClassFacts.Type owner, int index) {
        Classes.Given given = requests.classes().given(type, owner, index);
        return given == null ? List.of() : stated(given.owner(), given.node(), type, true);
    }

    // ---- calls

    @Override
    public List<String> calls(String callee, List<String> args) {
        return calls(callee, args, List.of());
    }

    @Override
    public List<String> calls(String callee, List<String> args, List<WebNode> nodes) {
        int dot = callee.lastIndexOf('.');
        String object = dot < 0 ? "" : callee.substring(0, dot);
        String name = callee.substring(dot + 1);
        if (THIS.equals(object)) {
            ClassFacts.Type type = instance();
            return type == null ? List.of() : ownMethod(type, name, args, nodes);
        }
        if (HttpRules.INJECT.equals(callee) && !args.isEmpty() && !local(callee)) {
            return List.of(args.get(0));
        }
        FileInfo.Function here =
                dot < 0 ? info().function(name, at) : function(inObject(object, name));
        if (here != null) {
            return run(
                    new Call(
                            file,
                            here.params(),
                            here.defaults(),
                            here.properties(),
                            here.bodies(),
                            self),
                    args,
                    nodes);
        }
        if (local(head(callee))) {
            return List.of();
        }
        ClassFacts.Type type = dot < 0 ? null : classNamed(object);
        return type == null
                ? imported(object, name, args, nodes)
                : method(type, name, args, nodes, true);
    }

    private static FileInfo.@Nullable Function function(@Nullable WebNode value) {
        return value == null ? null : FileInfo.function(value);
    }

    /** What a function at the top of a file gives, or one a constant object there holds. */
    private List<String> imported(
            String object, String name, List<String> args, List<WebNode> nodes) {
        Tokens.Value held = object.isEmpty() ? null : inConstant(object, name);
        if (held != null) {
            FileInfo.Function made = function(held.node());
            return made == null ? List.of() : run(call(held.file(), made, null), args, nodes);
        }
        Resolve.Binding b = resolve.bind(file, object.isEmpty() ? name : object);
        if (b != null && FileFacts.NAMESPACE.equals(b.name())) {
            b = resolve.export(b.file(), name);
        } else if (!object.isEmpty()) {
            return List.of();
        }
        FileInfo.Function made = b == null ? null : requests.info(b.file()).function(b.name(), -1);
        return made == null ? List.of() : run(call(b.file(), made, null), args, nodes);
    }

    private ClassFacts.@Nullable Type classNamed(String name) {
        return requests.classes().type(resolve.bind(file, name));
    }

    /** What {@code this.name(...)} gives; in a static method it is a static method. */
    private List<String> ownMethod(
            ClassFacts.Type type, String name, List<String> args, List<WebNode> nodes) {
        List<String> texts = method(type, name, args, nodes, false);
        return texts.isEmpty() ? method(type, name, args, nodes, true) : texts;
    }

    private List<String> method(
            ClassFacts.Type type,
            String name,
            List<String> args,
            List<WebNode> nodes,
            boolean isStatic) {
        Classes.Source from = requests.classes().method(type, name, isStatic);
        if (from == null) {
            return List.of();
        }
        WebNode node = from.member().node();
        return run(
                new Call(
                        from.owner().file(),
                        from.member().params(),
                        from.member().defaults(),
                        from.member().properties(),
                        node == null ? List.of() : List.of(node),
                        type),
                args,
                nodes);
    }

    /** What a function is called with, and where its bodies stand. */
    private record Call(
            String where,
            List<String> params,
            Map<Integer, WebNode> defaults,
            Map<String, FileInfo.Property> properties,
            List<WebNode> bodies,
            ClassFacts.@Nullable Type as) {}

    private static Call call(String where, FileInfo.Function made, ClassFacts.@Nullable Type as) {
        return new Call(
                where, made.params(), made.defaults(), made.properties(), made.bodies(), as);
    }

    /** What the expressions a function returns give for these arguments. */
    private List<String> run(Call call, List<String> args, List<WebNode> nodes) {
        if (call.bodies().isEmpty()) {
            return List.of();
        }
        Map<String, String> given = new HashMap<>();
        positional(call, args, given);
        destructured(call, nodes, given);
        List<String> out = new ArrayList<>();
        for (WebNode body : call.bodies()) {
            out.addAll(
                    fold(
                            call.where() + ":" + body.start(),
                            body,
                            new PlaceScope(
                                    requests,
                                    call.where(),
                                    body.start(),
                                    null,
                                    call.as(),
                                    given,
                                    active)));
        }
        return out.size() <= 1 ? out : Fold.either(out);
    }

    private void positional(Call call, List<String> args, Map<String, String> given) {
        for (int i = 0; i < call.params().size(); i++) {
            String value;
            if (i < args.size()) {
                value = args.get(i);
            } else {
                WebNode fallback = call.defaults().get(i);
                value =
                        fallback == null
                                ? Fold.ANY
                                : defaultValue(call.where(), fallback, call.as(), given);
            }
            given.put(call.params().get(i), value);
        }
    }

    private void destructured(Call call, List<WebNode> nodes, Map<String, String> given) {
        for (Map.Entry<String, FileInfo.Property> e : call.properties().entrySet()) {
            given.put(e.getKey(), property(call, e.getValue(), nodes, given));
        }
    }

    private String property(
            Call call, FileInfo.Property property, List<WebNode> nodes, Map<String, String> given) {
        WebNode value = argumentProperty(property, nodes);
        if (value != null) {
            List<String> texts = fold(key(value), value, this);
            return texts.size() == 1 ? texts.get(0) : Fold.ANY;
        }
        return property.fallback() == null
                ? Fold.ANY
                : defaultValue(call.where(), property.fallback(), call.as(), given);
    }

    private static @Nullable WebNode argumentProperty(
            FileInfo.Property property, List<WebNode> nodes) {
        if (property.position() >= nodes.size()) {
            return null;
        }
        WebNode argument = Fold.unwrap(nodes.get(property.position()));
        return "object".equals(argument.kind()) ? Requests.pair(argument, property.name()) : null;
    }

    private String defaultValue(
            String where, WebNode value, ClassFacts.@Nullable Type as, Map<String, String> given) {
        List<String> texts =
                Fold.foldOpen(
                        value,
                        new PlaceScope(requests, where, value.start(), null, as, given, active));
        return texts.size() == 1 ? texts.get(0) : Fold.ANY;
    }
}
