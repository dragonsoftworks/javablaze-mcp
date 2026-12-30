package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Which node, in which file, an expression stands for: through names, other names for them, taken
 * apart objects with their defaults, members, fields and injected tokens. A token that several
 * providers give a value stands for several nodes. Without {@link Requests} only the names at the
 * top of a file are known.
 */
final class Nodes {

    /** How many steps are followed: what holds itself ends here. */
    private static final int DEPTH = 16;

    /** The kind of a property read with a default: the object, the key and the default. */
    private static final String DEFAULTED = "defaulted_member";

    private static final String MEMBER = "member_expression";
    private static final String CONSTRUCTOR = "constructor";

    /**
     * An expression where it stands: {@code self} is the class {@code this} is an instance of, and
     * {@code here} says that it stands in the function the question came from.
     */
    record At(String file, WebNode node, ClassFacts.@Nullable Type self, boolean here) {
        At with(WebNode other) {
            return new At(file, other, self, here);
        }
    }

    private final Resolve resolve;
    private final @Nullable Requests requests;

    Nodes(Resolve resolve, @Nullable Requests requests) {
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = requests;
    }

    /** The node that stands for {@code read}, a member expression, with {@code fallback}. */
    static WebNode defaulted(WebNode read, WebNode fallback) {
        List<WebNode> parts = new ArrayList<>(read.children());
        parts.add(fallback);
        return member(DEFAULTED, read, parts);
    }

    private static WebNode member(String kind, WebNode like, List<WebNode> parts) {
        return new WebNode(
                kind,
                like.field(),
                true,
                false,
                like.start(),
                like.end(),
                like.line(),
                null,
                parts);
    }

    /** The expression a taken apart name holds: the default when its property is surely absent. */
    At value(At at) {
        return value(at, DEPTH);
    }

    private At value(At at, int depth) {
        WebNode node = at.node();
        boolean defaulted = DEFAULTED.equals(node.kind());
        if (depth == 0 || !defaulted && !MEMBER.equals(node.kind())) {
            return at;
        }
        WebNode object = node.children().get(0);
        WebNode held = value(at.with(object), depth - 1).node();
        if (defaulted) {
            String key = Objects.requireNonNull(node.children().get(1).text());
            List<At> from = of(at.with(held), depth - 1);
            if (!from.isEmpty() && from.stream().allMatch(o -> absent(o.node(), key))) {
                return at.with(node.children().get(2));
            }
        }
        return held == object && !defaulted
                ? at
                : at.with(FileFacts.access(held, node.children().get(1).text()));
    }

    /** Whether an object literal surely has no value for a key. */
    private static boolean absent(WebNode object, String key) {
        if (!"object".equals(object.kind())) {
            return false;
        }
        for (WebNode c : FileInfo.named(object)) {
            String name =
                    switch (c.kind()) {
                        case "pair" -> Requests.keyOf(c.child("key"));
                        case "method_definition" -> Requests.keyOf(c.child("name"));
                        case "shorthand_property_identifier" -> c.text();
                        default -> null;
                    };
            // a spread or a computed key may hold any name
            if (name == null) {
                return false;
            }
        }
        WebNode value = Requests.pair(object, key);
        return value == null || "undefined".equals(value.kind());
    }

    /** The nodes an expression stands for that are no name for another; none when not known. */
    List<At> of(At at) {
        return of(at, DEPTH);
    }

    private List<At> of(At at, int depth) {
        if (depth == 0) {
            return List.of();
        }
        WebNode node = Fold.unwrap(at.node());
        At here = at.with(node);
        return switch (node.kind()) {
            case "identifier", "shorthand_property_identifier" ->
                    follow(named(here, depth - 1), depth - 1);
            case MEMBER, "subscript_expression" -> follow(held(here, depth - 1), depth - 1);
            case "call_expression" -> {
                WebNode token = injected(here);
                yield token == null ? List.of(here) : of(at.with(token), depth - 1);
            }
            default -> List.of(here);
        };
    }

    /** How many items the arrays have, or -1 when they differ or one is not known. */
    static int length(List<At> arrays) {
        Set<Integer> out = new HashSet<>();
        for (At at : arrays) {
            List<WebNode> items = FileInfo.named(at.node());
            boolean known =
                    "array".equals(at.node().kind())
                            && items.stream().noneMatch(i -> "spread_element".equals(i.kind()));
            out.add(known ? items.size() : -1);
        }
        return out.size() == 1 ? out.iterator().next() : -1;
    }

    /** What a read of a property gives, not followed further; any other expression is itself. */
    List<At> held(At at) {
        return held(at, DEPTH);
    }

    private List<At> held(At at, int depth) {
        WebNode object = at.node().child("object");
        String key = Fold.key(at.node());
        if (object == null) {
            return List.of(at);
        }
        return key == null ? List.of() : read(at.with(object), key, depth);
    }

    /** What each of the nodes stands for: none when one of them is not known. */
    private List<At> follow(List<At> held, int depth) {
        List<At> out = new ArrayList<>();
        for (At at : held) {
            List<At> next = of(at, depth);
            if (next.isEmpty()) {
                return next;
            }
            out.addAll(next);
        }
        return out;
    }

