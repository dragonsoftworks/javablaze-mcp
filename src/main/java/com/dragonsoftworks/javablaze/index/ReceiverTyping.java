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
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Applied;
import com.dragonsoftworks.javablaze.model.TExpr.Array;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Either;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Resolves each call site to at most one target, by the receiver's written type. */
public final class ReceiverTyping {

    /**
     * A type as far as names reach: a source declaration, or only a simple name (outside the
     * sources).
     */
    public record T(String simple, FType decl, List<T> args) {
        public T(String simple, FType decl) {
            this(simple, decl, List.of());
        }
    }

    /** Candidates of a site and how they were found. */
    public record Res(List<FMethod> candidates, String how) {}

    /** The how of a by-name guess: it carries no tag. */
    static final String GUESS = "";

    private final SourceIndex index;
    private final Map<Site, Res> memo = new IdentityHashMap<>();
    private final Map<MemberUse, List<FType>> ownerMemo = new IdentityHashMap<>();
    private final Map<FType, List<FType>> supersMemo = new IdentityHashMap<>();
    private final Set<Site> active = Collections.newSetFromMap(new IdentityHashMap<>());

    public ReceiverTyping(SourceIndex index) {
        this.index = Objects.requireNonNull(index);
    }

    /**
     * javaClassInScope: own file, single import, same package, on-demand import; several equally
     * near = all.
     */
    public List<FType> typeInScope(String simple, FFile file, FType from) {
        List<FType> all = index.types(simple, file);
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
            return Optional.ofNullable(index.type(single, file)).map(List::of).orElseGet(List::of);
        }
        return samePackageOrDemand(all, file);
    }

    /** The types a type use names; none when the written name is a value there. */
    public List<FType> typesNamed(TypeUse u) {
        Ctx ctx = u.ctx();
        int dot = u.path().indexOf('.');
        String head = dot < 0 ? u.path() : u.path().substring(0, dot);
        if (u.expression()
                && (fieldOwner(head, ctx) != null || ctx.file.staticMembers.containsKey(head))) {
            return List.of();
        }
        return dot < 0
                ? typeInScope(u.simple(), ctx.file, ctx.type)
                // regex: splits a written dotted type name
                : qualified(u.path().split("\\."), ctx.file, ctx.type);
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
        for (int i = 0; i < t.supers.size(); i++) {
            out.addAll(superType(t, i));
        }
        supersMemo.put(t, out);
        return out;
    }

    /** A written supertype: a qualified one names its outer type first, then the nested type. */
    private List<FType> superType(FType t, int i) {
        String simple = t.supers.get(i);
        String path = t.superPaths.get(i);
        if (simple != null && path != null && path.contains(".")) {
            // regex: splits a written dotted type name
            List<FType> qualified = qualified(path.split("\\."), t.file, t.outer);
            if (!qualified.isEmpty()) {
                return qualified;
            }
        }
        return typeInScope(simple, t.file, t.outer);
    }

    private List<FType> qualified(String[] ids, FFile file, FType from) {
        FType whole = index.type(String.join(".", ids), file);
        if (whole != null) {
            return List.of(whole);
        }
        List<FType> cur = typeInScope(ids[0], file, from);
        for (int k = 1; k < ids.length && !cur.isEmpty(); k++) {
            List<FType> next = new ArrayList<>();
            List<FType> all = index.types(ids[k], file);
            for (FType o : cur) {
                // the type's own, else one it inherits
                ancestry(o).stream()
                        .map(a -> nestedIn(all, a))
                        .filter(hit -> !hit.isEmpty())
                        .findFirst()
                        .ifPresent(next::addAll);
            }
            cur = next;
        }
        return cur.size() == 1 && ids.length > 1 ? cur : List.of();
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
        String bound = boundOf(simple, ctx.method, ctx.type);
        if (bound != null) {
            return resolveName(bound, ctx);
        }
        if (simple.endsWith("[]")) {
            List<T> elem = resolveName(simple.substring(0, simple.length() - 2), ctx);
            return List.of(arrayOf(elem));
        }
        List<FType> decls = named(simple, ctx.file, ctx.type);
        return decls.isEmpty()
                ? List.of(new T(Names.simple(simple), null))
                : decls.stream().map(d -> new T(d.simple, d)).toList();
    }

    /** The types a written name stands for there, dotted or not. */
    List<FType> named(String name, FFile file, FType from) {
        return name.indexOf('.') < 0
                ? typeInScope(name, file, from)
                // regex: splits a written dotted type name
                : qualified(name.split("\\."), file, from);
    }

    private static T arrayOf(List<T> elem) {
        return new T(ARRAY, null, Collections.singletonList(elem.size() == 1 ? elem.get(0) : null));
    }

    private static final String ARRAY = "[]";

    /**
     * The bound written on a type variable in scope (the method's, then the enclosing types'), else
     * null: a bounded type variable is typed as its bound.
     */
    private static String boundOf(String name, FMethod method, FType type) {
        if (method != null && method.typeParams.containsKey(name)) {
            return method.typeParams.get(name);
        }
        for (FType t = type; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                return t.typeParams.get(name);
            }
        }
        return null;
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
        if (e instanceof Applied a) {
            return withArgs(resolveName(a.simple(), ctx), a.args(), ctx.file, ctx.type);
        }
        if (e instanceof LambdaParam p) {
            return lambdaParamType(p);
        }
        if (e instanceof Name n) {
            return nameType(n.id(), n.pos(), ctx);
        }
        if (e instanceof QName q) {
            return qualifiedType(q, ctx);
        }
        if (e instanceof FieldOf f) {
            return fieldOf(typeOf(f.recv(), ctx), f.field());
        }
        if (e instanceof CallOf c) {
            return callResultType(c.site());
        }
        if (e instanceof Element el) {
            return elementOf(typeOf(el.array(), ctx));
        }
        if (e instanceof Array a) {
            return List.of(arrayOf(typeOf(a.elem(), ctx)));
        }
        if (e instanceof Either x) {
            List<T> a = typeOf(x.a(), ctx);
            return a.equals(typeOf(x.b(), ctx)) ? a : List.of();
        }
        return List.of();
    }

    /** What an array or a JDK collection holds. */
    private static List<T> elementOf(List<T> of) {
        if (of.size() != 1 || of.get(0).decl() != null) {
            return List.of();
        }
        T t = of.get(0);
        T held =
                ARRAY.equals(t.simple())
                        ? typeArg(t, 0)
                        : typeArg(t, JdkLambdas.element(t.simple()));
        return held == null ? List.of() : List.of(held);
    }

    /** The types with their written type arguments resolved in the declaring scope. */
    private List<T> withArgs(List<T> types, List<String> args, FFile file, FType from) {
        if (args.isEmpty() || types.isEmpty()) {
            return types;
        }
        List<T> resolved = new ArrayList<>();
        for (String name : args) {
            resolved.add(argument(name, null, file, from));
        }
        return types.stream().map(t -> new T(t.simple(), t.decl(), resolved)).toList();
    }

    /** A type argument as written, its own arguments included; null when it names no one type. */
    private T argument(String written, FMethod method, FFile file, FType from) {
        if (written == null || "?".equals(written)) {
            return null;
        }
        if (written.endsWith("[]")) {
            T elem = argument(written.substring(0, written.length() - 2), method, file, from);
            return new T(ARRAY, null, Collections.singletonList(elem));
        }
        int open = written.indexOf('<');
        T head = onlyType(open < 0 ? written : written.substring(0, open), method, file, from);
        if (head == null || open < 0) {
            return head;
        }
        List<T> inner = new ArrayList<>();
        int depth = 0;
        int start = open + 1;
        for (int i = start; i < written.length(); i++) {
            char c = written.charAt(i);
            if (depth == 0 && (c == ',' || i == written.length() - 1)) {
                inner.add(argument(written.substring(start, i), method, file, from));
                start = i + 1;
            }
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
        }
        return new T(head.simple(), head.decl(), inner);
    }

    /**
     * A lambda parameter's type: from the declared type arguments of the receiver the lambda is
     * passed to (JDK table), else from the functional interface a project method takes there.
     */
    private List<T> lambdaParamType(LambdaParam p) {
        Site call = p.call();
        Set<T> hit = new LinkedHashSet<>();
        for (T r : typeOf(call.recv, call.ctx)) {
            int[] idx =
                    r.decl() == null ? JdkLambdas.argIndexes(r.simple(), call.name) : new int[0];
            if (p.param() < idx.length && idx[p.param()] < r.args().size()) {
                hit.add(r.args().get(idx[p.param()]));
            }
        }
        if (hit.isEmpty()) {
            Set<T> taken = new LinkedHashSet<>();
            for (FMethod m : resolve(call).candidates()) {
                taken.add(takenType(m, p));
            }
            return taken.size() == 1 && !taken.contains(null) ? new ArrayList<>(taken) : List.of();
        }
        if (hit.size() != 1 || hit.contains(null)) {
            return List.of();
        }
        return new ArrayList<>(hit);
    }

    /**
     * The type the method's functional parameter at the lambda's place hands the lambda's
     * parameter: a type argument of a JDK interface, or the parameter of a source interface's one
     * method. Null when neither says.
     */
    private T takenType(FMethod m, LambdaParam p) {
        if (p.arg() >= m.params.size() || m.params.get(p.arg()) == null) {
            return null;
        }
        String written = m.params.get(p.arg());
        List<FType> own = typeInScope(written, m.ctx.file, m.owner);
        if (own.isEmpty()) {
            int[] idx = JdkLambdas.functionalIndexes(written);
            List<String> args = m.paramArgs.get(p.arg());
            if (p.param() >= idx.length || idx[p.param()] >= args.size()) {
                return null;
            }
            return argument(args.get(idx[p.param()]), m, m.ctx.file, m.owner);
        }
        if (own.size() != 1 || !own.get(0).isInterface) {
            return null;
        }
        FType iface = own.get(0);
        List<FMethod> abstracts = iface.methods.stream().filter(x -> !x.isStatic).toList();
        if (abstracts.size() != 1 || p.param() >= abstracts.get(0).params.size()) {
            return null;
        }
        return onlyType(
                abstracts.get(0).params.get(p.param()), abstracts.get(0), iface.file, iface);
    }

    /** The one type a written name stands for there; a type variable stands for none. */
    private T onlyType(String name, FMethod method, FFile file, FType from) {
        if (name == null || boundOf(name, method, from) != null) {
            return null;
        }
        List<FType> d = named(name, file, from);
        if (d.size() == 1) {
            return new T(d.get(0).simple, d.get(0));
        }
        return d.isEmpty() && name.length() > 2 ? new T(Names.simple(name), null) : null;
    }

    private List<T> qualifiedType(QName q, Ctx ctx) {
        List<T> cur = nameType(q.ids().get(0), q.pos(), ctx);
        int i = 1;
        if (cur.isEmpty()) {
            // package-qualified type: longest dotted prefix that is a source type
            for (int k = q.ids().size(); k > 1 && cur.isEmpty(); k--) {
                FType t = index.type(String.join(".", q.ids().subList(0, k)), ctx.file);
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

    private List<T> callResultType(Site site) {
        Map<String, T> out = new LinkedHashMap<>();
        for (FMethod m : resolve(site).candidates()) {
            if (m.ret == null) {
                continue;
            }
            for (T t : returned(m, site)) {
                out.putIfAbsent(t.simple() + "@" + (t.decl() == null ? "" : t.decl().fqn), t);
            }
        }
        if (out.size() == 1) {
            return new ArrayList<>(out.values());
        }
        if (!out.isEmpty()) {
            return List.of();
        }
        List<T> handed = handedBack(site);
        return handed.isEmpty() ? jdkResultType(site) : handed;
    }

    /** What a method gives back there, its own type variables read from the call's arguments. */
    private List<T> returned(FMethod m, Site site) {
        T bound = m.typeParams.containsKey(m.ret) ? variable(m, m.ret, site) : null;
        if (bound != null) {
            return List.of(bound);
        }
        List<T> types = resolveName(m.ret, m.ctx);
        if (m.retArgs.stream().noneMatch(a -> a != null && m.typeParams.containsKey(a))) {
            return withArgs(types, m.retArgs, m.ctx.file, m.ctx.type);
        }
        List<T> args = new ArrayList<>();
        for (String a : m.retArgs) {
            args.add(
                    a != null && m.typeParams.containsKey(a)
                            ? variable(m, a, site)
                            : argument(a, m, m.ctx.file, m.ctx.type));
        }
        return types.stream().map(t -> new T(t.simple(), t.decl(), args)).toList();
    }

    /**
     * What a method's type variable stands for in one call: the type of the argument declared as
     * it, the type argument at its place, or what a lambda passed there gives back. Null when no
     * argument tells.
     */
    private T variable(FMethod m, String name, Site site) {
        for (int i = 0; i < Math.min(m.params.size(), site.args.size()); i++) {
            String written = m.params.get(i);
            List<String> args = m.paramArgs.get(i);
            int at = args.indexOf(name);
            TExpr arg = site.args.get(i);
            List<T> types = List.of();
            if (name.equals(written)) {
                types = typeOf(arg, site.ctx);
            } else if (at >= 0 && arg instanceof Function f) {
                types = givesBack(written, at, m) ? typeOf(f.result(), site.ctx) : types;
            } else if (at >= 0) {
                List<T> held = typeOf(arg, site.ctx);
                T part =
                        held.size() == 1 && held.get(0).args().size() == args.size()
                                ? typeArg(held.get(0), at)
                                : null;
                types = part == null ? types : List.of(part);
            }
            if (types.size() == 1 && !allTypeVariables(types, site.ctx.file)) {
                return types.get(0);
            }
        }
        return null;
    }

    /** Whether the one method of a functional interface gives back its type argument {@code at}. */
    private boolean givesBack(String written, int at, FMethod m) {
        List<FType> own = typeInScope(written, m.ctx.file, m.owner);
        if (own.isEmpty()) {
            return JdkLambdas.givenBack(written) == at;
        }
        if (own.size() != 1 || !own.get(0).isInterface) {
            return false;
        }
        List<FMethod> abstracts = own.get(0).methods.stream().filter(x -> !x.isStatic).toList();
        return abstracts.size() == 1
                && new ArrayList<>(own.get(0).typeParams.keySet()).indexOf(abstracts.get(0).ret)
                        == at;
    }

    private static final Set<String> STUBBERS =
            Set.of("doReturn", "doThrow", "doNothing", "doAnswer", "doCallRealMethod");

    /**
     * A library call that gives back what it was given: Mockito's {@code verify(x)}, {@code
     * doX().when(x)} and {@code spy(x)}, and {@code mock(C.class)} or {@code getBean(C.class)}. A
     * captor made for a class holds it.
     */
    private List<T> handedBack(Site site) {
        if (site.args.isEmpty()) {
            return List.of();
        }
        boolean echo =
                switch (site.name) {
                    case "verify" -> mockito(site) || receiverIs(site, "InOrder");
                    case "when" -> stubbed(site.recv);
                    case "spy", "mock", "getBean" -> true;
                    case "forClass" -> site.recv instanceof Name n && CAPTOR.equals(n.id());
                    default -> false;
                };
        if (!echo) {
            return List.of();
        }
        List<T> arg = typeOf(site.args.get(0), site.ctx);
        if (arg.size() == 1 && arg.get(0).decl() == null && "Class".equals(arg.get(0).simple())) {
            T named = arg.get(0).args().isEmpty() ? null : arg.get(0).args().get(0);
            if ("forClass".equals(site.name)) {
                return List.of(new T(CAPTOR, null, arg.get(0).args()));
            }
            return named == null ? List.of() : List.of(named);
        }
        boolean instance = "verify".equals(site.name) || "when".equals(site.name);
        return instance || "spy".equals(site.name) ? arg : List.of();
    }

    private static final String CAPTOR = "ArgumentCaptor";

    private static boolean mockito(Site s) {
        if (s.recv instanceof Name n) {
            return "Mockito".equals(n.id()) || "BDDMockito".equals(n.id());
        }
        String owner = s.ctx.file.staticMembers.get(s.name);
        return s.recv instanceof Implicit
                && (owner != null
                        ? owner.endsWith("Mockito")
                        : s.ctx.file.staticOwners.contains("Mockito"));
    }

    private boolean receiverIs(Site s, String simple) {
        return typeOf(s.recv, s.ctx).stream().anyMatch(t -> simple.equals(t.simple()));
    }

    private static boolean stubbed(TExpr recv) {
        return recv instanceof CallOf c
                && (STUBBERS.contains(c.site().name) || stubbed(c.site().recv));
    }

    /** The result type of a JDK generic method, from its receiver's or call's type arguments. */
    private List<T> jdkResultType(Site site) {
        List<T> recv = typeOf(site.recv, site.ctx);
        if (recv.size() != 1 || recv.get(0).decl() != null) {
            return List.of();
        }
        T r = recv.get(0);
        boolean typed = !r.args().isEmpty();
        List<T> made = typed ? lambdaResult(r, site) : List.of();
        if (!made.isEmpty()) {
            return made;
        }
        JdkLambdas.Result ret =
                typed
                        ? JdkLambdas.result(r.simple(), site.name)
                        : JdkLambdas.staticResult(r.simple(), site.name);
        if (ret == null) {
            return List.of();
        }
        List<T> parts = new ArrayList<>();
        for (int i : ret.from()) {
            T part = typed ? typeArg(r, i) : valueType(site, i);
            if (part == null) {
                // the factory's own type is known, whatever it holds
                return ret.wrap() == null ? List.of() : List.of(new T(ret.wrap(), null));
            }
            parts.add(part);
        }
        if (ret.wrap() == null) {
            return parts.size() == 1 ? List.of(parts.get(0)) : List.of();
        }
        return List.of(new T(ret.wrap(), null, parts));
    }

    /** A stream or an optional of what a lambda gives back, and the entries of a map. */
    private List<T> lambdaResult(T r, Site site) {
        if ("entrySet".equals(site.name) && JdkLambdas.result(r.simple(), "values") != null) {
            return List.of(new T("Set", null, List.of(new T("Entry", null, r.args()))));
        }
        boolean holder = "Stream".equals(r.simple()) || "Optional".equals(r.simple());
        boolean flat = "flatMap".equals(site.name);
        if (!holder
                || !(flat || "map".equals(site.name))
                || site.args.isEmpty()
                || !(site.args.get(0) instanceof Function f)) {
            return List.of();
        }
        List<T> back = typeOf(f.result(), site.ctx);
        if (back.size() != 1) {
            return List.of(new T(r.simple(), null));
        }
        return List.of(flat ? back.get(0) : new T(r.simple(), null, List.of(back.get(0))));
    }

    private static T typeArg(T r, int i) {
        return i >= 0 && i < r.args().size() ? r.args().get(i) : null;
    }

    private T valueType(Site site, int i) {
        if (i >= site.args.size()) {
            return null;
        }
        List<T> a = typeOf(site.args.get(i), site.ctx);
        return a.size() == 1 ? a.get(0) : null;
    }

    private List<T> fieldOf(List<T> owners, String field) {
        List<T> out = new ArrayList<>();
        for (T o : owners) {
            if (o.decl() == null) {
                continue;
            }
            Optional<List<T>> f = fieldTypeIn(o.decl(), field);
            if (f.isPresent()) {
                out.addAll(f.orElseThrow());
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
            if (a.member(field) != null) {
                String ty = a.member(field).type();
                if (ty == null) {
                    return Optional.of(enumConstantType(a));
                }
                List<T> held = resolveName(ty, new Ctx(a.file, a, null));
                return Optional.of(withArgs(held, a.member(field).args(), a.file, a));
            }
        }
        return Optional.empty();
    }

    /** An enum constant (its member type is null) is of its enum's type. */
    private static List<T> enumConstantType(FType owner) {
        return owner.isEnum ? List.of(new T(owner.simple, owner)) : List.of();
    }

    private List<T> nameType(String id, int pos, Ctx ctx) {
        TExpr local = ctx.localAt(id, pos);
        if (local != null) {
            // a local is typed from its written type or, for `var`, from what its initializer is
            return local instanceof Unknown ? List.of() : typeOf(local, ctx);
        }
        for (FType t = ctx.type; t != null; t = t.outer) {
            Optional<List<T>> f = fieldTypeIn(t, id);
            if (f.isPresent()) {
                return f.orElseThrow();
            }
        }
        for (FType o : staticOwnersOf(id, ctx)) {
            Optional<List<T>> f = fieldTypeIn(o, id);
            if (f.isPresent()) {
                return f.orElseThrow();
            }
        }
        if (!id.isEmpty() && Character.isUpperCase(id.charAt(0))) {
            return resolveName(id, ctx);
        }
        return List.of();
    }

    /**
     * The types a static import brings the name from: the single import, else every on-demand one.
     */
    private List<FType> staticOwnersOf(String id, Ctx ctx) {
        String owner = ctx.file.staticMembers.get(id);
        List<String> owners =
                owner != null ? List.of(owner) : new ArrayList<>(ctx.file.staticOwners);
        List<FType> out = new ArrayList<>();
        owners.forEach(o -> out.addAll(typeInScopeStatic(o, ctx)));
        return out;
    }

    /** The types whose declared member a written name is, nearest declaration; none = silence. */
    public List<FType> memberOwners(MemberUse u) {
        List<FType> hit = ownerMemo.get(u);
        if (hit == null) {
            hit = new ArrayList<>();
            if (u.owner() == null) {
                bareOwners(u, hit);
            } else {
                for (T t : typeOf(u.owner(), u.ctx())) {
                    declarer(t.decl(), u.name(), hit);
                }
            }
            ownerMemo.put(u, hit);
        }
        return hit;
    }

    private void bareOwners(MemberUse u, List<FType> out) {
        for (FType t = u.ctx().type; t != null && out.isEmpty(); t = t.outer) {
            declarer(t, u.name(), out);
        }
        for (FType o : out.isEmpty() ? staticOwnersOf(u.name(), u.ctx()) : List.<FType>of()) {
            declarer(o, u.name(), out);
        }
    }

    private void declarer(FType t, String name, List<FType> out) {
        if (t == null) {
            return;
        }
        for (FType a : ancestry(t)) {
            if (a.member(name) != null) {
                if (!out.contains(a)) {
                    out.add(a);
                }
                return;
            }
        }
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
            r = guessedAccessor(s, compute(s));
        } finally {
            active.remove(s);
        }
        memo.put(s, r);
        return r;
    }

    /**
     * isGuessedRecordAccessor: a by-name or nearest-owner guess that lands on an implicit record
     * accessor counts only inside that record.
     */
    private static Res guessedAccessor(Site s, Res r) {
        if (r.candidates().size() != 1 || !(r.how().isEmpty() || "exact-match".equals(r.how()))) {
            return r;
        }
        FMethod m = r.candidates().get(0);
        if (!m.recordAccessor) {
            return r;
        }
        FType rec = m.owner;
        boolean inside =
                rec.file == s.ctx.file && rec.firstLine <= s.line && rec.lastLine >= s.line;
        return inside ? r : new Res(List.of(), GUESS);
    }

    private Res compute(Site s) {
        Ctx ctx = s.ctx;
        if (s.recv instanceof Implicit) {
            return computeImplicit(s);
        }
        List<T> types = typeOf(s.recv, ctx);
        if (types.isEmpty()) {
            // a lambda parameter typed by a library type argument: no by-name guess
            return (s.recv instanceof Name n && untypedLocal(n, ctx)) || fromLibrary(s.recv, ctx, 0)
                    ? new Res(List.of(), GUESS)
                    : byNameOnly(s, recvText(s.recv));
        }
        return computeTyped(s, types);
    }

    /**
     * A value a chain of calls without arguments takes out of a library type that holds no source
     * type ({@code ex.getBindingResult().getFieldErrors().stream()}): it is no source type either.
     */
    private boolean fromLibrary(TExpr e, Ctx ctx, int depth) {
        if (depth > 12) {
            return false;
        }
        if (e instanceof CallOf c) {
            Site s = c.site();
            return s.argc == 0 && !s.methodRef && libraryValue(s.recv, s.ctx, depth + 1);
        }
        return e instanceof Name n
                && ctx.localAt(n.id(), n.pos()) instanceof LambdaParam p
                && JdkLambdas.handsElements(p.call().name)
                && p.call().argc == 1
                && libraryValue(p.call().recv, p.call().ctx, depth + 1);
    }

    private boolean libraryValue(TExpr e, Ctx ctx, int depth) {
        if (e instanceof Implicit
                || e instanceof This
                || e instanceof Super
                || e instanceof Unknown) {
            return false;
        }
        List<T> types = typeOf(e, ctx);
        return types.isEmpty()
                ? fromLibrary(e, ctx, depth)
                : types.stream()
                        .allMatch(t ->
                                t.decl() == null
                                        && t.args().isEmpty()
                                        && t.simple() != null
                                        && t.simple().length() > 2
                                        && !JdkLambdas.holds(t.simple()));
    }

    /**
     * A lambda parameter whose type the called source method writes as a library type argument
     * ({@code Consumer<Map.Entry<K, V>>}): it names no source type, so no by-name guess.
     */
    private boolean untypedLocal(Name n, Ctx ctx) {
        if (!(ctx.localAt(n.id(), n.pos()) instanceof LambdaParam p)) {
            return false;
        }
        List<FMethod> called = resolve(p.call()).candidates();
        if (called.size() != 1 || p.arg() >= called.get(0).paramArgs.size()) {
            return false;
        }
        List<String> args = called.get(0).paramArgs.get(p.arg());
        String arg = p.param() < args.size() ? args.get(p.param()) : null;
        return arg != null
                && !allTypeVariables(List.of(new T(arg, null)), ctx.file)
                && typeInScope(arg, ctx.file, ctx.type).isEmpty();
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
        // a single-member static import names the method: a library supertype guess does not
        // override it
        boolean single = s.ctx.file.staticMembers.containsKey(s.name);
        if (library && !single) {
            return new Res(List.of(), "library");
        }
        FMethod imported = staticImportTarget(s);
        if (library && imported == null) {
            return new Res(List.of(), "library");
        }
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
        // a source type without the method says so (an enum's name()): another type's is no answer;
        // a type variable (E, T2, ID) is no known type: the by-name strategies decide
        return allTypeVariables(types, s.ctx.file)
                ? byNameOnly(s, recvText(s.recv))
                : new Res(List.of(), "outside sources");
    }

    /** javaTypeRef: a source type out of scope (e.g. nested) still names the type. */
    private FMethod onReceiverType(T t, Site s) {
        if (t.decl() != null) {
            return onType(t.decl(), s, 0);
        }
        if (index.types(t.simple()).size() == 1 && !s.ctx.file.single.containsKey(t.simple())) {
            return onName(t.simple(), s, 0, new HashSet<>());
        }
        return null;
    }

    private static boolean allTypeVariables(List<T> types, FFile file) {
        // regex: matches a Java type-variable name read from the index, not code text.
        return types.stream()
                .allMatch(t ->
                        t.decl() == null
                                && t.simple() != null
                                // an imported one is a class: URI
                                && !file.single.containsKey(t.simple())
                                && t.simple().matches("[A-Z][A-Z0-9]{0,2}"));
    }

    private static Res one(FMethod m, String how) {
        return new Res(List.of(m), how);
    }

    /**
     * The site calls through a field wired to a bean by name, and every class that writes that bean
     * name is unrelated to the target's owner: the call cannot reach the target.
     */
    public boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || s.ctx.hasLocal(n.id())) {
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
            if (a.member(field) != null) {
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
        FMethod best = nearest(t.methods, s);
        if ("<init>".equals(s.name)) {
            return best;
        }
        if (best == null) {
            best = inherited(t, s);
        }
        return best != null ? best : onName(t.simple, s, depth, new HashSet<>());
    }

    /**
     * The method of the site's name among these: a fitting arity first; among several, the one the
     * known argument types fit when exactly one does, else the first.
     */
    private FMethod nearest(List<FMethod> methods, Site s) {
        FMethod first = null;
        List<FMethod> fitting = new ArrayList<>();
        for (FMethod m : methods) {
            if (!m.name.equals(s.name)) {
                continue;
            }
            if (first == null) {
                first = m;
            }
            if (m.arityFits(s.argc)) {
                fitting.add(m);
            }
        }
        if (fitting.isEmpty()) {
            return first;
        }
        if (fitting.size() > 1 && !s.methodRef && !s.args.isEmpty()) {
            List<List<String>> names = argNames(s);
            List<FMethod> kept = fitting.stream().filter(m -> fits(m, names)).toList();
            if (kept.size() == 1) {
                return kept.get(0);
            }
        }
        return fitting.get(0);
    }

    /** The nearest resolved ancestor's method of that name: exact where the supertypes resolve. */
    private FMethod inherited(FType t, Site s) {
        List<FType> up = ancestry(t);
        for (FType a : up.subList(Math.min(1, up.size()), up.size())) {
            FMethod best = nearest(a.methods, s);
            if (best != null) {
                return best;
            }
        }
        return null;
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
        List<FType> out = new ArrayList<>(index.types(simple, ctx.file));
        return out.size() <= 1 ? out : typeInScope(simple, ctx.file, ctx.type);
    }

    private static final Set<String> JAVA_STD_METHODS =
            Names.words(
                    "equals hashCode toString getClass compareTo get put add remove contains"
                        + " containsKey containsValue size isEmpty clear iterator hasNext next"
                        + " stream forEach keySet values entrySet addAll removeAll putAll"
                        + " putIfAbsent getOrDefault computeIfAbsent indexOf toArray subList length"
                        + " charAt substring trim split startsWith endsWith equalsIgnoreCase"
                        + " toLowerCase toUpperCase replace format valueOf map filter orElse"
                        + " orElseGet orElseThrow ifPresent isPresent collect findFirst anyMatch"
                        + " allMatch postDelayed removeCallbacks obtainMessage getResources"
                        + " getSystemService findViewById setVisibility startActivity");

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
     * Receiver not typed: a class named like the receiver, else the one reachable method of that
     * name.
     */
    private Res byNameOnly(Site s, String recv) {
        FMethod viaType = recvNamedType(s, recv);
        if (viaType != null) {
            return one(viaType, GUESS);
        }
        Res none = new Res(List.of(), GUESS);
        List<FMethod> all = index.methodsByName.getOrDefault(s.name, List.of());
        if (recv == null) {
            return none;
        }
        if (!testFile(s.ctx.file)) {
            all = all.stream().filter(m -> !testFile(m.owner.file)).toList();
        }
        if (all.size() != 1) {
            return none;
        }
        FMethod only = all.get(0);
        boolean std = JAVA_STD_METHODS.contains(s.name) && !"this".equals(recv);
        boolean hidden = anon(only.owner) && only.owner.file != s.ctx.file;
        boolean unrelated = std && !namesOwner(link(recv), only);
        boolean fits = only.arityFits(s.argc);
        return hidden || unrelated || !fits || only == s.ctx.method ? none : one(only, GUESS);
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
        List<FType> named = index.types(cap);
        // several types of that name: the receiver's name does not tell which
        for (FType t : named.size() == 1 ? named : List.<FType>of()) {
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
                && (!"<init>".equals(c.name) || c.owner == target.owner)
                && c.name.equals(target.name)
                && c.params.size() == target.params.size()
                && !c.params.equals(target.params)
                && !c.isStatic
                && !target.isStatic
                && (isSubtype(c.owner, target.owner) || isSubtype(target.owner, c.owner));
    }

    /**
     * Which overload a site binds to, by the argument types known by name: one fitting overload is
     * decided, anything else gets no tag. Null tag: the target has no overloads at this arity.
     */
    public Bound bindOverload(Site s, FMethod target, List<FMethod> targets) {
        List<FMethod> siblings = methodsIn(target.owner, target.name, s.argc);
        // overloads the receiver's own ancestry adds are rivals of the target too
        for (FType r : receiverTypes(s)) {
            for (FMethod m : methodsIn(r, target.name, s.argc)) {
                if (siblings.stream().noneMatch(x -> x.params.equals(m.params))) {
                    siblings.add(m);
                }
            }
        }
        if (siblings.size() < 2) {
            return new Bound(true, null);
        }
        if (s.args.isEmpty() || (s.methodRef && !target.isStatic && namesType(s))) {
            return new Bound(true, null);
        }
        List<List<String>> names = argNames(s);
        boolean reference = s.methodRef;
        if (reference && names.get(0).isEmpty()) {
            return new Bound(true, null);
        }
        List<FMethod> kept =
                siblings.stream()
                        .filter(m -> !reference || m.params.size() == names.size())
                        .filter(m -> fits(m, names))
                        .toList();
        // a method that calls its own name with several overloads calls a sibling, not itself
        boolean self = s.ctx.method == target;
        boolean fitting = kept.stream().anyMatch(m -> m.params.equals(target.params));
        if (kept.size() != 1) {
            // several fit: the target stays only when it is one of them
            // the types do not pick one: only a question about all of them is answered
            boolean all =
                    kept.stream()
                            .allMatch(
                                    m -> targets.stream().anyMatch(t -> t.params.equals(m.params)));
            return new Bound(!self && (kept.isEmpty() || (fitting && all)), null);
        }
        boolean same = kept.get(0).params.equals(target.params);
        return new Bound(same, "overload " + kept.get(0).display());
    }

    /** Whether a reference is written on a type, as {@code Type::method}. */
    private boolean namesType(Site s) {
        return s.recv instanceof Named
                || (s.recv instanceof Name n
                        && s.ctx.localAt(n.id(), n.pos()) == null
                        && fieldOwner(n.id(), s.ctx) == null
                        && !typeInScope(n.id(), s.ctx.file, s.ctx.type).isEmpty());
    }

    private List<List<String>> argNames(Site s) {
        List<List<String>> argNames = new ArrayList<>();
        for (TExpr a : s.args) {
            Set<String> names = new LinkedHashSet<>();
            for (T t : typeOf(a, s.ctx)) {
                // a type variable says nothing about the argument
                if (allTypeVariables(List.of(t), s.ctx.file)) {
                    continue;
                }
                names.add(t.simple());
                if (t.decl() == null) {
                    names.addAll(JdkLambdas.namedSupertypes(t.simple()));
                } else {
                    ancestry(t.decl()).forEach(x -> names.add(x.simple));
                }
            }
            argNames.add(new ArrayList<>(names));
        }
        return argNames;
    }

    /**
     * False when the site's candidate is an inherited declaration above the target and the known
     * receiver types are unknown or unrelated to the target's owner: dispatch cannot be shown.
     */
    public boolean dispatchesTo(Site s, FMethod c, FMethod target) {
        if (c == target || c.owner == target.owner) {
            return true;
        }
        // the receiver's own declaration is the one credited, not the ancestor it overrides
        if (isSubtype(c.owner, target.owner) && receiverTypes(s).contains(c.owner)) {
            return false;
        }
        if (!isSubtype(target.owner, c.owner)) {
            return true;
        }
        // super.m() is bound statically: it never dispatches to an override below
        if (s.recv instanceof Super) {
            return false;
        }
        List<FType> recv = receiverTypes(s);
        // a type variable names no source type: its bound already led to the candidate
        if (recv.isEmpty()) {
            return !typeOf(s.recv, s.ctx).isEmpty();
        }
        return recv.stream().anyMatch(r -> isSubtype(target.owner, r));
    }

    /** Equal parameter types; a type variable on either side matches any type. */
    private static boolean paramsMatch(FMethod a, FMethod b) {
        for (int i = 0; i < a.params.size(); i++) {
            String x = a.params.get(i);
            String y = b.params.get(i);
            if (!Objects.equals(x, y) && !a.declaresTypeVar(x) && !b.declaresTypeVar(y)) {
                return false;
            }
        }
        return true;
    }

    /** A candidate reaches a target: same method, or an override either way (dispatch). */
    public boolean reaches(FMethod c, FMethod target) {
        if (c == target) {
            return true;
        }
        if (!c.name.equals(target.name)
                || "<init>".equals(c.name)
                || c.params.size() != target.params.size()
                || c.isStatic
                || target.isStatic) {
            return false;
        }
        if (!paramsMatch(c, target)) {
            return false;
        }
        return isSubtype(c.owner, target.owner) || isSubtype(target.owner, c.owner);
    }
}
