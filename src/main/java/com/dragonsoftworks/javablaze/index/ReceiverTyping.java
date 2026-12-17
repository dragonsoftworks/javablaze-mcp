/*
 * NOTICE: logic ported from codegraph (MIT), name-matcher.js / import-resolver.js Java parts: javaClassInScope,
 * isJavaMethodInScope, javaSupertypesOf, javaStaticImportsOf, resolveOnJavaType, resolveMethodOnType,
 * matchDottedCallChain, matchMethodCallOn strategies 2 and 3. Re-implemented in Java.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Resolves each call site to at most one target, by the receiver's written type. */
public final class ReceiverTyping {

    /**
     * A type as far as names reach: a source declaration, or only a simple name (outside the
     * sources).
     */
    public record T(String simple, FType decl) {}

    /** Candidates of a site and how they were found. */
    public record Res(List<FMethod> candidates, String how) {}

    private final SourceIndex index;
    private final Map<Site, Res> memo = new IdentityHashMap<>();
    private final Map<FType, List<FType>> supersMemo = new IdentityHashMap<>();
    private final Set<Site> active = Collections.newSetFromMap(new IdentityHashMap<>());

    public ReceiverTyping(SourceIndex index) {
        this.index = index;
    }

    /**
     * javaClassInScope: own file, single import, same package, on-demand import; several equally
     * near = all.
     */
    public List<FType> typeInScope(String simple, FFile file, FType from) {
        List<FType> all = index.types(simple);
        if (all.isEmpty()) {
            return List.of();
        }
        List<FType> enclosing = memberOfEnclosing(all, from);
        if (!enclosing.isEmpty()) {
            return enclosing;
        }
        List<FType> own = all.stream().filter(t -> t.file == file && t.outer == null).toList();
        if (!own.isEmpty()) {
            return own;
        }
        String single = file.single.get(simple);
        if (single != null) {
            return Optional.ofNullable(index.typesByFqn.get(single))
                    .map(List::of)
                    .orElseGet(List::of);
        }
        return samePackageOrDemand(all, file);
    }

    /** A candidate nested in an enclosing type or in one of its supertypes. */
    private List<FType> memberOfEnclosing(List<FType> all, FType from) {
        for (FType t = from; t != null; t = t.outer) {
            List<FType> hit = nestedIn(all, t);
            if (hit.isEmpty()) {
                for (FType sup : supertypes(t)) {
                    hit = nestedIn(all, sup);
                    if (!hit.isEmpty()) {
                        break;
                    }
                }
            }
            if (!hit.isEmpty()) {
                return hit;
            }
        }
        return List.of();
    }

    private static List<FType> nestedIn(List<FType> all, FType owner) {
        for (FType m : all) {
            if (m.outer == owner) {
                return List.of(m);
            }
        }
        return List.of();
    }

    private static List<FType> samePackageOrDemand(List<FType> all, FFile file) {
        List<FType> local =
                all.stream().filter(t -> t.outer == null && t.file.pkg.equals(file.pkg)).toList();
        if (!local.isEmpty()) {
            return local;
        }
        return all.stream()
                .filter(t -> file.demand.contains(t.outer == null ? t.file.pkg : t.outer.fqn))
                .toList();
    }

    /** javaSupertypesOf, resolved in the declaring file's scope. */
    public List<FType> supertypes(FType t) {
        List<FType> hit = supersMemo.get(t);
        if (hit != null) {
            return hit;
        }
        supersMemo.put(t, List.of());
        List<FType> out = new ArrayList<>();
        for (String s : t.supers) {
            out.addAll(typeInScope(s, t.file, t.outer));
        }
        supersMemo.put(t, out);
        return out;
    }

