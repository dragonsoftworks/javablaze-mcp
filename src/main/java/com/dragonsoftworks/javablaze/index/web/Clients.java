package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.index.Sources;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the receiver of a request call is: axios or one of its instances, by name or held by a
 * field, or an angular client. The answer is the base URLs it may put before a path, "" when none
 * is known, and no entry when it is no client.
 */
final class Clients {

    /** A client without a base URL. */
    private static final List<String> HERE = List.of("");

    /** How many names or constructors lead from a field to its client. */
    private static final int DEPTH = 6;

    /**
     * What goes before a URL: the base of an axios instance, which joins any path, or the {@code
     * prefix} of an interceptor, put before the text of a URL.
     */
    record Base(String text, boolean prefix) {

        static final Base NONE = new Base("", false);

        /** What holds for these URLs: one that starts with an unknown base may state its host. */
        Base of(List<String> urls) {
            return prefix && urls.stream().anyMatch(u -> u.startsWith(Fold.BASE)) ? NONE : this;
        }

        /** The same-origin path of a URL behind this base, or null when it leaves the origin. */
        @Nullable String full(String url) {
            boolean joins =
                    !prefix
                            || url.startsWith("/")
                            || text.endsWith("/") && !url.startsWith(Fold.ANY);
            return Requests.full(joins ? text : "", url);
        }
    }

    /** The arguments of one {@code new Cls(...)} and the file it stands in. */
    private record Making(String file, List<WebNode> args) {}

    private record Parameter(ClassFacts.Type owner, int index) {}

    /** What one expression of a file says, for an instance of a class. */
    private interface Reader {
        List<String> read(String file, WebNode node, ClassFacts.@Nullable Type type);
    }

    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Set<String> instanceFiles = ConcurrentHashMap.newKeySet();
    private final Set<String> instanceNames = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean axios = new AtomicBoolean();
    private final Map<Resolve.Binding, List<Making>> makings = new ConcurrentHashMap<>();
    private List<String> files = List.of();

