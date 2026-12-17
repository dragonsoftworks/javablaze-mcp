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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolves each call site to at most one target, the way codegraph does. */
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
    private final Set<Site> active = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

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
        for (FType t = from; t != null; t = t.outer) {
            for (FType m : all) {
                if (m.outer == t) {
                    return List.of(m);
                }
            }
            for (FType sup : supertypes(t)) {
                for (FType m : all) {
                    if (m.outer == sup) {
                        return List.of(m);
                    }
                }
            }
        }
        List<FType> own = all.stream().filter(t -> t.file == file && t.outer == null).toList();
        if (!own.isEmpty()) {
            return own;
        }
        String single = file.single.get(simple);
        if (single != null) {
            FType t = index.typesByFqn.get(single);
            return t == null ? List.of() : List.of(t);
        }
        List<FType> local =
                all.stream().filter(t -> t.outer == null && t.file.pkg.equals(file.pkg)).toList();
        if (!local.isEmpty()) {
            return local;
        }
        List<FType> demand =
                all.stream()
                        .filter(t ->
                                file.demand.contains(t.outer == null ? t.file.pkg : t.outer.fqn))
                        .toList();
        return demand;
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
        Set<FType> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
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
        if (e instanceof FieldOf f) {
            return fieldOf(typeOf(f.recv(), ctx), f.field());
        }
        if (e instanceof CallOf c) {
            Res r = resolve(c.site());
            Map<String, T> out = new LinkedHashMap<>();
            for (FMethod m : r.candidates()) {
                if (m.ret != null) {
                    for (T t : resolveName(m.ret, m.ctx)) {
                        out.putIfAbsent(
                                t.simple() + "@" + (t.decl() == null ? "" : t.decl().fqn), t);
                    }
                }
            }
            return out.size() == 1 ? new ArrayList<>(out.values()) : List.of();
        }
        return List.of();
    }

    private List<T> fieldOf(List<T> owners, String field) {
        List<T> out = new ArrayList<>();
        for (T o : owners) {
            if (o.decl() == null) {
                continue;
            }
            List<T> f = fieldTypeIn(o.decl(), field);
            if (f != null) {
                out.addAll(f);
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

    private List<T> fieldTypeIn(FType owner, String field) {
        for (FType a : ancestry(owner)) {
            if (a.fields.containsKey(field)) {
                String ty = a.fields.get(field);
                if (ty == null) {
                    return List.of();
                }
                List<FType> d = typeInScope(ty, a.file, a);
                return d.isEmpty()
                        ? List.of(new T(ty, null))
                        : d.stream().map(x -> new T(ty, x)).toList();
            }
        }
        return null;
    }

    private List<T> nameType(String id, Ctx ctx) {
        TExpr local = ctx.locals.get(id);
        if (local != null) {
            // codegraph types a local only from its written type or `var x = new X(..)`
            return local instanceof Named ? typeOf(local, ctx) : List.of();
        }
        for (FType t = ctx.type; t != null; t = t.outer) {
            List<T> f = fieldTypeIn(t, id);
            if (f != null) {
                return f;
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
                || !(r.how().equals("receiver unknown") || r.how().equals("exact-match"))) {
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
            // matchByExactName + matchEnclosingScopeMember: nearest enclosing owner wins, one
            // target
            boolean library = false;
            for (FType t = ctx.type; t != null; t = t.outer) {
                FMethod m = onType(t, s, 0);
                if (m != null) {
                    return one(m, "exact-match");
                }
                if (librarySupertypeCall(t, s.name)) {
                    library = true;
                }
            }
            if (library) {
                return new Res(List.of(), "library");
            }
            String owner = ctx.file.staticMembers.get(s.name);
            List<String> owners =
                    owner != null ? List.of(owner) : new ArrayList<>(ctx.file.staticOwners);
            for (String o : owners) {
                for (FType d : typeInScopeStatic(o, ctx)) {
                    FMethod m = onType(d, s, 0);
                    if (m != null) {
                        return one(m, "import");
                    }
                }
            }
            return byNameOnly(s, null);
        }
        if (s.recv instanceof CallOf c && !chainRoot(c.site())) {
            // codegraph leaves chains unresolved unless rooted at a type (matchDottedCallChain)
            return new Res(List.of(), "outside sources");
        }
        if (s.recv instanceof Name n && lombokLog(n.id(), ctx)) {
            return new Res(List.of(), "outside sources");
        }
        List<T> types = typeOf(s.recv, ctx);
        if (types.isEmpty()) {
            return byNameOnly(s, recvText(s.recv));
        }
        boolean declared = false;
        boolean library = false;
        for (T t : types) {
            // javaTypeRef: a source type out of scope (e.g. nested) still names the type
            FMethod m = null;
            if (t.decl() != null) {
                declared = true;
                m = onType(t.decl(), s, 0);
                if (m == null && librarySupertypeCall(t.decl(), s.name)) {
                    library = true;
                }
            } else if (!index.types(t.simple()).isEmpty()) {
                declared = true;
                m = onName(t.simple(), s, 0, new java.util.HashSet<>());
            }
            if (m != null) {
                return one(m, "receiver type");
            }
        }
        if (library) {
            return new Res(List.of(), "library");
        }
        // a source type without the method falls through to the by-name strategies, like codegraph
        // a type variable (E, T2, ID) is no type codegraph knows: the by-name strategies decide
        boolean typeVar =
                types.stream()
                        .allMatch(t ->
                                t.decl() == null
                                        && t.simple() != null
                                        && t.simple().matches("[A-Z][A-Z0-9]{0,2}"));
        if (declared && s.methodRef) {
            // x::name has a known receiver type; a source type without the method is no by-name
            // guess
            return new Res(List.of(), "outside sources");
        }
        return declared || typeVar
                ? byNameOnly(s, recvText(s.recv))
                : new Res(List.of(), "outside sources");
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
        String wire = null;
        for (FType a : ancestry(owner)) {
            if (a.fields.containsKey(n.id())) {
                wire = a.wires.get(n.id());
                break;
            }
        }
        if (wire == null) {
            return false;
        }
        boolean named = false;
        for (List<FType> ts : index.typesBySimple.values()) {
            for (FType t : ts) {
                if (wire.equals(t.beanName)) {
                    named = true;
                    if (isSubtype(t, target.owner)) {
                        return false;
                    }
                }
            }
        }
        return named;
    }

    private FType fieldOwner(String id, Ctx ctx) {
        for (FType t = ctx.type; t != null; t = t.outer) {
            if (fieldTypeIn(t, id) != null) {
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
        return best != null ? best : onName(t.simple, s, depth, new java.util.HashSet<>());
    }

    /**
     * resolveMethodOnType: methods named so on any type of that simple name, call-site file first;
     * none = the supertypes of those types by simple name, to depth 4.
     */
    private FMethod onName(String type, Site s, int depth, Set<String> tried) {
        FMethod first = null;
        for (FMethod m : index.methodsByName.getOrDefault(s.name, List.of())) {
            if (m.owner.simple.equals(type)) {
                if (m.owner.file == s.ctx.file) {
                    return m;
                }
                if (first == null) {
                    first = m;
                }
            }
        }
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
        // regex: codegraph receiverLink constant test
        return links.length > 1 && last.matches("[A-Z][A-Z0-9_]+") ? links[links.length - 2] : last;
    }

    /** splitCamelCase of codegraph: words longer than one character. */
    private static List<String> camel(String str) {
        // regex: codegraph splitCamelCase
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
        // regex: codegraph flatWord
        return w.replaceAll("[^A-Za-z0-9]", "")
                .replaceAll("\\d+$", "")
                .toLowerCase(java.util.Locale.ROOT);
    }

    /** qualified-name owner path of codegraph, joined with spaces for word splitting. */
    private static String ownerPath(FType t) {
        StringBuilder b = new StringBuilder(t.simple);
        for (FType o = t.outer; o != null; o = o.outer) {
            b.insert(0, o.simple + "::");
        }
        return t.file.pkg + "::" + b;
    }

    /** sharesReceiverWord via receiverNamesOwner (Java). */
    private static boolean namesOwner(String recv, FMethod m) {
        String last = recv.substring(recv.lastIndexOf('.') + 1);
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

    /** codegraph query-utils readsAsTestPath: a file that reads as a test (name or folder). */
    boolean testFile(FFile f) {
        return testMemo.computeIfAbsent(f, k -> readsAsTestPath(k.path.replace('\\', '/')));
    }

    static boolean readsAsTestPath(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        String name = path.substring(path.lastIndexOf('/') + 1);
        String lowerName = name.toLowerCase(java.util.Locale.ROOT);
        // regex: codegraph readsAsTestPath file-name rules
        if (lowerName.startsWith("test_")
                || lowerName.startsWith("test.")
                || lowerName.matches(
                        ".*[._-](test|tests|unittest|unittests|spec|specs)\\.[a-z0-9]+$")
                || name.matches(".*(Test|Tests|TestCase|Tester|Spec|Specs)\\.[A-Za-z0-9]+$")) {
            return true;
        }
        for (String d :
                List.of(
                        "/tests/",
                        "/test/",
                        "/__tests__/",
                        "/spec/",
                        "/specs/",
                        "/testlib/",
                        "/testing/",
                        "/e2e/")) {
            if (lower.contains(d)) {
                return true;
            }
        }
        for (String d : List.of("test/", "tests/", "spec/", "specs/", "e2e/")) {
            if (lower.startsWith(d)) {
                return true;
            }
        }
        // regex: codegraph readsAsTestPath folder rules
        return java.util.regex.Pattern.compile("(?:^|/)[A-Za-z0-9]*(?:Test|Tests|Spec)/")
                        .matcher(path)
                        .find()
                || java.util.regex.Pattern.compile(
                                "(?:^|/)(?:[\\w.]+[-_]test(?:s|ing)?|testdata|testutils?|test[-_]utils?|fakes?|mocks?|__mocks__|stubs)/")
                        .matcher(lower)
                        .find()
                || java.util.regex.Pattern.compile("(?:^|/)(?:unittests|[\\w.]+[-_]unittests?)/")
                        .matcher(lower)
                        .find();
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
     * Receiver unknown, codegraph matchMethodCallOn strategies 2 and 3: a class named like the
     * receiver, else the one reachable method of that name, else the best camel-case word score.
     */
    private Res byNameOnly(Site s, String recv) {
        if (recv != null && !recv.isEmpty() && !recv.contains(".")) {
            String cap = Character.toUpperCase(recv.charAt(0)) + recv.substring(1);
            if (!cap.equals(recv)) {
                boolean prod = !testFile(s.ctx.file);
                for (FType t : preferFile(index.types(cap), s.ctx.file)) {
                    if ((anon(t) && t.file != s.ctx.file) || (prod && testFile(t.file))) {
                        continue;
                    }
                    FMethod m = onType(t, s, 0);
                    if (m != null) {
                        return one(m, "receiver unknown");
                    }
                }
            }
        }
        List<FMethod> all = byPath(index.methodsByName.getOrDefault(s.name, List.of()));
        if (recv == null || all.isEmpty() || all.size() > 500) {
            return new Res(List.of(), "receiver unknown");
        }
        if (!testFile(s.ctx.file)) {
            all = all.stream().filter(m -> !testFile(m.owner.file)).toList();
        }
        List<FMethod> reach = new ArrayList<>();
        for (FMethod m : all) {
            if (!anon(m.owner) || m.owner.file == s.ctx.file) {
                reach.add(m);
            }
        }
        boolean scopedOut = reach.size() != all.size();
        boolean std = JAVA_STD_METHODS.contains(s.name) && !"this".equals(recv);
        if (reach.size() == 1 && !scopedOut && !(std && !namesOwner(link(recv), reach.get(0)))) {
            return reach.get(0) == s.ctx.method
                    ? new Res(List.of(), "receiver unknown")
                    : one(reach.get(0), "receiver unknown");
        }
        if (reach.isEmpty()) {
            return new Res(List.of(), "receiver unknown");
        }
        String lk = link(recv);
        List<String> rw = camel(lk);
        String head =
                rw.isEmpty() ? null : rw.get(rw.size() - 1).toLowerCase(java.util.Locale.ROOT);
        String whole = lk.replace("_", "").toLowerCase(java.util.Locale.ROOT);
        FMethod best = null;
        int bestScore = 0;
        for (FMethod m : preferFileM(reach, s.ctx.file)) {
            if (std && !namesOwner(lk, m)) {
                continue;
            }
            List<String> cw = camel(m.owner.simple);
            int score = 0;
            for (String w : rw) {
                if (cw.stream().anyMatch(c -> c.equalsIgnoreCase(w))) {
                    score++;
                }
            }
            if (head != null && !cw.isEmpty() && head.equalsIgnoreCase(cw.get(cw.size() - 1))) {
                score++;
            }
            if (!cw.isEmpty()
                    && whole.equals(String.join("", cw).toLowerCase(java.util.Locale.ROOT))) {
                score += 2;
            }
            score++;
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        return best != null && bestScore >= 2 && best != s.ctx.method
                ? one(best, "receiver unknown")
                : new Res(List.of(), "receiver unknown");
    }

    private final Map<String, List<FMethod>> byPathMemo = new java.util.HashMap<>();

    /** codegraph node order: by file path, then line. */
    private List<FMethod> byPath(List<FMethod> ms) {
        if (ms.isEmpty()) {
            return ms;
        }
        return byPathMemo.computeIfAbsent(
                ms.get(0).name,
                k ->
                        ms.stream()
                                .sorted(
                                        java.util.Comparator.comparing(
                                                        (FMethod m) -> m.owner.file.path)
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
