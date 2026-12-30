package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.index.TestRequests;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The by-name finders and row texts every verb shares; the one owner of how a hit reads. */
final class Lookup {

    /** The label every verb gives a library-inherited call site. */
    static final String LIBRARY_SUPERTYPE = "library supertype";

    final SourceIndex index;
    final ReceiverTyping typing;
    final ConfigKeys config;
    final SpringListeners listeners;

    Lookup(SourceIndex index) {
        this.index = index;
        this.typing = new ReceiverTyping(index);
        this.config = new ConfigKeys(index, typing);
        this.listeners = new SpringListeners(index);
    }

    private List<Join.Edge> edges;
    private Map<FMethod, List<Site>> sitesByMethod;
    private Map<Route, List<TestRequests.TestRequest>> testRequests;

    /** The web requests that reach a Java route, joined once on the first ask. */
    synchronized List<Join.Edge> webEdges() {
        if (edges == null) {
            edges = Join.join(index.web().requests(), index.routes());
        }
        return edges;
    }

    /** The requests Java tests make, by the route they reach, read once on the first ask. */
    synchronized Map<Route, List<TestRequests.TestRequest>> testRequests() {
        if (testRequests == null) {
            testRequests =
                    new TestRequests(index)
                            .all().stream()
                                    .collect(
                                            Collectors.groupingBy(
                                                    TestRequests.TestRequest::route,
                                                    LinkedHashMap::new,
                                                    Collectors.toList()));
        }
        return testRequests;
    }

    synchronized List<Site> sitesOf(FMethod method) {
        if (sitesByMethod == null) {
            sitesByMethod =
                    Stream.concat(index.allSites(), index.allTestSites())
                            .filter(s -> s.ctx.method != null)
                            .collect(Collectors.groupingBy(s -> s.ctx.method));
        }
        return sitesByMethod.getOrDefault(method, List.of());
    }

    /** The routes the request named by {@code VERB url} or {@code file:line} reaches. */
    List<Route> requestRoutes(String target) {
        int colon = target.lastIndexOf(':');
        String file = colon > 0 ? target.substring(0, colon) : "";
        String digits = colon > 0 ? target.substring(colon + 1) : "";
        boolean cite = !digits.isEmpty() && digits.chars().allMatch(Character::isDigit);
        return webEdges().stream()
                .filter(e ->
                        cite
                                ? e.request().file().equals(file)
                                        && String.valueOf(e.request().line()).equals(digits)
                                : target.equals(e.request().verb() + " " + e.request().url()))
                .map(Join.Edge::route)
                .distinct()
                .toList();
    }

    /** The declarations of web code a name stands for, or selects when Java has no such name. */
    List<WebSymbol> webSymbols(String name) {
        return index.webFiles().isEmpty() ? List.of() : index.symbols().meant(name, this::inJava);
    }

    /** Whether a name stands for a method, a type or a member of the Java code. */
    boolean inJava(String name) {
        return !findMethods(name).isEmpty()
                || !findTypes(name).isEmpty()
                || !findMembers(name).isEmpty();
    }

    /** A call site that reaches a target; the tag says which overload it binds to. */
    record Hit(Site site, ReceiverTyping.Res res, String tag) {}

    /** A field, enum constant or record component and the type that declares it. */
    record Member(FType owner, FMember member) {

        String display() {
            return owner.display() + "." + member.name();
        }
    }

    /** A method inherited from a library supertype: no source declaration. */
    record LibraryCall(List<FType> owners, String member, Integer arity) {}

    // ---- targets

    List<FType> findTypes(String name) {
        return named(index.types(Names.simple(name)), name);
    }

    /** Whether main code has the name without the parameters written after it. */
    boolean inMain(String asked) {
        int paren = asked.indexOf('(');
        if (paren < 0) {
            return false;
        }
        String bare = asked.substring(0, paren);
        return !findMethods(bare).isEmpty() || !findTypes(bare).isEmpty();
    }

