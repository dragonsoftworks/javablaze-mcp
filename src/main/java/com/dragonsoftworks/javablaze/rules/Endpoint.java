package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Rule;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MarkerAnnotation;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.lookup.ExtraCompilerModifiers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** The one interpreter of the endpoint, endpoint-base and endpoint-path means. */
public final class Endpoint {
    /** The interpreter over every table. */
    public static final Endpoint ALL = new Endpoint(Rules.all(), SpringWeb.TABLE::contains);

    /** What one file gives the interpreter: imports, constants, text, path and line mapping. */
    public record Source(
            FFile file,
            UnaryOperator<String> consts,
            char[] src,
            String path,
            IntUnaryOperator line,
            Function<String, Meta> meta) {

        public Source(
                FFile file,
                UnaryOperator<String> consts,
                char[] src,
                String path,
                IntUnaryOperator line) {
            this(file, consts, src, path, line, name -> null);
        }
    }

    /** A type's own path prefix and where its annotation stands in the file. */
    public record Prefix(int at, List<String> paths) {}

    /** A route annotation read off a supertype method, applied to the method overriding it. */
    public record Inherited(String signature, String verb, List<String> paths) {}

    /** What a project annotation declaration contributes when another file uses it. */
    public record Meta(List<String> bases, List<RouteMeta> routes) {}

    /** One route a meta-annotation declares: verb, fixed paths and aliased path attributes. */
    public record RouteMeta(
            String verb, List<String> paths, List<String> pathAttrs, List<String> unlessOwnerHas) {}

    private final Map<String, List<Rule>> bySimple = new HashMap<>();

    /** The rules whose class prefix keeps the reference tool's reading limits (see prefix). */
    private final Predicate<Rule> referenceLimits;

    Endpoint(List<Rule> table, Predicate<Rule> referenceLimits) {
        this.referenceLimits = referenceLimits;
        for (Rule r : table) {
            for (String fqn : r.fqns()) {
                bySimple.computeIfAbsent(Names.simple(fqn), k -> new ArrayList<>()).add(r);
            }
        }
    }

    /** The rule of the given means an annotation matches by name, imports and package, or null. */
    private Rule rule(Annotation a, FFile file, String means) {
        String simple = Names.typeName(a.type);
        for (Rule r : bySimple.getOrDefault(simple, List.of())) {
            if (r.means().equals(means) && named(a, r.fqns(), file)) {
                return r;
            }
        }
        return null;
    }