    /** Type and all its source ancestors, nearest first. */
    public List<FType> ancestry(FType t) {
        List<FType> out = new ArrayList<>();
        Deque<FType> q = new ArrayDeque<>(List.of(t));
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!q.isEmpty() && seen.size() < 40) {
            FType x = q.poll();
            if (seen.add(x)) {
                out.add(x);
                q.addAll(supertypes(x));
            }
        }
        return out;
    }

    public boolean isSubtype(FType sub, FType sup) {
        return ancestry(sub).contains(sup);
    }

    /** Supertypes every class or record has, which declare no call target of the project type. */
    private static final Set<String> IMPLICIT_OUTSIDE_SUPERS =
            Set.of("Object", "Record", "Enum", "Serializable", "Cloneable");

    /**
     * True when a source type inherits from a type outside the sources (a library supertype whose
     * methods have no declaration in the checkout).
     */
    public boolean hasOutsideSuper(FType t) {
        if (t == null) {
            return false;
        }
        for (FType a : ancestry(t)) {
            for (String s : a.supers) {
                if (s != null
                        && !IMPLICIT_OUTSIDE_SUPERS.contains(s)
                        && typeInScope(s, a.file, a.outer).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A call on a source type that names a method no source type of its hierarchy declares, while
     * the hierarchy inherits from a library supertype: it is a library call on the receiver type.
     */
    public boolean librarySupertypeCall(FType t, String name) {
        if (t == null || !hasOutsideSuper(t)) {
            return false;
        }
        for (FType a : ancestry(t)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The source types a site's receiver is statically typed as (exact declared types only). */
    public List<FType> receiverTypes(Site s) {
        List<FType> out = new ArrayList<>();
        for (T t : typeOf(s.recv, s.ctx)) {
            if (t.decl() != null) {
                out.add(t.decl());
            }
        }
        return out;
    }

    private List<T> resolveName(String simple, Ctx ctx) {
        if (simple == null) {
            return List.of();
        }
        List<FType> decls = typeInScope(simple, ctx.file, ctx.type);
        if (decls.isEmpty()) {
            return List.of(new T(simple, null));
        }
        return decls.stream().map(d -> new T(simple, d)).toList();
    }

    /** Static type of an expression; empty = unknown. */
    public List<T> typeOf(TExpr e, Ctx ctx) {
        if (e instanceof Implicit || e instanceof This) {
            return List.of(new T(ctx.type.simple, ctx.type));
        }
        if (e instanceof Super) {
            return supertypes(ctx.type).stream().map(d -> new T(d.simple, d)).toList();
        }
        if (e instanceof Named n) {
            return resolveName(n.simple(), ctx);
        }
        if (e instanceof Name n) {
            return nameType(n.id(), ctx);
        }
        if (e instanceof QName q) {
            return qualifiedType(q, ctx);
        }
        if (e instanceof FieldOf f) {
            return fieldOf(typeOf(f.recv(), ctx), f.field());
        }
        if (e instanceof CallOf c) {
            return callResultType(c);
        }
        return List.of();
    }

    private List<T> qualifiedType(QName q, Ctx ctx) {
        List<T> cur = nameType(q.ids().get(0), ctx);
        int i = 1;
        if (cur.isEmpty()) {
            // package-qualified type: longest dotted prefix that is a source type
            for (int k = q.ids().size(); k > 1 && cur.isEmpty(); k--) {
                FType t = index.typesByFqn.get(String.join(".", q.ids().subList(0, k)));
                if (t != null) {
                    cur = List.of(new T(t.simple, t));
                    i = k;
                }
            }
        }
        for (; i < q.ids().size() && !cur.isEmpty(); i++) {
            cur = fieldOf(cur, q.ids().get(i));
        }
        return cur;
    }

    private List<T> callResultType(CallOf c) {
        Map<String, T> out = new LinkedHashMap<>();
        for (FMethod m : resolve(c.site()).candidates()) {
            if (m.ret == null) {
                continue;
            }
            for (T t : resolveName(m.ret, m.ctx)) {
                out.putIfAbsent(t.simple() + "@" + (t.decl() == null ? "" : t.decl().fqn), t);
            }
        }
        return out.size() == 1 ? new ArrayList<>(out.values()) : List.of();
    }

    private List<T> fieldOf(List<T> owners, String field) {
        List<T> out = new ArrayList<>();
        for (T o : owners) {
            if (o.decl() == null) {
                continue;
            }
            Optional<List<T>> f = fieldTypeIn(o.decl(), field);
            if (f.isPresent()) {
                out.addAll(f.get());
            } else {
                // a nested type named like the segment
                for (FType n : index.types(field)) {
                    if (n.outer == o.decl()) {
                        out.add(new T(n.simple, n));
                    }
                }
            }
        }
        return out;
    }

    /** Empty when no ancestor declares the field. */
    private Optional<List<T>> fieldTypeIn(FType owner, String field) {
        for (FType a : ancestry(owner)) {
            if (a.fields.containsKey(field)) {
                String ty = a.fields.get(field);
                if (ty == null) {
                    return Optional.of(List.of());
                }
                List<FType> d = typeInScope(ty, a.file, a);
                return Optional.of(
                        d.isEmpty()
                                ? List.of(new T(ty, null))
                                : d.stream().map(x -> new T(ty, x)).toList());
            }
        }
        return Optional.empty();
    }

    private List<T> nameType(String id, Ctx ctx) {
        TExpr local = ctx.locals.get(id);
        if (local != null) {
            // a local is typed only from its written type or `var x = new X(..)`
            return local instanceof Named ? typeOf(local, ctx) : List.of();
        }
        for (FType t = ctx.type; t != null; t = t.outer) {
            Optional<List<T>> f = fieldTypeIn(t, id);
            if (f.isPresent()) {
                return f.get();
            }
        }
        if (!id.isEmpty() && Character.isUpperCase(id.charAt(0))) {
            return resolveName(id, ctx);
        }
        return List.of();
    }

    /** Methods named so in a type's hierarchy, nearest declaration per signature. */
    private List<FMethod> methodsIn(FType t, String name, int argc) {
        List<FMethod> out = new ArrayList<>();
        Set<String> sigs = new LinkedHashSet<>();
        for (FType a : ancestry(t)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)
                        && m.arityFits(argc)
                        && sigs.add(String.join(",", m.params))) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    public Res resolve(Site s) {
        Res hit = memo.get(s);
        if (hit != null) {
            return hit;
        }
        if (!active.add(s)) {
            return new Res(List.of(), "cycle");
        }
        Res r;
        try {
            r = guessedAccessor(s, narrow(s, visible(s, compute(s))));
        } finally {
            active.remove(s);
        }
        memo.put(s, r);
        return r;
    }

    /**
     * A private method is reachable only from inside its outermost type; no strategy may pick it
     * elsewhere.
     */
    private static Res visible(Site s, Res r) {
        List<FMethod> kept =
                r.candidates().stream()
                        .filter(m -> !m.isPrivate || outermost(m.owner) == outermost(s.ctx.type))
                        .toList();
        return kept.size() == r.candidates().size() ? r : new Res(kept, r.how());
    }

    private static FType outermost(FType t) {
        FType o = t;
        while (o.outer != null) {
            o = o.outer;
        }
        return o;
    }

    /**
     * isGuessedRecordAccessor: a by-name or nearest-owner guess that lands on an implicit record
     * accessor counts only inside that record.
     */
    private static Res guessedAccessor(Site s, Res r) {
        if (r.candidates().size() != 1
                || !("receiver unknown".equals(r.how()) || "exact-match".equals(r.how()))) {
            return r;
        }
        FMethod m = r.candidates().get(0);
        if (!m.recordAccessor) {
            return r;
        }
        FType rec = m.owner;
        boolean inside =
                rec.file == s.ctx.file && rec.firstLine <= s.line && rec.lastLine >= s.line;
        return inside ? r : new Res(List.of(), "receiver unknown");
    }

    private Res compute(Site s) {
        Ctx ctx = s.ctx;
        if (s.recv instanceof Implicit) {
            return computeImplicit(s);
        }
        if (s.recv instanceof CallOf c && !chainRoot(c.site())) {
            // a chain stays unresolved unless rooted at a type
            return new Res(List.of(), "outside sources");
        }
        if (s.recv instanceof Name n && lombokLog(n.id(), ctx)) {
            return new Res(List.of(), "outside sources");
        }
        List<T> types = typeOf(s.recv, ctx);
        if (types.isEmpty()) {
            return byNameOnly(s, recvText(s.recv));
        }
        return computeTyped(s, types);
    }

    /** matchByExactName + matchEnclosingScopeMember: nearest enclosing owner wins, one target. */
    private Res computeImplicit(Site s) {
        boolean library = false;
        for (FType t = s.ctx.type; t != null; t = t.outer) {
            FMethod m = onType(t, s, 0);
            if (m != null) {
                return one(m, "exact-match");
            }
            library |= librarySupertypeCall(t, s.name);
        }
        if (library) {
            return new Res(List.of(), "library");
        }
        FMethod imported = staticImportTarget(s);
        return imported != null ? one(imported, "import") : byNameOnly(s, null);
    }

    private FMethod staticImportTarget(Site s) {
        Ctx ctx = s.ctx;
        String owner = ctx.file.staticMembers.get(s.name);
        List<String> owners =
                owner != null ? List.of(owner) : new ArrayList<>(ctx.file.staticOwners);
        for (String o : owners) {
            for (FType d : typeInScopeStatic(o, ctx)) {
                FMethod m = onType(d, s, 0);
                if (m != null) {
                    return m;
                }
            }
        }
        return null;
    }

    private Res computeTyped(Site s, List<T> types) {
        for (T t : types) {
            FMethod m = onReceiverType(t, s);
            if (m != null) {
                return one(m, "receiver type");
            }
        }
        if (types.stream()
                .anyMatch(t -> t.decl() != null && librarySupertypeCall(t.decl(), s.name))) {
            return new Res(List.of(), "library");
        }
        boolean declared =
                types.stream()
                        .anyMatch(t -> t.decl() != null || !index.types(t.simple()).isEmpty());
        if (declared && s.methodRef) {
            // x::name has a known receiver type; a source type without the method is no by-name
            // guess
            return new Res(List.of(), "outside sources");
        }
        // a source type without the method falls through to the by-name strategies, like codegraph;
        // a type variable (E, T2, ID) is no type codegraph knows: the by-name strategies decide
        return declared || allTypeVariables(types)
                ? byNameOnly(s, recvText(s.recv))
                : new Res(List.of(), "outside sources");
    }

    /** javaTypeRef: a source type out of scope (e.g. nested) still names the type. */
    private FMethod onReceiverType(T t, Site s) {
        if (t.decl() != null) {
            return onType(t.decl(), s, 0);
        }
        if (!index.types(t.simple()).isEmpty()) {
            return onName(t.simple(), s, 0, new HashSet<>());
        }
        return null;
    }

    private static boolean allTypeVariables(List<T> types) {
        // regex: matches a Java type-variable name read from the index, not code text.
        return types.stream()
                .allMatch(t ->
                        t.decl() == null
                                && t.simple() != null
                                && t.simple().matches("[A-Z][A-Z0-9]{0,2}"));
    }

    private static final Set<String> LOMBOK_LOG =
            Set.of(
                    "Slf4j",
                    "XSlf4j",
                    "Log",
                    "Log4j",
                    "Log4j2",
                    "CommonsLog",
                    "JBossLog",
                    "Flogger",
                    "CustomLog");

    /** Lombok's log field: its declared type is a logger outside the sources. */
    private boolean lombokLog(String id, Ctx ctx) {
        if (!"log".equals(id) || ctx.locals.containsKey(id) || fieldOwner(id, ctx) != null) {
            return false;
        }
        for (FType t = ctx.type; t != null; t = t.outer) {
            if (t.annotations.stream().anyMatch(LOMBOK_LOG::contains)) {
                return true;
            }
        }
        return false;
    }

    private static Res one(FMethod m, String how) {
        return new Res(List.of(m), how);
    }

    /** One link only: `Type.m().n`, or `m().n` on the enclosing type. */
    private boolean chainRoot(Site inner) {
        TExpr r = inner.recv;
        // an unqualified call names a method of the enclosing type: its declared return type is
        // exact
        if (r instanceof Named || r instanceof Implicit || r instanceof This) {
            return true;
        }
        if (r instanceof Name n) {
            boolean variable =
                    inner.ctx.locals.get(n.id()) != null || fieldOwner(n.id(), inner.ctx) != null;
            if (variable) {
                // a typed variable: the link is exact when its one method is found on that type
                Res res = resolve(inner);
                return "receiver type".equals(res.how()) && res.candidates().size() == 1;
            }
            return !n.id().isEmpty() && Character.isUpperCase(n.id().charAt(0));
        }
        return false;
    }

    /**
     * The site calls through a field wired to a bean by name, and every class that writes that bean
     * name is unrelated to the target's owner: the call cannot reach the target.
     */
    public boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || s.ctx.locals.containsKey(n.id())) {
            return false;
        }
        FType owner = fieldOwner(n.id(), s.ctx);
        if (owner == null) {
            return false;
        }
        String wire = wireOf(owner, n.id());
        if (wire == null) {
            return false;
        }
        List<FType> named = beansNamed(wire);
        return !named.isEmpty() && named.stream().noneMatch(t -> isSubtype(t, target.owner));
    }

    private String wireOf(FType owner, String field) {
        for (FType a : ancestry(owner)) {
            if (a.fields.containsKey(field)) {
                return a.wires.get(field);
            }
        }
        return null;
    }

    private List<FType> beansNamed(String wire) {
        List<FType> out = new ArrayList<>();
        for (List<FType> ts : index.typesBySimple.values()) {
            for (FType t : ts) {
                if (wire.equals(t.beanName)) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    private FType fieldOwner(String id, Ctx ctx) {
        for (FType t = ctx.type; t != null; t = t.outer) {
            if (fieldTypeIn(t, id).isPresent()) {
                return t;
            }
        }
        return null;
    }

    /** resolveOnJavaType: the type's own method, else resolveMethodOnType by its simple name. */
    private FMethod onType(FType t, Site s, int depth) {
        FMethod best = null;
        for (FMethod m : t.methods) {
            if (m.name.equals(s.name)
                    && (best == null || (m.arityFits(s.argc) && !best.arityFits(s.argc)))) {
                best = m;
            }
        }
        return best != null ? best : onName(t.simple, s, depth, new HashSet<>());
    }

    /**
     * resolveMethodOnType: methods named so on any type of that simple name, call-site file first;
     * none = the supertypes of those types by simple name, to depth 4.
     */
    private FMethod onName(String type, Site s, int depth, Set<String> tried) {
        FMethod first = sameNamed(type, s);
        if (first != null || depth >= 4) {
            return first;
        }
        for (FType t : index.types(type)) {
            for (String sup : t.supers) {
                if (sup != null && tried.add(sup)) {
                    FMethod m = onName(sup, s, depth + 1, tried);
                    if (m != null) {
                        return m;
                    }
                }
            }
        }
        return null;
    }

    /** A method of that name on a type of that simple name, the call-site file's own first. */
    private FMethod sameNamed(String type, Site s) {
        FMethod first = null;
        for (FMethod m : index.methodsByName.getOrDefault(s.name, List.of())) {
            if (!m.owner.simple.equals(type)) {
                continue;
            }
            if (m.owner.file == s.ctx.file) {
                return m;
            }
            if (first == null) {
                first = m;
            }
        }
        return first;
    }

    private List<FType> typeInScopeStatic(String simple, Ctx ctx) {
        List<FType> out = new ArrayList<>(index.types(simple));
        return out.size() <= 1 ? out : typeInScope(simple, ctx.file, ctx.type);
    }

    private static final Set<String> JAVA_STD_METHODS =
            Set.of(
                    "equals",
                    "hashCode",
                    "toString",
                    "getClass",
                    "compareTo",
                    "get",
                    "put",
                    "add",
                    "remove",
                    "contains",
                    "containsKey",
                    "containsValue",
                    "size",
                    "isEmpty",
                    "clear",
                    "iterator",
                    "hasNext",
                    "next",
                    "stream",
                    "forEach",
                    "keySet",
                    "values",
                    "entrySet",
                    "addAll",
                    "removeAll",
                    "putAll",
                    "putIfAbsent",
                    "getOrDefault",
                    "computeIfAbsent",
                    "indexOf",
                    "toArray",
                    "subList",
                    "length",
                    "charAt",
                    "substring",
                    "trim",
                    "split",
                    "startsWith",
                    "endsWith",
                    "equalsIgnoreCase",
                    "toLowerCase",
                    "toUpperCase",
                    "replace",
                    "format",
                    "valueOf",
                    "map",
                    "filter",
                    "orElse",
                    "orElseGet",
                    "orElseThrow",
                    "ifPresent",
                    "isPresent",
                    "collect",
                    "findFirst",
                    "anyMatch",
                    "allMatch",
                    "postDelayed",
                    "removeCallbacks",
                    "obtainMessage",
                    "getResources",
                    "getSystemService",
                    "findViewById",
                    "setVisibility",
                    "startActivity");

    private static String recvText(TExpr e) {
        if (e instanceof Name n) {
            return n.id();
        }
        if (e instanceof QName q) {
            return String.join(".", q.ids());
        }
        if (e instanceof This) {
            return "this";
        }
        if (e instanceof FieldOf f) {
            String r = recvText(f.recv());
            return r == null ? null : r + "." + f.field();
        }
        return null;
    }

    /** receiverLink: last link, or the one before an UPPER_CASE constant. */
    private static String link(String recv) {
        String[] links = recv.split("\\.");
        String last = links[links.length - 1];
        // regex: constant-name test
        return links.length > 1 && last.matches("[A-Z][A-Z0-9_]+") ? links[links.length - 2] : last;
    }

    /** Camel-case words of a name, as in the receiver-word match. */
    private static List<String> camel(String str) {
        // regex: camel-case word split
        String x =
                str.replaceAll("([a-z])([A-Z])", "$1 $2")
                        .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        List<String> out = new ArrayList<>();
        for (String w : x.split("[\\s._:/\\\\]+")) {
            if (w.length() > 1) {
                out.add(w);
            }
        }
        return out;
    }

    private static String flat(String w) {
        // regex: strip non-alphanumerics and trailing digits
        return w.replaceAll("[^A-Za-z0-9]", "").replaceAll("\\d+$", "").toLowerCase(Locale.ROOT);
    }

    /** The qualified-name owner path, joined with spaces for word splitting. */
    private static String ownerPath(FType t) {
        StringBuilder b = new StringBuilder(t.simple);
        for (FType o = t.outer; o != null; o = o.outer) {
            b.insert(0, o.simple + "::");
        }
        return t.file.pkg + "::" + b;
    }

    /** sharesReceiverWord via receiverNamesOwner (Java). */
    private static boolean namesOwner(String recv, FMethod m) {
        String last = Names.simple(recv);
        if (flat(last).equals(flat(m.owner.simple))) {
            return true;
        }
        Set<String> owner = new LinkedHashSet<>();
        for (String w : camel(ownerPath(m.owner))) {
            String f = flat(w);
            if (f.length() > 2) {
                owner.add(f);
            }
        }
        for (String w : camel(recv)) {
            if (owner.contains(flat(w))) {
                return true;
            }
        }
        return false;
    }

    private final Map<FFile, Boolean> testMemo = new IdentityHashMap<>();

    /** A file that reads as a test (name or folder). */
    boolean testFile(FFile f) {
        return testMemo.computeIfAbsent(f, k -> Sources.readsAsTestPath(k.path.replace('\\', '/')));
    }

    private static boolean anon(FType t) {
        for (FType x = t; x != null; x = x.outer) {
            if (x.simple.startsWith("<anon")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Receiver unknown: a class named like the receiver, else the one reachable method of that
     * name, else the best camel-case word score.
     */
    private Res byNameOnly(Site s, String recv) {
        FMethod viaType = recvNamedType(s, recv);
        if (viaType != null) {
            return one(viaType, "receiver unknown");
        }
        Res none = new Res(List.of(), "receiver unknown");
        List<FMethod> all = byPath(index.methodsByName.getOrDefault(s.name, List.of()));
        if (recv == null || all.isEmpty() || all.size() > 500) {
            return none;
        }
        if (!testFile(s.ctx.file)) {
            all = all.stream().filter(m -> !testFile(m.owner.file)).toList();
        }
        List<FMethod> reach =
                all.stream().filter(m -> !anon(m.owner) || m.owner.file == s.ctx.file).toList();
        boolean scopedOut = reach.size() != all.size();
        boolean std = JAVA_STD_METHODS.contains(s.name) && !"this".equals(recv);
        if (reach.size() == 1 && !scopedOut && !(std && !namesOwner(link(recv), reach.get(0)))) {
            return reach.get(0) == s.ctx.method ? none : one(reach.get(0), "receiver unknown");
        }
        if (reach.isEmpty()) {
            return none;
        }
        FMethod best = bestByWords(s, link(recv), reach, std);
        return best != null && best != s.ctx.method ? one(best, "receiver unknown") : none;
    }

    /** A class named like the receiver (its first letter upper-cased) that has the method. */
    private FMethod recvNamedType(Site s, String recv) {
        if (recv == null || recv.isEmpty() || recv.contains(".")) {
            return null;
        }
        String cap = Character.toUpperCase(recv.charAt(0)) + recv.substring(1);
        if (cap.equals(recv)) {
            return null;
        }
        boolean prod = !testFile(s.ctx.file);
        for (FType t : preferFile(index.types(cap), s.ctx.file)) {
            if ((anon(t) && t.file != s.ctx.file) || (prod && testFile(t.file))) {
                continue;
            }
            FMethod m = onType(t, s, 0);
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    /** The method whose owner name shares most camel-case words with the receiver; null under 2. */
    private FMethod bestByWords(Site s, String lk, List<FMethod> reach, boolean std) {
        List<String> rw = camel(lk);
        String head = rw.isEmpty() ? null : rw.get(rw.size() - 1).toLowerCase(Locale.ROOT);
        String whole = lk.replace("_", "").toLowerCase(Locale.ROOT);
        FMethod best = null;
        int bestScore = 0;
        for (FMethod m : preferFileM(reach, s.ctx.file)) {
            if (std && !namesOwner(lk, m)) {
                continue;
            }
            int score = wordScore(rw, head, whole, camel(m.owner.simple));
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        return bestScore >= 2 ? best : null;
    }

    private static int wordScore(List<String> rw, String head, String whole, List<String> cw) {
        int score = 1;
        for (String w : rw) {
            if (cw.stream().anyMatch(c -> c.equalsIgnoreCase(w))) {
                score++;
            }
        }
        if (head != null && !cw.isEmpty() && head.equalsIgnoreCase(cw.get(cw.size() - 1))) {
            score++;
        }
        if (!cw.isEmpty() && whole.equals(String.join("", cw).toLowerCase(Locale.ROOT))) {
            score += 2;
        }
        return score;
    }

    private final Map<String, List<FMethod>> byPathMemo = new HashMap<>();

    /** Node order: by file path, then line. */
    private List<FMethod> byPath(List<FMethod> ms) {
        if (ms.isEmpty()) {
            return ms;
        }
        return byPathMemo.computeIfAbsent(
                ms.get(0).name,
                k ->
                        ms.stream()
                                .sorted(
                                        Comparator.comparing((FMethod m) -> m.owner.file.path)
                                                .thenComparingInt(m -> m.line))
                                .toList());
    }

    private static List<FType> preferFile(List<FType> ts, FFile f) {
        List<FType> out = new ArrayList<>(ts.stream().filter(t -> t.file == f).toList());
        out.addAll(ts.stream().filter(t -> t.file != f).toList());
        return out;
    }

    private static List<FMethod> preferFileM(List<FMethod> ms, FFile f) {
        List<FMethod> out = new ArrayList<>(ms.stream().filter(m -> m.owner.file == f).toList());
        out.addAll(ms.stream().filter(m -> m.owner.file != f).toList());
        return out;
    }

    /** Overloads: drop candidates whose parameter type contradicts a known argument type. */
    private Res narrow(Site s, Res r) {
        if (r.candidates().size() < 2 || s.args.isEmpty()) {
            return r;
        }
        List<List<String>> argNames = argNames(s);
        List<FMethod> kept = r.candidates().stream().filter(m -> fits(m, argNames)).toList();
        return kept.isEmpty() ? r : new Res(kept, r.how());
    }

    private static boolean fits(FMethod m, List<List<String>> args) {
        for (int i = 0; i < args.size() && i < m.params.size(); i++) {
            String p = m.params.get(i);
            List<String> a = args.get(i);
            if (a.isEmpty() || p == null || p.length() == 1 || "Object".equals(p)) {
                continue;
            }
            if (!a.contains(p)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a site binds to the target among its overloads, and the tag that says how. */
    public record Bound(boolean binds, String tag) {}

    /** True when c is a same-arity overload of target in one hierarchy. */
    public boolean overloadOf(FMethod c, FMethod target) {
        return c != target
                && c.name.equals(target.name)
                && c.params.size() == target.params.size()
                && !c.params.equals(target.params)
                && !c.isStatic
                && !target.isStatic
                && (isSubtype(c.owner, target.owner) || isSubtype(target.owner, c.owner));
    }

    /**
     * Which overload a site binds to, by the argument types known by name: one fitting overload is
     * decided, anything else is unknown. Null tag: the target has no overloads at this arity.
     */
    public Bound bindOverload(Site s, FMethod target) {
        List<FMethod> siblings = methodsIn(target.owner, target.name, s.argc);
        if (siblings.size() < 2) {
            return new Bound(true, null);
        }
        if (s.methodRef || s.args.isEmpty()) {
            return new Bound(true, "overload unknown");
        }
        List<FMethod> kept = siblings.stream().filter(m -> fits(m, argNames(s))).toList();
        if (kept.size() != 1) {
            return new Bound(true, "overload unknown");
        }
        boolean same = kept.get(0).params.equals(target.params);
        return new Bound(same, "overload " + kept.get(0).display());
    }

    private List<List<String>> argNames(Site s) {
        List<List<String>> argNames = new ArrayList<>();
        for (TExpr a : s.args) {
            Set<String> names = new LinkedHashSet<>();
            for (T t : typeOf(a, s.ctx)) {
                names.add(t.simple());
                if (t.decl() != null) {
                    ancestry(t.decl()).forEach(x -> names.add(x.simple));
                }
            }
            argNames.add(new ArrayList<>(names));
        }
        return argNames;
    }

    /** A candidate reaches a target: same method, or an override either way (dispatch). */
    public boolean reaches(FMethod c, FMethod target) {
        if (c == target) {
            return true;
        }
        if (!c.name.equals(target.name)
                || c.params.size() != target.params.size()
                || c.isStatic
                || target.isStatic) {
            return false;
        }
        if (!c.params.equals(target.params)) {
            return false;
        }
        return isSubtype(c.owner, target.owner) || isSubtype(target.owner, c.owner);
    }
}