    /** As #findTypes, among the types of test files. */
    List<FType> findTestTypes(String name) {
        return named(index.testTypes(Names.simple(name)), name);
    }

    private static List<FType> named(List<FType> types, String name) {
        return types.stream()
                .filter(t ->
                        !name.contains(".")
                                || ("." + t.fqn).endsWith("." + name)
                                || ("." + t.display()).endsWith("." + name))
                .toList();
    }

    List<FMethod> findMethods(String target) {
        return findMethods(target, this::findTypes);
    }

    /** The methods a target names, on the types the function gives for its owner. */
    List<FMethod> findMethods(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        List<FMethod> out = new ArrayList<>();
        if (t != null) {
            for (FType type : types.apply(t.owner())) {
                addDeclared(out, type, t);
                addInherited(out, type, t);
            }
        }
        if (out.isEmpty()) {
            TargetText c = TargetText.constructor(target);
            if (c != null) {
                for (FType type : types.apply(c.owner())) {
                    addNamed(out, type, c);
                }
            }
        }
        if (out.isEmpty() && t != null) {
            for (FType nested : nestedOwners(t, types)) {
                addNamed(out, nested, t);
            }
        }
        return out;
    }

    /**
     * For a name no owner type has, inherited or not: the types nested in the owners, at any depth,
     * that declare it; a generated type is in no source and stays out. None when the name stands for
     * a type or a library call.
     */
    private List<FType> nestedOwners(TargetText t, Function<String, List<FType>> types) {
        List<FType> owners = types.apply(t.owner());
        if (owners.isEmpty() || !types.apply(t.owner() + "." + t.member()).isEmpty()) {
            return List.of();
        }
        if (owners.stream().anyMatch(o -> has(o, t.member())) || calledOnLibrary(owners, t)) {
            return List.of();
        }
        return owners.stream()
                .flatMap(o -> o.file.types.stream().filter(n -> isNestedIn(n, o)))
                .distinct()
                .filter(n -> n.member(t.member()) != null || declares(n, t))
                .toList();
    }

    private boolean has(FType type, String name) {
        TargetText bare = new TargetText("", name, null);
        List<FMethod> methods = new ArrayList<>();
        addDeclared(methods, type, bare);
        addInherited(methods, type, bare);
        return !methods.isEmpty()
                || typing.ancestry(type).stream().anyMatch(a -> a.member(name) != null);
    }

    private boolean calledOnLibrary(List<FType> owners, TargetText t) {
        List<FType> receivers =
                owners.stream().filter(o -> typing.librarySupertypeCall(o, t.member())).toList();
        Integer count = t.sig() == null ? null : paramCount(t.sig());
        return !receivers.isEmpty()
                && !libraryHits(new LibraryCall(receivers, t.member(), count)).isEmpty();
    }

    private static boolean isNestedIn(FType nested, FType outer) {
        if (nested.local || nested.synthetic) {
            return false;
        }
        for (FType o = nested.outer; o != null; o = o.outer) {
            if (o == outer) {
                return true;
            }
        }
        return false;
    }

    /**
     * The type's methods of the target's name; anonymous classes answer under the named type only
     * when it declares no such method itself.
     */
    private static void addDeclared(List<FMethod> out, FType type, TargetText t) {
        int before = out.size();
        addNamed(out, type, t);
        if (out.size() > before) {
            return;
        }
        for (FType anon : type.file.types) {
            if (anon.simple.startsWith("<anon") && enclosingNamed(anon) == type) {
                addNamed(out, anon, t);
            }
        }
    }

    /**
     * The types a target names that only inherit its method: calls on their siblings are not
     * theirs.
     */
    List<FType> inheritingOwners(String target) {
        return inheritingOwners(target, this::findTypes);
    }