    /** The token that {@code inject(token)} asks for, or null for any other call. */
    private @Nullable WebNode injected(At call) {
        WebNode callee = call.node().child("function");
        WebNode arguments = call.node().child("arguments");
        return callee != null
                        && arguments != null
                        && HttpRules.INJECT.equals(callee.text())
                        && !local(call.with(callee))
                        && !FileInfo.named(arguments).isEmpty()
                ? FileInfo.named(arguments).get(0)
                : null;
    }

    // ---- names

    /** Whether a block or function around a name binds it. */
    boolean local(At name) {
        return requests != null
                && name.node().text() != null
                && requests.info(name.file())
                        .scopes()
                        .local(name.node().text(), name.node().start());
    }

    private List<At> named(At at, int depth) {
        String name = at.node().text();
        if (name == null) {
            return List.of();
        }
        if (requests == null || !local(at)) {
            return top(resolve.bind(at.file(), name), depth);
        }
        FileInfo info = requests.info(at.file());
        int use = at.node().start();
        FileInfo.Fn fn = info.enclosing(use);
        int slot = fn == null ? -1 : fn.params().indexOf(name);
        if (slot >= 0
                && CONSTRUCTOR.equals(fn.name())
                && info.scopes().boundBy(name, fn.start(), fn.end(), use)) {
            return parameter(at.file(), use, at.self(), slot);
        }
        FileInfo.Decl held = info.held(name, use);
        return held == null ? List.of() : List.of(value(at.with(held.value()), depth));
    }

    /** The values a name at the top of a file is declared with; a token has those it is given. */
    List<At> top(Resolve.@Nullable Binding b) {
        return top(b, DEPTH);
    }

    private List<At> top(Resolve.@Nullable Binding b, int depth) {
        WebNode stored = b == null ? null : resolve.stored(b);
        if (stored == null) {
            return List.of();
        }
        if (requests != null && Tokens.isToken(stored)) {
            return requests.tokens().of(b, stored);
        }
        boolean grows = requests != null && requests.info(b.file()).grows(b.name(), -1);
        return grows ? List.of() : List.of(value(new At(b.file(), stored, null, false), depth));
    }

    // ---- members

    /** What the property of an object is set to; none when an object is not known to have it. */
    List<At> read(At object, String key) {
        return read(object, key, DEPTH);
    }

    private List<At> read(At object, String key, int depth) {
        WebNode from = Fold.unwrap(object.node());
        if ("this".equals(from.kind())) {
            return field(object.with(from), key);
        }
        if ("identifier".equals(from.kind()) && !local(object.with(from))) {
            Resolve.Binding b = resolve.bind(object.file(), from.text());
            if (b != null && FileFacts.NAMESPACE.equals(b.name())) {
                return top(resolve.export(b.file(), key), depth);
            }
            ClassFacts.Type type = requests == null ? null : requests.classes().type(b);
            if (type != null) {
                return member(type, key, true);
            }
        }
        List<At> out = new ArrayList<>();
        for (At held : of(object, depth)) {
            WebNode value = Resolve.property(held.node(), key);
            if (value == null) {
                return List.of();
            }
            out.add(held.with(value));
        }
        return out;
    }

    /** What {@code this.name} is set to; in a static method it is a static member. */
    private List<At> field(At place, String name) {
        ClassFacts.Type type = instance(place.file(), place.node().start(), place.self());
        if (type == null) {
            return List.of();
        }
        List<At> own = member(type, name, false);
        return own.isEmpty() ? member(type, name, true) : own;
    }

    private List<At> member(ClassFacts.Type type, String name, boolean isStatic) {
        Classes.Source from =
                Objects.requireNonNull(requests).classes().value(type, name, isStatic);
        if (from == null) {
            return List.of();
        }
        WebNode node = from.member().node();
        return node == null
                ? parameter(type, from.owner(), from.member().index())
                : List.of(new At(from.owner().file(), node, type, false));
    }

    /** The class whose instance {@code this} is at a place: {@code self}, or the class around. */
    ClassFacts.@Nullable Type instance(String file, int at, ClassFacts.@Nullable Type self) {
        if (requests == null || at < 0) {
            return null;
        }
        ClassFacts.Type here = requests.classes().facts(file).at(at);
        return self != null && requests.classes().chain(self).contains(here) ? self : here;
    }

    /** What a parameter of the constructor around a place is given. */
    List<At> parameter(String file, int at, ClassFacts.@Nullable Type self, int index) {
        ClassFacts.Type type = instance(file, at, self);
        ClassFacts.Type owner =
                type == null ? null : Objects.requireNonNull(requests).classes().facts(file).at(at);
        return owner == null ? List.of() : parameter(type, owner, index);
    }

    private List<At> parameter(ClassFacts.Type type, ClassFacts.Type owner, int index) {
        Classes.Given given = Objects.requireNonNull(requests).classes().given(type, owner, index);
        return given == null
                ? List.of()
                : List.of(new At(given.owner().file(), given.node(), type, false));
    }
}