    Clients(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    /** The files of the project, before any of them is read. */
    void prepare(List<String> all) {
        files = List.copyOf(all);
    }

    /** Takes note of the axios instances of a file, before any request is read. */
    void prepare(String file, String text) {
        if (!text.contains(HttpRules.AXIOS)) {
            return;
        }
        axios.set(true);
        if (text.contains(HttpRules.INSTANCE_HINT) && requests.info(file).hasAnyInstance()) {
            instanceFiles.add(file);
            instanceNames.addAll(requests.info(file).instanceNames());
        }
    }

    Set<String> instanceNames() {
        return instanceNames;
    }

    /** The names by which a file calls an axios instance itself: {@code api('/x')}. */
    Set<String> called(String file, String text) {
        if (instanceFiles.isEmpty()) {
            return Set.of();
        }
        Set<String> own =
                instanceFiles.contains(file) ? requests.info(file).instanceNames() : Set.of();
        Set<String> out = wrappers().called(file, text, own);
        out.removeIf(n -> !own.contains(n) && !isInstance(resolve.bind(file, n)));
        return out;
    }

    /** Whether a file calls a verb method of an instance it imports, under any name. */
    boolean imported(String file, String text) {
        return !instanceFiles.isEmpty()
                && wrappers().imported(file, text, HttpRules.VERB_CALL).stream()
                        .anyMatch(n -> isInstance(resolve.bind(file, n)));
    }

    private Wrappers wrappers() {
        return requests.wrappers();
    }

    /** Whether a name bound at the top of a file is an axios instance. */
    boolean isInstance(Resolve.@Nullable Binding b) {
        return b != null
                && instanceFiles.contains(b.file())
                && requests.info(b.file()).topInstance(b.name()) != null;
    }

    /** The bases of the client a call goes to, in an instance of {@code self}. */
    List<String> of(String file, Map<String, WebNode> call, ClassFacts.@Nullable Type self) {
        if (!call.containsKey("verb")) {
            WebNode fn = call.get("fn");
            return HttpRules.FETCH.equals(fn.text()) || isResource(file, fn)
                    ? HERE
                    : named(file, fn.text(), fn.start());
        }
        if (call.containsKey("self")) {
            return HERE;
        }
        WebNode field = call.get("field");
        if (field != null) {
            return field(file, field, self);
        }
        WebNode recv = call.get("recv");
        String type = requests.info(file).clientName(recv.text(), recv.start());
        if (type == null) {
            return named(file, recv.text(), recv.start());
        }
        // the base of an instance handed in is not known here: a guess would be a wrong request
        return HttpRules.AXIOS_INSTANCE.equals(type) ? List.of() : HERE;
    }

    /** Whether a call goes to the angular client, whose requests pass the interceptors. */
    boolean isAngular(String file, Map<String, WebNode> call) {
        WebNode recv = call.get("recv");
        WebNode field = call.get("field");
        if (recv == null && field == null) {
            return call.containsKey("fn") && isResource(file, call.get("fn"));
        }
        String type =
                recv == null
                        ? clientType(file, field)
                        : requests.info(file).clientName(recv.text(), recv.start());
        return HttpRules.HTTP_CLIENT.equals(type);
    }

    /** Whether a name is angular's {@code httpResource}, not one of the project. */
    private boolean isResource(String file, WebNode fn) {
        return HttpRules.HTTP_RESOURCE.equals(fn.text())
                && !requests.info(file).scopes().local(fn.text(), fn.start())
                && resolve.bind(file, fn.text()) == null;
    }

    /** An instance by name, which may be {@code axios} too, or axios itself. */
    private List<String> named(String file, String name, int at) {
        List<String> made = instance(file, name, at);
        return made.isEmpty() && HttpRules.AXIOS.equals(name) ? HERE : made;
    }

    /** An axios instance by name, here or imported; its base URL is what it folds to. */
    private List<String> instance(String file, String name, int at) {
        FileInfo info = requests.info(file);
        String where = file;
        FileInfo.Instance made = instanceFiles.contains(file) ? info.instance(name, at) : null;
        if (made == null) {
            boolean other = instanceFiles.isEmpty() || info.scopes().local(name, at);
            Resolve.Binding b = other ? null : resolve.bind(file, name);
            if (b == null || !instanceFiles.contains(b.file())) {
                return List.of();
            }
            where = b.file();
            made = requests.info(where).topInstance(b.name());
        }
        if (made == null) {
            return List.of();
        }
        WebNode config = made.config();
        WebNode value = config == null ? null : Requests.stated(config, "baseURL");
        return value == null ? HERE : bases(value, requests.at(where, value, null));
    }

    private static List<String> bases(WebNode value, Fold.Values names) {
        List<String> bases = texts(value, names);
        return bases.isEmpty() ? HERE : bases;
    }

    private static List<String> texts(WebNode value, Fold.Values names) {
        return Fold.certain(Fold.foldOpen(value, names)).stream()
                .map(Requests::tidy)
                .distinct()
                .toList();
    }

    private Fold.Values names(String file, WebNode node, ClassFacts.@Nullable Type type) {
        return requests.at(file, node, requests.info(file).enclosing(node.start()), type);
    }

    /**
     * The base of a client an instance of {@code type} makes. One its constructor is given is what
     * it is made with, and none is known when that cannot be read.
     */
    private List<String> createdBases(String file, WebNode base, ClassFacts.@Nullable Type type) {
        Parameter given = type == null ? null : constructorParameter(file, Fold.unwrap(base), type);
        return given == null
                ? bases(base, names(file, base, type))
                : supplied(
                        type,
                        given.owner(),
                        given.index(),
                        (f, node, t) ->
                                texts(node, names(f, node, t)).stream()
                                        .filter(b -> !Slots.blank(b))
                                        .toList());
    }

    /** The constructor parameter a name or {@code this.name} holds, or null. */
    private @Nullable Parameter constructorParameter(
            String file, WebNode node, ClassFacts.Type type) {
        WebNode object = node.child("object");
        WebNode property = node.child("property");
        if (object != null && property != null && "this".equals(object.kind())) {
            Classes.Source from = requests.classes().value(type, property.text(), false);
            if (from == null) {
                return null;
            }
            WebNode held = from.member().node();
            return held == null
                    ? new Parameter(from.owner(), from.member().index())
                    : constructorParameter(from.owner().file(), held, type);
        }
        if (!"identifier".equals(node.kind())
                && !"shorthand_property_identifier".equals(node.kind())) {
            return null;
        }
        int index = parameter(file, node);
        ClassFacts.Type owner = index < 0 ? null : requests.classes().facts(file).at(node.start());
        return owner == null ? null : new Parameter(owner, index);
    }

    // ---- fields

    /** What {@code this.name} is: a client by its type, or by what the class gives the field. */
    private List<String> field(String file, WebNode name, ClassFacts.@Nullable Type self) {
        String type = clientType(file, name);
        if (HttpRules.HTTP_CLIENT.equals(type)) {
            return HERE;
        }
        List<String> held = List.of();
        if (axios.get()) {
            ClassFacts.Type own =
                    self == null ? requests.classes().facts(file).at(name.start()) : self;
            held = own == null ? held : held(own, name.text());
        }
        return held.isEmpty() && type != null ? HERE : held;
    }

    /** The client type the class around a field, or a base class of it, states for the field. */
    private @Nullable String clientType(String file, WebNode field) {
        String own = requests.info(file).clientField(field.text(), field.start());
        Classes classes = requests.classes();
        if (own != null || !classes.mayExtend(file)) {
            return own;
        }
        return classes.chain(classes.facts(file).at(field.start())).stream()
                .skip(1)
                .map(t -> requests.info(t.file()).clientField(field.text(), t.cls().start()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /** The bases of the client a field holds in an instance of a class. */
    private List<String> held(ClassFacts.Type type, String name) {
        Classes.Source from = requests.classes().value(type, name, false);
        if (from == null) {
            return List.of();
        }
        WebNode node = from.member().node();
        return node == null
                ? given(type, from.owner(), from.member().index(), DEPTH)
                : value(from.owner().file(), node, type, DEPTH);
    }

    /** The bases of the client an expression gives; {@code type} is the class that runs it. */
    private List<String> value(
            String file, WebNode node, ClassFacts.@Nullable Type type, int depth) {
        WebNode at = Fold.unwrap(node);
        if (created(at)) {
            WebNode args = at.child("arguments");
            WebNode config =
                    args == null ? null : FileInfo.named(args).stream().findFirst().orElse(null);
            WebNode base = config == null ? null : Requests.stated(config, "baseURL");
            return base == null ? HERE : createdBases(file, base, type);
        }
        if (!"identifier".equals(at.kind())) {
            return List.of();
        }
        ClassFacts.Type here = type == null ? null : requests.classes().facts(file).at(at.start());
        int index = here == null ? -1 : parameter(file, at);
        return index >= 0
                ? given(type, here, index, depth - 1)
                : named(file, at.text(), at.start());
    }

    /** Whether an expression is {@code axios.create(...)}. */
    private static boolean created(WebNode node) {
        WebNode callee = node.child("function");
        if (callee == null || !"member_expression".equals(callee.kind())) {
            return false;
        }
        WebNode object = callee.child("object");
        WebNode property = callee.child("property");
        return object != null
                && property != null
                && HttpRules.INSTANCE_HINT.equals(object.text() + "." + property.text());
    }

    /** Which parameter of the constructor around it a name is, or -1. */
    private int parameter(String file, WebNode name) {
        FileInfo info = requests.info(file);
        FileInfo.Fn around = info.enclosing(name.start());
        boolean own =
                around != null
                        && "constructor".equals(around.name())
                        && info.scopes()
                                .boundBy(name.text(), around.start(), around.end(), name.start());
        return own ? around.params().indexOf(name.text()) : -1;
    }

    /**
     * What a constructor parameter of {@code owner} is given in an instance of {@code type}: by a
     * class below, by the code that makes one, else by its default.
     */
    private List<String> given(ClassFacts.Type type, ClassFacts.Type owner, int index, int depth) {
        if (depth <= 0 || !mayHold(owner, index)) {
            return List.of();
        }
        return supplied(type, owner, index, (file, node, t) -> value(file, node, t, depth - 1));
    }

    /** What {@code read} makes of each expression a constructor parameter is given. */
    private List<String> supplied(
            ClassFacts.Type type, ClassFacts.Type owner, int index, Reader read) {
        List<ClassFacts.Type> chain = requests.classes().chain(type);
        boolean direct =
                chain.subList(0, Math.max(0, chain.indexOf(owner))).stream()
                        .allMatch(t -> t.constructor() == null);
        Set<String> out = new LinkedHashSet<>();
        for (Making m : direct ? makings(type.binding()) : List.<Making>of()) {
            if (index < m.args().size()) {
                out.addAll(read.read(m.file(), m.args().get(index), null));
            }
        }
        if (!out.isEmpty()) {
            return List.copyOf(out);
        }
        Classes.Given given = requests.classes().given(type, owner, index);
        return given == null ? List.of() : read.read(given.owner().file(), given.node(), type);
    }

    /** Whether a constructor parameter states no type but that of an axios instance. */
    private static boolean mayHold(ClassFacts.Type owner, int index) {
        ClassFacts.Constructor made = owner.constructor();
        if (made == null || index >= made.params().size()) {
            return false;
        }
        WebNode type = made.params().get(index).child("type");
        return type == null
                || FileInfo.named(type).stream()
                        .anyMatch(t -> HttpRules.AXIOS_INSTANCE.equals(t.text()));
    }

    /** Where the code of the project, tests left out, makes an instance of a class. */
    private List<Making> makings(Resolve.Binding cls) {
        List<Making> known = makings.get(cls);
        if (known != null) {
            return known;
        }
        List<Making> out = new ArrayList<>();
        for (String file : files) {
            String text = Sources.readsAsTestPath(file) ? null : requests.text(file);
            if (text == null || !text.contains("new ") || !text.contains(cls.name())) {
                continue;
            }
            for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.makings())) {
                String made = row.get("made").text();
                if (cls.equals(resolve.bind(file, made))) {
                    out.add(new Making(file, FileInfo.named(row.get("given"))));
                }
            }
        }
        makings.put(cls, out);
        return out;
    }
}