    /** As #inheritingOwners, on the types the function gives for the owner. */
    List<FType> inheritingOwners(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        if (t == null) {
            return List.of();
        }
        return types.apply(t.owner()).stream()
                .filter(ty -> !declares(ty, t) && ancestorDeclares(ty, t))
                .toList();
    }

    /**
     * Drops hits whose receiver is known and not the named type or one of its subtypes; unknown
     * receivers stay. A call on a supertype or sibling of the named type uses that type's own
     * declaration, not the named type's inherited one.
     */
    List<Hit> narrowed(List<Hit> hits, List<FType> named) {
        if (named.isEmpty()) {
            return hits;
        }
        return hits.stream()
                .filter(h -> {
                    List<FType> recv = typing.receiverTypes(h.site());
                    return recv.isEmpty()
                            || recv.stream()
                                    .anyMatch(r ->
                                            named.stream().anyMatch(n -> typing.isSubtype(r, n)));
                })
                .toList();
    }

    /** The type declares no such method: the nearest supertype that does answers. */
    private void addInherited(List<FMethod> out, FType type, TargetText t) {
        if (declares(type, t)) {
            return;
        }
        List<FType> up = typing.ancestry(type);
        for (FType a : up.subList(1, up.size())) {
            addNamed(out, a, t);
            if (declares(a, t)) {
                return;
            }
        }
    }

    private boolean ancestorDeclares(FType type, TargetText t) {
        List<FType> up = typing.ancestry(type);
        return up.subList(1, up.size()).stream().anyMatch(a -> declares(a, t));
    }

    static FType enclosingNamed(FType type) {
        FType o = type.outer;
        while (o != null && o.simple.startsWith("<anon")) {
            o = o.outer;
        }
        return o;
    }

    private static boolean declares(FType type, TargetText t) {
        List<FMethod> own = new ArrayList<>();
        addNamed(own, type, t);
        return !own.isEmpty();
    }

    private static void addNamed(List<FMethod> out, FType type, TargetText t) {
        for (FMethod m : type.methods) {
            if (m.name.equals(t.member()) && (t.sig() == null || written(m, t.sig()))) {
                out.add(m);
            }
        }
    }

    /**
     * Whether the signature is the method's; its varargs type may be written {@code T[]} or {@code
     * T...}.
     */
    private static boolean written(FMethod m, String sig) {
        return FMethod.signatureOf(m.params).equals(FMethod.signatureParam(sig));
    }

    /** The members a {@code Type.NAME} target names; none when it has parameters or no owner. */
    List<Member> findMembers(String target) {
        return findMembers(target, this::findTypes);
    }

    /** As #findMembers, on the types the function gives for the owner. */
    List<Member> findMembers(String target, Function<String, List<FType>> types) {
        TargetText t = TargetText.split(target);
        if (t == null || t.sig() != null) {
            return List.of();
        }
        List<Member> out = new ArrayList<>();
        for (FType type : types.apply(t.owner())) {
            FMember m = type.member(t.member());
            FType owner = type;
            if (m == null) {
                List<FType> up = typing.ancestry(type);
                for (FType a : up.subList(1, up.size())) {
                    m = a.member(t.member());
                    if (m != null) {
                        owner = a;
                        break;
                    }
                }
            }
            if (m != null) {
                out.add(new Member(owner, m));
            }
        }
        if (out.isEmpty()) {
            for (FType nested : nestedOwners(t, types)) {
                FMember m = nested.member(t.member());
                if (m != null) {
                    out.add(new Member(nested, m));
                }
            }
        }
        return out;
    }

    /** The written names that resolve to one of the members, in project or in test code. */
    List<MemberUse> memberUses(List<Member> members, boolean test) {
        List<MemberUse> out = new ArrayList<>();
        for (String name : members.stream().map(m -> m.member().name()).distinct().toList()) {
            for (MemberUse u : test ? index.testMemberUses(name) : index.memberUses(name)) {
                boolean hit =
                        typing.memberOwners(u).stream()
                                .anyMatch(o ->
                                        members.stream()
                                                .anyMatch(m ->
                                                        m.owner() == o
                                                                && m.member().name().equals(name)));
                if (hit) {
                    out.add(u);
                }
            }
        }
        return byPosition(out, u -> u.ctx().file.path, MemberUse::line);
    }

