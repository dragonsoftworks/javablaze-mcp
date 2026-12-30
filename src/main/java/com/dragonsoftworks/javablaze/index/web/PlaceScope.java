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
    private final Nodes nodes;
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
        this.nodes = requests.nodes();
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
            return CONSTRUCTOR.equals(around.name())
                    ? agreed(nodes.parameter(file, at, self, slot))
                    : List.of(Slots.of(slot));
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
        WebNode value = nodes.value(here(hit.value())).node();
        // a name taken out of an object that is not known stays unknown: it is no base
        boolean lost = hit.taken() && nodes.held(here(value)).isEmpty();
        List<String> held = lost ? List.of() : fold(key(value), value, moved(hit.at()));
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
        List<String> texts = text == null ? agreed(nodes.top(b)) : List.of(text);
        return texts.isEmpty() ? BASE : texts;
    }

    /** What all the nodes say; a base when they differ, none when there are none. */
    private List<String> agreed(List<Nodes.At> held) {
        Set<List<String>> texts = new HashSet<>();
        held.forEach(h -> texts.add(stated(h)));
        return texts.isEmpty() ? List.of() : texts.size() == 1 ? texts.iterator().next() : BASE;
    }

    /** What a node says where it stands; the leading part a constant cannot tell is a base. */
    private List<String> stated(Nodes.At held) {
        WebNode node = held.node();
        FileInfo.Fn fn = held.here() ? null : requests.info(held.file()).enclosing(node.start());
        PlaceScope names =
                held.here()
                        ? moved(node.start())
                        : new PlaceScope(
                                requests,
                                held.file(),
                                node.start(),
                                fn != null && CONSTRUCTOR.equals(fn.name()) ? fn : null,
                                held.self(),
                                Map.of(),
                                active);
        List<String> texts = fold(held.file() + ":" + node.start(), node, names);
        return held.here() || held.self() != null ? texts : based(texts);
    }

    private static List<String> based(List<String> texts) {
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
    public List<String> members(WebNode object, String property) {
        WebNode from = Fold.unwrap(object);
        String name = "identifier".equals(from.kind()) ? from.text() : null;
        Resolve.Binding top = name == null || local(name) ? null : resolve.bind(file, name);
        String text = top == null ? null : resolve.scope(file).member(name, property);
        if (text != null) {
            return List.of(text);
        }
        List<String> texts = agreed(nodes.read(here(from), property));
        // an object of another place whose property is not a constant (a runtime config value)
        return texts.isEmpty() && top != null ? BASE : texts;
    }

    @Override
    public int length(WebNode array) {
        return Nodes.length(nodes.of(here(array)));
    }

    private Nodes.At here(WebNode node) {
        return new Nodes.At(file, node, self, true);
    }

    // ---- calls

    @Override
    public List<String> calls(WebNode callee, List<String> args, List<WebNode> nodes) {
        WebNode object = callee.child("object");
        String name = object == null ? callee.text() : Fold.key(callee);
        if (name == null) {
            return List.of();
        }
        if (object != null && THIS.equals(object.kind())) {
            ClassFacts.Type type = this.nodes.instance(file, at, self);
            return type == null ? List.of() : ownMethod(type, name, args, nodes);
        }
        if (object == null && HttpRules.INJECT.equals(name) && !args.isEmpty() && !local(name)) {
            return List.of(args.get(0));
        }
        if (object != null) {
            List<Nodes.At> held = this.nodes.read(here(object), name);
            FileInfo.Function made =
                    held.size() == 1 ? FileInfo.function(held.get(0).node()) : null;
            if (made != null) {
                Nodes.At at = held.get(0);
                return run(call(at.file(), made, at.self()), args, nodes);
            }
        }
        FileInfo.Function here = object == null ? info().function(name, at) : null;
        if (here != null) {
            return run(call(file, here, self), args, nodes);
        }
        WebNode root = Fold.root(callee);
        if (!"identifier".equals(root.kind()) || local(root.text())) {
            return List.of();
        }
        Resolve.Binding b =
                object == null || object == root ? resolve.bind(file, root.text()) : null;
        ClassFacts.Type type = object == null ? null : requests.classes().type(b);
        return type == null
                ? imported(b, object == null ? null : name, args, nodes)
                : method(type, name, args, nodes, true);
    }

    /** What a function at the top of a file gives, or the one a namespace exports as a name. */
    private List<String> imported(
            Resolve.@Nullable Binding from,
            @Nullable String name,
            List<String> args,
            List<WebNode> nodes) {
        boolean all = from != null && FileFacts.NAMESPACE.equals(from.name());
        if (all != (name != null)) {
            return List.of();
        }
        Resolve.Binding b = all ? resolve.export(from.file(), name) : from;
        FileInfo.Function made = b == null ? null : requests.info(b.file()).function(b.name(), -1);
        return made == null ? List.of() : run(call(b.file(), made, null), args, nodes);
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
