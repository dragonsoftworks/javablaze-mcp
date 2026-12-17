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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/** The one interpreter of the endpoint, endpoint-base and endpoint-path means. */
public final class Endpoint {
    /** The interpreter over every table. */
    public static final Endpoint ALL = new Endpoint(Rules.all(), SpringWeb.TABLE::contains);

    /** What one file gives the interpreter: imports, constants, text, path and line mapping. */
    public record Source(
            FFile file,
            Map<String, String> consts,
            char[] src,
            String path,
            IntUnaryOperator line) {}

    /** A type's own path prefix and where its annotation stands in the file. */
    public record Prefix(int at, List<String> paths) {}

    /** A route annotation read off a supertype method, applied to the method overriding it. */
    public record Inherited(String signature, String verb, List<String> paths) {}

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
     * The class-level path of a type. A Spring prefix is read only from a plain class whose later
     * annotations hold one closing paren (parity with the reference tool); JAX-RS has no such
     * limit.
     */
    public Optional<Prefix> prefix(TypeDeclaration td, Source s) {
        Annotation base = null;
        Rule rule = null;
        for (int i = 0; td.annotations != null && rule == null && i < td.annotations.length; i++) {
            base = td.annotations[i];
            rule = rule(base, s.file(), Rule.ENDPOINT_BASE);
        }
        if (rule == null || base instanceof MarkerAnnotation) {
            return Optional.empty();
        }
        boolean limited =
                referenceLimits.test(rule) && (!classLike(td) || !prefixMatches(td, base, s.src()));
        return limited
                ? Optional.empty()
                : Optional.of(new Prefix(base.sourceStart, paths(base, rule.pathArgs(), s)));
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
            try {
                inheritedOf(md, td.annotations, s, out);
            } catch (RuntimeException ignored) {
                // an unreadable method hands nothing down; the other methods still count
            }
        }
        return out;
    }

    private void inheritedOf(
            AbstractMethodDeclaration md, Annotation[] ownerAnns, Source s, List<Inherited> out) {
        for (Annotation a : md.annotations) {
            Rule r = rule(a, s.file(), Rule.ENDPOINT);
            if (r == null || !r.inherited() || clientOwner(r, ownerAnns, s.file())) {
                continue;
            }
            String verb =
                    r.httpMethod() != null ? r.httpMethod() : requestMethod(a, r.httpMethodArg());
            List<String> subs =
                    r.pathArgs() != null ? paths(a, r.pathArgs(), s) : subPaths(md.annotations, s);
            out.add(new Inherited(signature(md), verb, subs));
        }
    }

    /**
     * The routes of a type's methods under the given prefixes, with routes inherited by signature
     * from its supertypes. A method whose reading throws is skipped.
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
        for (AbstractMethodDeclaration md : td.methods) {
            if (md instanceof ConstructorDeclaration || md.isClinit()) {
                continue;
            }
            try {
                method(md, td.annotations, owner, prefixes, inherited, s, seen, out);
            } catch (RuntimeException ignored) {
                // an unreadable method is left out; the other methods still count
            }
        }
    }

    private void method(
            AbstractMethodDeclaration md,
            Annotation[] ownerAnns,
            String owner,
            List<String> prefixes,
            Map<String, List<Inherited>> inherited,
            Source s,
            Set<String> seen,
            List<Route> out) {
        List<Route> found = new ArrayList<>();
        Annotation[] anns = md.annotations == null ? new Annotation[0] : md.annotations;
        boolean mapped = false;
        for (Annotation a : anns) {
            if (rule(a, s.file(), Rule.ENDPOINT) != null
                    || rule(a, s.file(), Rule.ENDPOINT_PATH) != null) {
                mapped = true;
            }
            Rule r = rule(a, s.file(), Rule.ENDPOINT);
            if (r != null
                    && !(r.inherited() && !hasBody(md))
                    && !clientOwner(r, ownerAnns, s.file())) {
                found.addAll(verbRoutes(a, r, md, owner, prefixes, s, seen));
            }
        }
        if (!mapped && hasBody(md)) {
            inheritedRoutes(md, inherited, owner, prefixes, s, seen, found);
        }
        out.addAll(found);
    }

    private static void inheritedRoutes(
            AbstractMethodDeclaration md,
            Map<String, List<Inherited>> inherited,
            String owner,
            List<String> prefixes,
            Source s,
            Set<String> seen,
            List<Route> out) {
        List<Inherited> mappings = inherited.get(signature(md));
        if (mappings == null) {
            return;
        }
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

    private static String signature(AbstractMethodDeclaration md) {
        StringBuilder b = new StringBuilder(new String(md.selector)).append('(');
        if (md.arguments != null) {
            for (int i = 0; i < md.arguments.length; i++) {
                Argument arg = md.arguments[i];
                if (i > 0) {
                    b.append(',');
                }
                boolean array = arg.type.dimensions() > 0 && !arg.isVarArgs();
                b.append(Names.typeName(arg.type)).append(array ? "[]" : "");
            }
        }
        return b.append(')').toString();
    }

    private List<Route> verbRoutes(
            Annotation a,
            Rule r,
            AbstractMethodDeclaration md,
            String owner,
            List<String> prefixes,
            Source s,
            Set<String> seen) {
        String verb = r.httpMethod() != null ? r.httpMethod() : requestMethod(a, r.httpMethodArg());
        List<String> subs =
                r.pathArgs() != null ? paths(a, r.pathArgs(), s) : subPaths(md.annotations, s);
        int l = s.line().applyAsInt(a.sourceStart);
        List<Route> out = new ArrayList<>();
        for (String prefix : prefixes) {
            for (String sub : subs) {
                String full = joinPath(prefix, sub);
                if (seen.add(l + ":" + verb + ":" + full)) {
                    out.add(new Route(verb, full, s.path(), l, new String(md.selector), owner));
                }
            }
        }
        return out;
    }

    private static boolean clientOwner(Rule r, Annotation[] ownerAnns, FFile file) {
        if (ownerAnns != null && !r.unlessOwnerHas().isEmpty()) {
            for (Annotation a : ownerAnns) {
                if (named(a, r.unlessOwnerHas(), file)) {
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

    /** The first {@code arg =} element of the verb; ANY when none is written or readable. */
    private static String requestMethod(Annotation a, String arg) {
        Expression v = arg == null ? null : argument(a, arg);
        if (v instanceof ArrayInitializer ai) {
            v = ai.expressions == null || ai.expressions.length == 0 ? null : ai.expressions[0];
        }
        if (v instanceof SingleNameReference n) {
            return new String(n.token).toUpperCase(Locale.ROOT);
        }
        if (v instanceof QualifiedNameReference q) {
            // RequestMethod.GET or GET; any other qualifier cannot be read as a verb
            int n = q.tokens.length;
            if (n > 1 && !"RequestMethod".equals(new String(q.tokens[n - 2]))) {
                throw new IllegalStateException("verb not readable");
            }
            return new String(q.tokens[n - 1]).toUpperCase(Locale.ROOT);
        }
        return "ANY";
    }

    private static Expression argument(Annotation a, String name) {
        if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            return Arrays.stream(na.memberValuePairs)
                    .filter(p -> name.equals(new String(p.name)))
                    .map(p -> p.value)
                    .findFirst()
                    .orElse(null);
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
        if (!(v instanceof ArrayInitializer ai)) {
            add(out, Literals.concat(v, s.consts(), s.src()));
        } else if (ai.expressions == null || ai.expressions.length == 0) {
            out.add("");
        } else {
            Arrays.stream(ai.expressions)
                    .forEach(e -> add(out, Literals.concat(e, s.consts(), s.src())));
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

    // quirk kept from the reference: an annotation after the base one with a second ')' voids it
    private static boolean prefixMatches(TypeDeclaration td, Annotation base, char[] src) {
        boolean after = false;
        for (Annotation a : td.annotations) {
            after |= a == base;
            if (after && !plainParens(a, src)) {
                return false;
            }
        }
        return true;
    }

    private static boolean plainParens(Annotation a, char[] src) {
        int closes = 0;
        for (int i = a.sourceStart; i <= a.declarationSourceEnd && i < src.length; i++) {
            if (src[i] == ')') {
                closes++;
            }
        }
        return closes <= 1;
    }
}