    /** The library call a target names, or null when it names a declared method or none. */
    LibraryCall libraryCall(String target) {
        TargetText t = TargetText.split(target);
        if (t == null || !findMethods(target).isEmpty()) {
            return null;
        }
        List<FType> owners =
                findTypes(t.owner()).stream()
                        .filter(o -> typing.librarySupertypeCall(o, t.member()))
                        .toList();
        if (owners.isEmpty()) {
            return null;
        }
        return new LibraryCall(owners, t.member(), t.sig() == null ? null : paramCount(t.sig()));
    }

    private static int paramCount(String sig) {
        if (sig.isEmpty()) {
            return 0;
        }
        int n = 1;
        int depth = 0;
        for (char c : sig.toCharArray()) {
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
            n += c == ',' && depth == 0 ? 1 : 0;
        }
        return n;
    }

    /** Library-inherited call sites of a method target; empty when the target is not one. */
    List<Hit> inheritedHits(String target) {
        LibraryCall lc = libraryCall(target);
        return lc == null ? List.of() : libraryHits(lc);
    }

    private List<Hit> libraryHits(LibraryCall lc) {
        List<Hit> hits = new ArrayList<>();
        for (Site s : index.sites(lc.member())) {
            if (lc.arity() != null && s.argc != lc.arity()) {
                continue;
            }
            boolean exact =
                    typing.receiverTypes(s).stream()
                            .anyMatch(r -> lc.owners().stream().anyMatch(o -> o.fqn.equals(r.fqn)));
            ReceiverTyping.Res r = exact ? typing.resolve(s) : null;
            if (r != null && r.candidates().isEmpty() && "library".equals(r.how())) {
                hits.add(new Hit(s, new ReceiverTyping.Res(List.of(), LIBRARY_SUPERTYPE), null));
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    // ---- not found

    /** The reply for a name that resolves to nothing, with the real names it could mean. */
    String notFound(String target) {
        return new NotFound(this).reply(target);
    }

    /** The reply for a path the index has nothing of; it says so when the file is there. */
    String noOutline(String path) {
        String hint = "\nit is on disk without an outline: read it directly";
        return "Not found: " + path + (index.onDisk(path) ? hint : "");
    }

    // ---- callers

    List<Hit> directCallers(List<FMethod> targets) {
        return callersIn(targets, index::sites);
    }

    /** Callers in test code: kept apart from the production rows and counts. */
    List<Hit> testCallers(List<FMethod> targets) {
        return callersIn(targets, index::testSites);
    }

    private List<Hit> callersIn(List<FMethod> targets, Function<String, List<Site>> sitesOf) {
        List<FMethod> called = FMethod.withBuilds(targets);
        Set<String> names = new TreeSet<>();
        called.forEach(m -> names.add(m.name));
        List<Hit> hits = new ArrayList<>();
        for (String name : names) {
            for (Site s : sitesOf.apply(name)) {
                reaching(s, typing.resolve(s), called).ifPresent(hits::add);
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    /** The hit when a candidate is a target or an overload of one that the site binds to. */
    private Optional<Hit> reaching(Site s, ReceiverTyping.Res r, List<FMethod> targets) {
        for (FMethod t : targets) {
            boolean near =
                    r.candidates().stream()
                            .anyMatch(c ->
                                    (typing.reaches(c, t) && typing.dispatchesTo(s, c, t))
                                            || typing.overloadOf(c, t));
            // a reference names every overload: what it is handed decides among them
            near |=
                    s.methodRef
                            && r.candidates().stream()
                                    .anyMatch(c -> c.owner == t.owner && c.name.equals(t.name));
            ReceiverTyping.Bound b =
                    near && !typing.wiredElsewhere(s, t)
                            ? typing.bindOverload(s, t, targets)
                            : null;
            if (b != null && b.binds()) {
                return Optional.of(new Hit(s, r, b.tag()));
            }
        }
        return Optional.empty();
    }

    /** Sorts by file path, then line: the one order every row list uses. */
    static <T> List<T> byPosition(List<T> rows, Function<T, String> file, ToIntFunction<T> line) {
        List<T> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(file).thenComparingInt(line));
        return sorted;
    }

    /** One caller is sure when its site has one candidate and a known receiver. */
    static boolean sure(ReceiverTyping.Res r) {
        return r.candidates().size() == 1 && !r.how().isEmpty();
    }

    // ---- row text

    static String rel(String path) {
        return path.replace('\\', '/');
    }

    static String where(Site s) {
        return rel(s.ctx.file.path) + ":" + s.line;
    }

    /** The method of a context shown by its display, else the type that holds the initializer. */
    static String who(Ctx ctx) {
        return ctx.method != null ? ctx.method.display() : ctx.type.display();
    }

    /** A row: {@code file:line subject [tags]}, two-space indented when it stands alone. */
    static Reply.Row row(String file, int line, String subject, String... tags) {
        return new Reply.Row(rel(file), line, subject + tags(tags));
    }

    static Reply.Row row(Site s, String subject, String... tags) {
        return row(s.ctx.file.path, s.line, subject, tags);
    }

    /** One {@code target} line for a resolved thing. */
    static String targetRow(String subject, String file, int line) {
        return "target  " + subject + "  " + rel(file) + ":" + line + "\n";
    }

    /**
     * The target lines of resolved methods: only when the text typed differs or several matched.
     */
    static String methodTargets(String typed, List<FMethod> methods) {
        // one method, named as typed (parameters left out is still the same name)
        String shown = methods.get(0).display();
        String bare = TargetText.plain(typed).replace(" ", "");
        if (methods.size() == 1 && (shown.equals(bare) || shown.startsWith(bare + "("))) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        methods.forEach(m -> out.append(targetRow(m.display(), m.owner.file.path, m.line)));
        return out.toString();
    }

    /** The other lines of an xN row, at most five, then the count left. */
    static String also(List<Integer> other) {
        if (other == null || other.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder("also ");
        int shown = Math.min(5, other.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(':').append(other.get(i));
        }
        if (other.size() > shown) {
            out.append(", +").append(other.size() - shown);
        }
        return out.toString();
    }

    /** The bracket of the non-empty tags, or nothing when there are none. */
    static String tags(String... parts) {
        String joined = joinTags(parts);
        return joined.isEmpty() ? "" : "  [" + joined + "]";
    }

    /** The non-empty tags, joined. */
    static String joinTags(String... parts) {
        return Arrays.stream(parts)
                .filter(p -> p != null && !p.isEmpty())
                .collect(Collectors.joining("; "));
    }

    // ---- types, routes, config

    /** The written names, in project or in test code, that resolve to one of the types. */
    List<TypeUse> typeUses(List<FType> types, String simple, boolean test) {
        List<TypeUse> rows =
                (test ? index.testTypeUses(simple) : index.typeUses(simple))
                        .stream()
                                .filter(u ->
                                        typing.typesNamed(u).stream().anyMatch(types::contains))
                                .toList();
        return byPosition(rows, u -> u.ctx().file.path, TypeUse::line);
    }

    List<Route> routesMatching(String substring) {
        return index.routes().stream()
                .filter(r -> r.path().contains(substring))
                .sorted(
                        Comparator.comparing(Route::path)
                                .thenComparing(Route::verb)
                                .thenComparing(Route::file)
                                .thenComparingInt(Route::line))
                .toList();
    }

    /** The handler a row names: a reference by the method it resolves to, else as written. */
    String handlerText(Route r) {
        if (r.handler() == null) {
            return r.functional() && r.endLine() > 0
                    ? "(lambda in " + r.owner() + "." + r.enclosing() + ")"
                    : null;
        }
        if (r.recv() == null) {
            return r.owner() + "." + r.handler();
        }
        List<FMethod> ms = handlerMethods(r);
        return ms.isEmpty()
                ? r.recv() + "::" + r.handler()
                : ms.get(0).owner.display() + "." + r.handler();
    }

    private static boolean routeOwner(Route r, FType t) {
        return rel(t.file.path).equals(rel(r.file()))
                && (t.display().equals(r.owner()) || t.fqn.equals(r.owner()));
    }

    /** The handler methods of a route, in the route's own file on its owner. */
    List<FMethod> handlerMethods(Route r) {
        if (r.handler() == null) {
            return List.of();
        }
        return r.functional() && r.recv() != null
                ? RouteReference.methods(index, typing, r)
                : index.types(Names.simple(r.owner())).stream()
                        .filter(t -> routeOwner(r, t))
                        .flatMap(t -> t.methods.stream())
                        .filter(m -> m.name.equals(r.handler()) && r.at(m))
                        .toList();
    }

    /** Whether the route's handler is the method or its override, or its lambda holds the line. */
    boolean handles(Route r, FMethod by, int line) {
        if (r.handler() != null) {
            return handlerMethods(r).stream().anyMatch(h -> typing.reaches(h, by));
        }
        return routeOwner(r, by.owner)
                && r.enclosing().equals(by.name)
                && line >= r.line()
                && line <= r.endLine();
    }

    /** The route rows a {@code VERB /path} target names. */
    List<Route> routesAt(String target) {
        int space = target.indexOf(' ');
        String http = target.substring(0, space);
        String path = target.substring(space + 1).trim();
        return index.routes().stream()
                .filter(r -> r.verb().equals(http) && r.path().equals(path))
                .sorted(Comparator.comparing(Route::file).thenComparingInt(Route::line))
                .toList();
    }

    /** The target lines of routes: the handler method, or the route's own cite for a lambda. */
    String routeTargets(List<Route> routes) {
        StringBuilder out = new StringBuilder();
        for (Route r : routes) {
            List<FMethod> ms = handlerMethods(r);
            if (ms.isEmpty()) {
                String handler = handlerText(r);
                out.append(
                        targetRow(
                                handler == null ? r.verb() + " " + r.path() : handler,
                                r.file(),
                                r.line()));
            }
            ms.forEach(m -> out.append(targetRow(m.display(), m.owner.file.path, m.line)));
        }
        return out.toString();
    }

    /** The rows of a config key: the fields bound to it, then its lines in the config files. */
    List<Reply.Row> configRows(String key) {
        List<Reply.Row> rows = new ArrayList<>();
        for (ConfigKeys.Bound b : config.boundTo(key)) {
            rows.add(row(b.owner().file.path, b.bind().line(), boundName(b)));
        }
        config.linesOf(key).forEach(l -> rows.add(row(l.file(), l.line(), key)));
        return rows;
    }

    /** What a key is bound to: a field, a method that reads it, or the type its condition is on. */
    static String boundName(ConfigKeys.Bound b) {
        String owner = b.owner().display();
        return b.bind().field().equals(b.owner().simple) ? owner : owner + "." + b.bind().field();
    }

    /** The fields bound to a key. */
    List<Member> boundMembers(String key) {
        return config.boundTo(key).stream()
                .filter(b -> b.owner().member(b.bind().field()) != null)
                .map(b -> new Member(b.owner(), b.owner().member(b.bind().field())))
                .toList();
    }

    /** The accessors of the fields bound to a key. */
    List<FMethod> accessors(String key) {
        List<FMethod> accessors = new ArrayList<>();
        config.boundTo(key).forEach(b -> accessors.addAll(config.accessors(b)));
        return accessors;
    }
}