    /** Whether the annotation is one of the FQNs: written in full, imported, or on demand. */
    static boolean named(Annotation a, List<String> fqns, FFile file) {
        char[][] written = a.type.getTypeName();
        StringBuilder b = new StringBuilder();
        for (char[] t : written) {
            b.append(b.length() == 0 ? "" : ".").append(t);
        }
        if (written.length > 1) {
            return fqns.contains(b.toString());
        }
        String imported = file.single.get(b.toString());
        if (imported != null) {
            return fqns.contains(imported);
        }
        for (String fqn : fqns) {
            int dot = fqn.lastIndexOf('.');
            if (fqn.substring(dot + 1).equals(b.toString())
                    && file.demand.contains(fqn.substring(0, dot))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a method of the type carries an endpoint annotation. */
    public boolean mapped(TypeDeclaration td, FFile file) {
        return td.methods != null
                && Arrays.stream(td.methods)
                        .filter(md -> md.annotations != null)
                        .flatMap(md -> Arrays.stream(md.annotations))
                        .anyMatch(a -> rule(a, file, Rule.ENDPOINT) != null);
    }

    /**
     * The class-level path of a type. A Spring prefix is read only from a plain class or an
     * interface (parity with the reference tool); JAX-RS has no such limit.
     */
    public Optional<Prefix> prefix(TypeDeclaration td, Source s) {
        return Optional.ofNullable(prefixOf(td, s, false));
    }

    private Prefix prefixOf(TypeDeclaration td, Source s, boolean annotation) {
        List<String> combined = null;
        int at = 0;
        for (int i = 0; td.annotations != null && i < td.annotations.length; i++) {
            Annotation a = td.annotations[i];
            List<String> paths = basePaths(a, td, s, annotation);
            if (paths.isEmpty()) {
                continue;
            }
            if (combined == null) {
                combined = paths;
                at = a.sourceStart;
            } else {
                combined = joinPaths(combined, paths);
            }
        }
        return combined == null ? null : new Prefix(at, combined);
    }

    private List<String> basePaths(Annotation a, TypeDeclaration td, Source s, boolean annotation) {
        Rule rule = rule(a, s.file(), Rule.ENDPOINT_BASE);
        if (rule != null) {
            boolean limited =
                    !annotation
                            && referenceLimits.test(rule)
                            && !classLike(td)
                            && TypeDeclaration.kind(td.modifiers) != TypeDeclaration.INTERFACE_DECL;
            return a instanceof MarkerAnnotation || limited
                    ? List.of()
                    : paths(a, rule.pathArgs(), s);
        }
        Meta meta = metaFor(a, s);
        return meta == null ? List.of() : meta.bases();
    }

    private static List<String> joinPaths(List<String> first, List<String> second) {
        Set<String> out = new LinkedHashSet<>();
        for (String a : first) {
            for (String b : second) {
                out.add(joinPath(a, b));
            }
        }
        return new ArrayList<>(out);
    }

    /** What a project annotation declaration means when another file uses it; null when none. */
    public Meta meta(TypeDeclaration td, Source s) {
        if (TypeDeclaration.kind(td.modifiers) != TypeDeclaration.ANNOTATION_TYPE_DECL) {
            return null;
        }
        Prefix prefix = prefixOf(td, s, true);
        List<String> bases = prefix == null ? List.of() : prefix.paths();
        List<RouteMeta> routes = metaRoutes(td, s, MetaAliases.paths(td, s));
        if (bases.isEmpty() && routes.isEmpty()) {
            return null;
        }
        return new Meta(List.copyOf(bases), List.copyOf(routes));
    }

    private List<RouteMeta> metaRoutes(TypeDeclaration td, Source s, List<String> attrs) {
        List<RouteMeta> routes = new ArrayList<>();
        if (td.annotations == null) {
            return routes;
        }
        for (Annotation a : td.annotations) {
            Rule rule = rule(a, s.file(), Rule.ENDPOINT);
            if (rule == null) {
                continue;
            }
            List<String> fixed =
                    rule.pathArgs() == null ? List.of("") : paths(a, rule.pathArgs(), s);
            for (String verb : verbs(a, rule)) {
                routes.add(new RouteMeta(verb, fixed, attrs, rule.unlessOwnerHas()));
            }
        }
        return routes;
    }

    private Meta metaFor(Annotation a, Source s) {
        String written = Names.typePath(a.type);
        return written == null || s.meta() == null ? null : s.meta().apply(written);
    }

    /**
     * The route annotations of a type's methods that are flagged inherited, keyed by signature.
     * Read for every declared method, with or without a body.
     */
    public List<Inherited> inheritedMethods(TypeDeclaration td, Source s) {
        if (td.methods == null) {
            return List.of();
        }
        List<Inherited> out = new ArrayList<>();
        for (AbstractMethodDeclaration md : td.methods) {
            if (md.annotations == null || md instanceof ConstructorDeclaration || md.isClinit()) {
                continue;
            }
            inheritedOf(md, td, s, out);
        }
        return out;
    }

    private void inheritedOf(
            AbstractMethodDeclaration md, TypeDeclaration owner, Source s, List<Inherited> out) {
        for (Annotation a : md.annotations) {
            Rule r = rule(a, s.file(), Rule.ENDPOINT);
            if (r == null || !r.inherited() || clientOwner(r, owner.annotations, s.file())) {
                continue;
            }
            List<String> subs =
                    r.pathArgs() != null ? paths(a, r.pathArgs(), s) : subPaths(md.annotations, s);
            for (String verb : verbs(a, r)) {
                out.add(new Inherited(signature(md, typeVars(owner)), verb, subs));
            }
        }
    }

    /**
     * The routes of a type's methods under the given prefixes, with routes inherited by signature
     * from its supertypes.
     */
    public void routes(
            TypeDeclaration td,
            String owner,
            List<String> prefixes,
            Source s,
            Set<String> seen,
            List<Route> out) {
        routes(td, owner, prefixes, Map.of(), s, seen, out);
    }

    /** The routes of a type's methods under the given prefixes and inherited method routes. */
    public void routes(
            TypeDeclaration td,
            String owner,
            List<String> prefixes,
            Map<String, List<Inherited>> inherited,
            Source s,
            Set<String> seen,
            List<Route> out) {
        if (td.methods == null) {
            return;
        }
        Set<String> typeVars = typeVars(td);
        for (AbstractMethodDeclaration md : td.methods) {
            if (md instanceof ConstructorDeclaration || md.isClinit()) {
                continue;
            }
            method(
                    md,
                    new Declaring(td.annotations, owner, prefixes, inherited, typeVars),
                    s,
                    seen,
                    out);
        }
    }

    /** What a method takes from the type that declares it. */
    private record Declaring(
            Annotation[] anns,
            String owner,
            List<String> prefixes,
            Map<String, List<Inherited>> inherited,
            Set<String> typeVars) {}

    private void method(
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen,
            List<Route> out) {
        List<Route> found = new ArrayList<>();
        Annotation[] anns = md.annotations == null ? new Annotation[0] : md.annotations;
        boolean mapped = false;
        for (Annotation a : anns) {
            Rule r = rule(a, s.file(), Rule.ENDPOINT);
            if (r != null) {
                mapped = true;
                addVerbRoutes(a, r, md, type, s, seen, found);
            } else if (rule(a, s.file(), Rule.ENDPOINT_PATH) != null) {
                mapped = true;
            } else if (addMetaRoutes(a, md, type, s, seen, found)) {
                mapped = true;
            }
        }
        if (!mapped && hasBody(md)) {
            inheritedRoutes(md, type, s, seen, found);
        }
        out.addAll(found);
    }

    private void addVerbRoutes(
            Annotation a,
            Rule r,
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen,
            List<Route> found) {
        if (clientOwner(r, type.anns(), s.file())) {
            return;
        }
        for (String v : verbs(a, r)) {
            found.addAll(verbRoutes(a, r, v, md, type, s, seen));
        }
    }

    private boolean addMetaRoutes(
            Annotation a,
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen,
            List<Route> found) {
        Meta meta = metaFor(a, s);
        if (meta == null) {
            return false;
        }
        for (RouteMeta route : meta.routes()) {
            if (clientOwner(route.unlessOwnerHas(), type.anns(), s.file())) {
                continue;
            }
            List<String> subs =
                    hasAny(a, route.pathAttrs()) ? paths(a, route.pathAttrs(), s) : route.paths();
            found.addAll(routesAt(a, route.verb(), subs, md, type, s, seen));
        }
        return true;
    }

    private static void inheritedRoutes(
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen,
            List<Route> out) {
        List<Inherited> mappings =
                matchingInherited(type.inherited(), signature(md, type.typeVars()));
        if (!mappings.isEmpty()) {
            addInherited(mappings, md, type.owner(), type.prefixes(), s, seen, out);
        }
    }

    private static List<Inherited> matchingInherited(
            Map<String, List<Inherited>> inherited, String written) {
        List<Inherited> out = new ArrayList<>();
        for (List<Inherited> list : inherited.values()) {
            for (Inherited m : list) {
                if (matchesSignature(m.signature(), written)) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    private static void addInherited(
            List<Inherited> mappings,
            AbstractMethodDeclaration md,
            String owner,
            List<String> prefixes,
            Source s,
            Set<String> seen,
            List<Route> out) {
        int l = s.line().applyAsInt(md.sourceStart);
        for (Inherited m : mappings) {
            for (String prefix : prefixes) {
                for (String sub : m.paths()) {
                    String full = joinPath(prefix, sub);
                    if (seen.add(l + ":" + m.verb() + ":" + full)) {
                        out.add(
                                new Route(
                                        m.verb(),
                                        full,
                                        s.path(),
                                        l,
                                        new String(md.selector),
                                        owner));
                    }
                }
            }
        }
    }

    private static boolean hasBody(AbstractMethodDeclaration md) {
        return md instanceof MethodDeclaration
                && (md.modifiers & ExtraCompilerModifiers.AccSemicolonBody) == 0;
    }

    private static Set<String> typeVars(TypeDeclaration td) {
        Set<String> out = new HashSet<>();
        for (TypeDeclaration t = td; t != null; t = t.enclosingType) {
            out.addAll(Names.typeParams(t.typeParameters).keySet());
        }
        return out;
    }

    private static String signature(AbstractMethodDeclaration md, Set<String> ownerVars) {
        Set<String> methodVars = Names.typeParams(md.typeParameters()).keySet();
        StringBuilder b = new StringBuilder(new String(md.selector)).append('(');
        if (md.arguments != null) {
            for (int i = 0; i < md.arguments.length; i++) {
                Argument arg = md.arguments[i];
                if (i > 0) {
                    b.append(',');
                }
                String name = Names.typeName(arg.type);
                boolean variable =
                        name != null && (ownerVars.contains(name) || methodVars.contains(name));
                b.append(variable ? "*" : Names.dimensionedName(arg.type, arg.isVarArgs()));
            }
        }
        return b.append(')').toString();
    }

    private static boolean matchesSignature(String stored, String written) {
        int s = stored.indexOf('(');
        int w = written.indexOf('(');
        if (s < 0 || w < 0 || !stored.substring(0, s).equals(written.substring(0, w))) {
            return false;
        }
        String[] one = stored.substring(s + 1, stored.length() - 1).split(",");
        String[] two = written.substring(w + 1, written.length() - 1).split(",");
        if (one.length != two.length) {
            return false;
        }
        if (one.length == 1 && one[0].isEmpty() && two[0].isEmpty()) {
            return true;
        }
        for (int i = 0; i < one.length; i++) {
            if (!one[i].equals(two[i]) && !"*".equals(one[i]) && !"*".equals(two[i])) {
                return false;
            }
        }
        return true;
    }

    private List<Route> verbRoutes(
            Annotation a,
            Rule r,
            String verb,
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen) {
        List<String> subs =
                r.pathArgs() != null ? paths(a, r.pathArgs(), s) : subPaths(md.annotations, s);
        return routesAt(a, verb, subs, md, type, s, seen);
    }

    private List<Route> routesAt(
            Annotation a,
            String verb,
            List<String> subs,
            AbstractMethodDeclaration md,
            Declaring type,
            Source s,
            Set<String> seen) {
        int l = s.line().applyAsInt(a.sourceStart);
        List<Route> out = new ArrayList<>();
        for (String prefix : type.prefixes()) {
            for (String sub : subs) {
                String full = joinPath(prefix, sub);
                if (seen.add(l + ":" + verb + ":" + full)) {
                    out.add(
                            new Route(
                                    verb,
                                    full,
                                    s.path(),
                                    l,
                                    new String(md.selector),
                                    type.owner()));
                }
            }
        }
        return out;
    }

    private static boolean hasAny(Annotation a, List<String> attrs) {
        if (attrs.isEmpty()) {
            return false;
        }
        if (a instanceof SingleMemberAnnotation) {
            return attrs.contains("value");
        }
        if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                if (attrs.contains(new String(p.name))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean clientOwner(Rule r, Annotation[] ownerAnns, FFile file) {
        return clientOwner(r.unlessOwnerHas(), ownerAnns, file);
    }

    private static boolean clientOwner(
            List<String> unlessOwnerHas, Annotation[] ownerAnns, FFile file) {
        if (ownerAnns != null && !unlessOwnerHas.isEmpty()) {
            for (Annotation a : ownerAnns) {
                if (named(a, unlessOwnerHas, file)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The path of the method's endpoint-path annotation (JAX-RS {@code @Path}), else one empty. */
    private List<String> subPaths(Annotation[] anns, Source s) {
        for (Annotation a : anns) {
            Rule r = rule(a, s.file(), Rule.ENDPOINT_PATH);
            if (r != null) {
                return paths(a, r.pathArgs(), s);
            }
        }
        return List.of("");
    }

    /** The verbs of a route annotation, one per written verb; none when one cannot be read. */
    private static List<String> verbs(Annotation a, Rule r) {
        return r.httpMethod() != null
                ? List.of(r.httpMethod())
                : requestMethod(a, r.httpMethodArg());
    }

    /**
     * The {@code arg =} elements, one verb each; ANY when none is written, none when unreadable.
     */
    private static List<String> requestMethod(Annotation a, String arg) {
        Expression v = arg == null ? null : argument(a, arg);
        if (v == null) {
            return List.of("ANY");
        }
        if (v instanceof ArrayInitializer ai) {
            if (ai.expressions == null || ai.expressions.length == 0) {
                return List.of("ANY");
            }
            List<String> out = new ArrayList<>();
            for (Expression e : ai.expressions) {
                requestVerb(e).ifPresent(out::add);
            }
            return out;
        }
        return requestVerb(v).stream().toList();
    }

    private static Optional<String> requestVerb(Expression v) {
        if (v instanceof SingleNameReference n) {
            return Optional.of(new String(n.token).toUpperCase(Locale.ROOT));
        }
        if (v instanceof QualifiedNameReference q) {
            // RequestMethod.GET or GET; any other qualifier cannot be read as a verb
            int n = q.tokens.length;
            if (n > 1 && !"RequestMethod".equals(new String(q.tokens[n - 2]))) {
                return Optional.empty();
            }
            return Optional.of(new String(q.tokens[n - 1]).toUpperCase(Locale.ROOT));
        }
        return Optional.of("ANY");
    }

    static Expression argument(Annotation a, String name) {
        if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                if (name.equals(new String(p.name))) {
                    return p.value;
                }
            }
        }
        return null;
    }

    /** The paths in the named arguments of the annotation; one empty path when none is written. */
    static List<String> paths(Annotation a, List<String> args, Source s) {
        List<Expression> values = new ArrayList<>();
        if (a instanceof SingleMemberAnnotation sm) {
            values.add(sm.memberValue);
        } else if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                if (args.contains(new String(p.name))) {
                    values.add(p.value);
                }
            }
        }
        Set<String> out = new LinkedHashSet<>();
        values.forEach(v -> collect(v, s, out));
        return values.isEmpty() ? List.of("") : new ArrayList<>(out);
    }

    private static void collect(Expression v, Source s, Set<String> out) {
        if (v instanceof ArrayInitializer ai) {
            if (ai.expressions == null || ai.expressions.length == 0) {
                out.add("");
            } else {
                Arrays.stream(ai.expressions)
                        .forEach(e -> add(out, Literals.concat(e, s.consts(), s.src())));
            }
        } else {
            add(out, Literals.concat(v, s.consts(), s.src()));
        }
    }

    private static void add(Set<String> out, String path) {
        if (path != null) {
            out.add(path);
        }
    }

    /** Prefix and sub-path joined with single slashes and a leading one. */
    public static String joinPath(String prefix, String sub) {
        List<String> parts = new ArrayList<>();
        for (String p : List.of(prefix, sub)) {
            String t = trimSlashes(p);
            if (!t.isEmpty()) {
                parts.add(t);
            }
        }
        return "/" + String.join("/", parts);
    }

    private static String trimSlashes(String p) {
        int b = 0;
        int e = p.length();
        while (b < e && p.charAt(b) == '/') {
            b++;
        }
        while (e > b && p.charAt(e - 1) == '/') {
            e--;
        }
        return p.substring(b, e);
    }

    // quirk kept from the reference: the class prefix reads only a class with plain modifiers
    private static boolean classLike(TypeDeclaration td) {
        if (TypeDeclaration.kind(td.modifiers) != TypeDeclaration.CLASS_DECL
                || (td.bits & org.eclipse.jdt.internal.compiler.ast.ASTNode.IsAnonymousType) != 0) {
            return false;
        }
        int written =
                td.modifiers
                        & (ClassFileConstants.AccPublic
                                | ClassFileConstants.AccPrivate
                                | ClassFileConstants.AccProtected
                                | ClassFileConstants.AccStatic
                                | ClassFileConstants.AccStrictfp);
        return (written & ~ClassFileConstants.AccPublic) == 0;
    }
}
