/*
 * Spike: fast by-name first tier.
 * NOTICE: Spring rules ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. resolution/frameworks/java.js (routes, @Value, @ConfigurationProperties,
 * detection) re-implemented on the JDT compiler AST instead of regexes over the source text.
 */
package com.dragonsoftworks.javablaze.packs.spring;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.packs.support.Names;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.CharLiteral;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MarkerAnnotation;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Spring routes and config bindings of one file, read from annotations as written. */
public final class SpringRules {
    /** What one file adds when Spring is detected. */
    public static final class Result {
        public final List<Route> routes = new ArrayList<>();
        public boolean springMarker;

        /** Per type simple name: what a subtype inherits from it. */
        final Map<String, TypeFacts> facts = new HashMap<>();

        /** A file with a mapping annotation and a supertype: worth a second read with context. */
        public boolean inheritCandidate;
    }

    /** What a type hands to its subtypes: its string constants and its own class-level prefix. */
    public record TypeFacts(Map<String, String> consts, List<String> prefix, List<String> supers) {}

    /** The facts of every type name declared once in the project; a repeated name is unknown. */
    public static Map<String, TypeFacts> context(Iterable<Result> results) {
        Map<String, TypeFacts> out = new HashMap<>();
        Set<String> repeated = new HashSet<>();
        for (Result r : results) {
            if (r == null) {
                continue;
            }
            for (Map.Entry<String, TypeFacts> e : r.facts.entrySet()) {
                if (out.putIfAbsent(e.getKey(), e.getValue()) != null) {
                    repeated.add(e.getKey());
                }
            }
        }
        out.keySet().removeAll(repeated);
        return out;
    }

    private static List<String> supersOf(TypeDeclaration td) {
        List<String> out = new ArrayList<>();
        if (td.superclass != null) {
            out.add(Names.typeName(td.superclass));
        }
        if (td.superInterfaces != null) {
            for (org.eclipse.jdt.internal.compiler.ast.TypeReference t : td.superInterfaces) {
                out.add(Names.typeName(t));
            }
        }
        out.removeIf(java.util.Objects::isNull);
        return out;
    }

    /** Known ancestors, nearest first: the superclass chain before its interfaces. */
    private static List<TypeFacts> ancestors(
            List<String> supers, Map<String, TypeFacts> ctx, Set<String> seen) {
        List<TypeFacts> out = new ArrayList<>();
        for (String s : supers) {
            TypeFacts f = ctx.get(s);
            if (f != null && seen.add(s)) {
                out.add(f);
                out.addAll(ancestors(f.supers(), ctx, seen));
            }
        }
        return out;
    }

    private static final Map<String, String> VERB =
            Map.of(
                    "GetMapping", "GET",
                    "PostMapping", "POST",
                    "PutMapping", "PUT",
                    "PatchMapping", "PATCH",
                    "DeleteMapping", "DELETE");

    /** Listener annotations that run on their own, by simple name. */
    public static final Set<String> LISTENERS =
            Set.of(
                    "EventListener",
                    "TransactionalEventListener",
                    "KafkaListener",
                    "RabbitListener",
                    "JmsListener",
                    "SqsListener");

    /**
     * Annotations that run a method on their own without an event: schedules and bean lifecycle.
     */
    public static final Set<String> BACKGROUND = Set.of("Scheduled", "PostConstruct", "PreDestroy");

    /** String attributes of @Scheduled that carry a placeholder key. */
    private static final Set<String> SCHEDULED_KEYS =
            Set.of("fixedRateString", "fixedDelayString", "initialDelayString", "cron", "zone");

    private static final Set<String> SPRING_PREFIXES =
            Set.of("org.springframework.", "jakarta.", "javax.");

    /** A background annotation counts unless the file imports a same-named one from elsewhere. */
    public static boolean backgroundAnnotation(FFile file, String simple) {
        if (!BACKGROUND.contains(simple)) {
            return false;
        }
        String fqn = file.single.get(simple);
        return fqn == null || SPRING_PREFIXES.stream().anyMatch(fqn::startsWith);
    }

    private static final Set<String> MARKERS =
            Set.of("SpringBootApplication", "RestController", "Service", "Repository");

    // regex: reads a @Value string value, the same shape codegraph accepts
    private static final Pattern VALUE_KEY =
            Pattern.compile("[\"']\\$\\{([^}:]+)(?::[^}]*)?\\}[\"']");

    /** Annotations that name a bean on its class. */
    public static final Set<String> BEAN_NAMERS =
            Set.of(
                    "Component",
                    "Service",
                    "Repository",
                    "Controller",
                    "RestController",
                    "Configuration",
                    "Named",
                    "ManagedBean");

    /** Annotations that pick a bean by name on an injected field. */
    public static final Set<String> WIRE_NAMERS = Set.of("Resource", "Qualifier", "Named");

    private SpringRules() {}

    /** The written name an annotation of the given catalog carries as value/name, or null. */
    public static String writtenName(Annotation[] anns, Set<String> catalog, char[] src) {
        if (anns == null) {
            return null;
        }
        for (Annotation a : anns) {
            if (!catalog.contains(String.valueOf(simpleName(a)))) {
                continue;
            }
            if (a instanceof SingleMemberAnnotation sm) {
                return literal(sm.memberValue, src);
            }
            if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
                for (MemberValuePair p : na.memberValuePairs) {
                    String n = new String(p.name);
                    if ("value".equals(n) || "name".equals(n)) {
                        return literal(p.value, src);
                    }
                }
            }
        }
        return null;
    }

    /** codegraph detect(): build file mentions Spring, or a file carries a Spring stereotype. */
    public static boolean buildFileMentionsSpring(Path root) {
        for (String f : List.of("pom.xml", "build.gradle", "build.gradle.kts")) {
            Path p = root.resolve(f);
            if (Files.isRegularFile(p)) {
                try {
                    String text = Files.readString(p, StandardCharsets.UTF_8);
                    if (text.contains("spring-boot") || text.contains("springframework")) {
                        return true;
                    }
                } catch (IOException e) {
                    // an unreadable build file says nothing
                }
            }
        }
        return false;
    }

    public static Result extract(
            CompilationUnitDeclaration cu, String path, char[] src, IntUnaryOperator line) {
        return extract(cu, path, src, line, Map.of());
    }

    public static Result extract(
            CompilationUnitDeclaration cu,
            String path,
            char[] src,
            IntUnaryOperator line,
            Map<String, TypeFacts> ctx) {
        Result out = new Result();
        List<TypeDeclaration> types = new ArrayList<>();
        List<Annotation> anns = new ArrayList<>();
        Map<String, String> consts = new HashMap<>();
        Map<TypeDeclaration, String> owners = new HashMap<>();
        ASTVisitor v =
                new ASTVisitor() {
                    boolean type(TypeDeclaration td) {
                        types.add(td);
                        return true;
                    }

                    @Override
                    public boolean visit(TypeDeclaration td, CompilationUnitScope s) {
                        return type(td);
                    }

                    @Override
                    public boolean visit(TypeDeclaration td, ClassScope s) {
                        return type(td);
                    }

                    @Override
                    public boolean visit(TypeDeclaration td, BlockScope s) {
                        return type(td);
                    }

                    @Override
                    public boolean visit(MarkerAnnotation a, BlockScope s) {
                        anns.add(a);
                        return true;
                    }

                    @Override
                    public boolean visit(MarkerAnnotation a, ClassScope s) {
                        anns.add(a);
                        return true;
                    }

                    @Override
                    public boolean visit(NormalAnnotation a, BlockScope s) {
                        anns.add(a);
                        return true;
                    }

                    @Override
                    public boolean visit(NormalAnnotation a, ClassScope s) {
                        anns.add(a);
                        return true;
                    }

                    @Override
                    public boolean visit(SingleMemberAnnotation a, BlockScope s) {
                        anns.add(a);
                        return true;
                    }

                    @Override
                    public boolean visit(SingleMemberAnnotation a, ClassScope s) {
                        anns.add(a);
                        return true;
                    }
                };
        // a unit with a recovered syntax error skips its whole traverse: walk each type instead
        if (cu.types != null) {
            for (TypeDeclaration td : cu.types) {
                td.traverse(v, cu.scope);
            }
        }
        types.sort(Comparator.comparingInt(t -> t.declarationSourceStart));
        // the parser hangs a declaration annotation before a primitive type on the type: the
        // visitor misses it
        Set<Annotation> known =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        known.addAll(anns);
        for (TypeDeclaration td : types) {
            if (td.fields != null) {
                for (FieldDeclaration f : td.fields) {
                    addTypeAnnotations(f.annotations, f.type, known, anns);
                }
            }
            if (td.methods != null) {
                for (AbstractMethodDeclaration md : td.methods) {
                    if (md.arguments != null) {
                        for (org.eclipse.jdt.internal.compiler.ast.Argument a : md.arguments) {
                            addTypeAnnotations(a.annotations, a.type, known, anns);
                        }
                    }
                }
            }
        }
        for (TypeDeclaration td : types) {
            owners.put(td, ownerName(td));
        }
        // own constants win over inherited ones; a constant built from another resolves on a later
        // pass
        Map<TypeDeclaration, List<TypeFacts>> inherited = new HashMap<>();
        for (TypeDeclaration td : types) {
            List<TypeFacts> up = ancestors(supersOf(td), ctx, new HashSet<>());
            inherited.put(td, up);
            for (int i = up.size() - 1; i >= 0; i--) {
                up.get(i).consts().forEach(consts::putIfAbsent);
            }
        }
        for (int pass = 0; pass < 3; pass++) {
            for (TypeDeclaration td : types) {
                consts.putAll(stringConsts(td, src, consts));
            }
        }
        anns.sort(Comparator.comparingInt(a -> a.sourceStart));
        for (Annotation a : anns) {
            String n = simpleName(a);
            if (n != null && MARKERS.contains(n)) {
                out.springMarker = true;
            }
        }
        List<String> filePrefixes = List.of("");
        int prefixAt = Integer.MAX_VALUE;
        for (TypeDeclaration td : types) {
            Annotation rm = find(td.annotations, "RequestMapping");
            if (rm != null
                    && !(rm instanceof MarkerAnnotation)
                    && classLike(td)
                    && prefixMatches(td, rm, src)
                    && rm.sourceStart < prefixAt) {
                prefixAt = rm.sourceStart;
                filePrefixes = paths(rm, consts, src);
            }
        }
        for (TypeDeclaration td : types) {
            if (td.name != null && td.name.length > 0) {
                out.facts.put(
                        new String(td.name),
                        new TypeFacts(
                                stringConsts(td, src, consts),
                                ownPrefix(td, consts, src).orElse(null),
                                supersOf(td)));
            }
            if (!supersOf(td).isEmpty() && hasMapping(td)) {
                out.inheritCandidate = true;
            }
        }
        boolean fileOwn = prefixAt != Integer.MAX_VALUE;
        Set<String> seen = new LinkedHashSet<>();
        for (TypeDeclaration td : types) {
            String owner = owners.get(td);
            List<String> prefixes = prefixFor(fileOwn ? filePrefixes : null, inherited.get(td));
            routes(
                    td.annotations,
                    null,
                    false,
                    owner,
                    prefixes,
                    consts,
                    src,
                    path,
                    line,
                    seen,
                    out);
            if (td.methods != null) {
                for (AbstractMethodDeclaration md : td.methods) {
                    String h =
                            md instanceof ConstructorDeclaration || md.isClinit()
                                    ? null
                                    : new String(md.selector);
                    routes(
                            md.annotations,
                            h,
                            true,
                            owner,
                            prefixes,
                            consts,
                            src,
                            path,
                            line,
                            seen,
                            out);
                }
            }
            if (td.fields != null) {
                for (FieldDeclaration f : td.fields) {
                    routes(
                            f.annotations,
                            null,
                            true,
                            owner,
                            prefixes,
                            consts,
                            src,
                            path,
                            line,
                            seen,
                            out);
                }
            }
        }
        out.routes.addAll(SpringFunctional.extract(cu, path, line));
        out.routes.sort(
                Comparator.comparingInt(Route::line)
                        .thenComparing(Route::verb)
                        .thenComparing(Route::path));
        return out;
    }

    private static List<String> prefixFor(List<String> fileWide, List<TypeFacts> up) {
        if (fileWide != null) {
            return fileWide;
        }
        for (TypeFacts f : up) {
            if (f.prefix() != null) {
                return f.prefix();
            }
        }
        return List.of("");
    }

    private static Optional<List<String>> ownPrefix(
            TypeDeclaration td, Map<String, String> consts, char[] src) {
        Annotation rm = find(td.annotations, "RequestMapping");
        return rm != null
                        && !(rm instanceof MarkerAnnotation)
                        && classLike(td)
                        && prefixMatches(td, rm, src)
                ? Optional.of(paths(rm, consts, src))
                : Optional.empty();
    }

    private static boolean hasMapping(TypeDeclaration td) {
        List<Annotation[]> all = new ArrayList<>();
        if (td.methods != null) {
            for (AbstractMethodDeclaration md : td.methods) {
                all.add(md.annotations);
            }
        }
        if (td.fields != null) {
            for (FieldDeclaration f : td.fields) {
                all.add(f.annotations);
            }
        }
        for (Annotation[] anns : all) {
            if (anns != null) {
                for (Annotation a : anns) {
                    String n = simpleName(a);
                    if (VERB.containsKey(n) || "RequestMapping".equals(n)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void addTypeAnnotations(
            Annotation[] own,
            org.eclipse.jdt.internal.compiler.ast.TypeReference type,
            Set<Annotation> known,
            List<Annotation> anns) {
        if (own != null) {
            for (Annotation a : own) {
                if (known.add(a)) {
                    anns.add(a);
                }
            }
        }
        if (type != null && type.annotations != null) {
            for (Annotation[] level : type.annotations) {
                if (level != null) {
                    for (Annotation a : level) {
                        if (known.add(a)) {
                            anns.add(a);
                        }
                    }
                }
            }
        }
    }

    /**
     * codegraph's class-prefix regex reads each annotation's arguments up to the first ')': an
     * argument holding another ')' breaks the match.
     */
    private static boolean plainParens(Annotation a, char[] src) {
        int closes = 0;
        for (int i = a.sourceStart; i <= a.declarationSourceEnd && i < src.length; i++) {
            if (src[i] == ')') {
                closes++;
            }
        }
        return closes <= 1;
    }

    private static boolean prefixMatches(TypeDeclaration td, Annotation rm, char[] src) {
        boolean after = false;
        for (Annotation a : td.annotations) {
            if (a == rm) {
                after = true;
            }
            if (after && !plainParens(a, src)) {
                return false;
            }
        }
        return true;
    }

    private static String ownerName(TypeDeclaration td) {
        StringBuilder b = new StringBuilder(new String(td.name));
        for (TypeDeclaration t = td.enclosingType; t != null; t = t.enclosingType) {
            b.insert(0, new String(t.name) + ".");
        }
        return b.toString();
    }

    /**
     * codegraph's class prefix: a class (not interface, enum, record) with only
     * public/final/abstract/sealed.
     */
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

    private static void routes(
            Annotation[] anns,
            String handler,
            boolean member,
            String owner,
            List<String> prefixes,
            Map<String, String> consts,
            char[] src,
            String path,
            IntUnaryOperator line,
            Set<String> seen,
            Result out) {
        if (anns == null) {
            return;
        }
        for (Annotation a : anns) {
            String n = simpleName(a);
            if (n == null) {
                continue;
            }
            String verb = VERB.get(n);
            String h = handler;
            if (verb == null) {
                // a method-less @RequestMapping (class prefix or elsewhere) is no route in
                // codegraph
                if (!"RequestMapping".equals(n) || !member || handler == null) {
                    continue;
                }
                verb = requestMethod(a);
            }
            int l = line.applyAsInt(a.sourceStart);
            for (String prefix : prefixes) {
                for (String sub : paths(a, consts, src)) {
                    String full = joinPath(prefix, sub);
                    if (seen.add(l + ":" + verb + ":" + full)) {
                        out.routes.add(new Route(verb, full, path, l, h, owner));
                    }
                }
            }
        }
    }

    static String simpleName(Annotation a) {
        // a package-qualified annotation (@a.b.Name) is the annotation Name; null here dropped the
        // file
        return Names.typeName(a.type);
    }

    private static Annotation find(Annotation[] anns, String name) {
        if (anns != null) {
            for (Annotation a : anns) {
                if (name.equals(simpleName(a))) {
                    return a;
                }
            }
        }
        return null;
    }

    /** First {@code method =} element; codegraph takes the word after an optional RequestMethod. */
    private static String requestMethod(Annotation a) {
        if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                if (!"method".equals(new String(p.name))) {
                    continue;
                }
                Expression v = p.value;
                if (v instanceof ArrayInitializer ai) {
                    v =
                            ai.expressions == null || ai.expressions.length == 0
                                    ? null
                                    : ai.expressions[0];
                }
                if (v instanceof SingleNameReference s) {
                    return new String(s.token).toUpperCase(java.util.Locale.ROOT);
                }
                if (v instanceof QualifiedNameReference q) {
                    String w =
                            "RequestMethod".equals(new String(q.tokens[0]))
                                    ? new String(q.tokens[1])
                                    : new String(q.tokens[0]);
                    return w.toUpperCase(java.util.Locale.ROOT);
                }
                return "ANY";
            }
        }
        return "ANY";
    }

    /** codegraph parseMappingPaths on the annotation's value/path members. */
    static List<String> paths(Annotation a, Map<String, String> consts, char[] src) {
        List<Expression> values = new ArrayList<>();
        if (a instanceof SingleMemberAnnotation sm) {
            values.add(sm.memberValue);
        } else if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                String n = new String(p.name);
                if ("value".equals(n) || "path".equals(n)) {
                    values.add(p.value);
                }
            }
        }
        if (values.isEmpty()) {
            return List.of("");
        }
        Set<String> out = new LinkedHashSet<>();
        for (Expression v : values) {
            if (v instanceof ArrayInitializer ai) {
                if (ai.expressions == null || ai.expressions.length == 0) {
                    out.add("");
                    continue;
                }
                for (Expression e : ai.expressions) {
                    String p = pathOf(e, consts, src);
                    if (p != null) {
                        out.add(p);
                    }
                }
            } else {
                String p = pathOf(v, consts, src);
                if (p != null) {
                    out.add(p);
                }
            }
        }
        return new ArrayList<>(out);
    }

    private static String pathOf(Expression e, Map<String, String> consts, char[] src) {
        return concat(e, consts, src);
    }

    /**
     * A plain string literal as written between its quotes; concatenations and text blocks are not.
     */
    private static String literal(Expression e, char[] src) {
        if (e == null || e.getClass() != StringLiteral.class) {
            return null;
        }
        return new String(src, e.sourceStart + 1, e.sourceEnd - e.sourceStart - 1);
    }

    /** The string constants a type declares, by name. */
    public static Map<String, String> stringConsts(TypeDeclaration td, char[] src) {
        return stringConsts(td, src, Map.of());
    }

    /** As above; a constant may be a concatenation of literals and constants already known. */
    public static Map<String, String> stringConsts(
            TypeDeclaration td, char[] src, Map<String, String> known) {
        Map<String, String> out = new HashMap<>();
        if (td.fields == null) {
            return out;
        }
        boolean inInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
        for (FieldDeclaration f : td.fields) {
            String c = stringConst(f, inInterface, src, known);
            if (c != null) {
                out.put(new String(f.name), c);
            }
        }
        return out;
    }

    private static String stringConst(
            FieldDeclaration f, boolean inInterface, char[] src, Map<String, String> known) {
        int sf = ClassFileConstants.AccStatic | ClassFileConstants.AccFinal;
        // an interface field is implicitly static final
        if (((f.modifiers & sf) != sf && !inInterface)
                || !(f.type instanceof SingleTypeReference t)
                || !"String".equals(new String(t.token))
                || f.type.dimensions() > 0) {
            return null;
        }
        return concat(f.initialization, known, src);
    }

    /** A literal, a known constant, or a {@code +} of those; null when any part is unknown. */
    private static String concat(Expression e, Map<String, String> known, char[] src) {
        if (e instanceof BinaryExpression b
                && (b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT == OperatorIds.PLUS) {
            String l = concat(b.left, known, src);
            String r = l == null ? null : concat(b.right, known, src);
            return r == null ? null : l + r;
        }
        String lit = literal(e, src);
        if (lit != null) {
            return lit;
        }
        if (e instanceof CharLiteral c) {
            return new String(src, c.sourceStart + 1, c.sourceEnd - c.sourceStart - 1);
        }
        if (e instanceof SingleNameReference s) {
            return known.get(new String(s.token));
        }
        if (e instanceof QualifiedNameReference q) {
            return known.get(new String(q.tokens[q.tokens.length - 1]));
        }
        return null;
    }

    static String joinPath(String prefix, String sub) {
        List<String> parts = new ArrayList<>();
        for (String p : List.of(prefix, sub)) {
            String s = trimSlashes(p);
            if (!s.isEmpty()) {
                parts.add(s);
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

    /** The classes a listener annotation names as {@code value} or {@code classes}. */
    public static List<String> listenedClasses(Annotation[] anns) {
        List<String> out = new ArrayList<>();
        if (anns == null) {
            return out;
        }
        for (Annotation a : anns) {
            if (!LISTENERS.contains(simpleName(a))) {
                continue;
            }
            if (a instanceof SingleMemberAnnotation sm) {
                literals(sm.memberValue, out);
            } else if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
                for (MemberValuePair p : na.memberValuePairs) {
                    String n = new String(p.name);
                    if ("value".equals(n) || "classes".equals(n)) {
                        literals(p.value, out);
                    }
                }
            }
        }
        return out;
    }

    private static void literals(Expression e, List<String> out) {
        if (e instanceof ArrayInitializer ai && ai.expressions != null) {
            for (Expression x : ai.expressions) {
                literals(x, out);
            }
        } else if (e instanceof ClassLiteralAccess c) {
            out.add(Names.typeName(c.type));
        }
    }

    /** The first key a config annotation reads, or null; no constants are folded. */
    static String valueKey(Annotation a, char[] src) {
        List<String> keys = valueKeys(a, src, Map.of());
        return keys.isEmpty() ? null : keys.get(0);
    }

    /**
     * The keys of {@code @Value("${key:d}")}, the string attributes of {@code @Scheduled} and the
     * name/value/prefix of {@code @ConditionalOnProperty}. A {@code "${" + CONST + ":d}"} folds a
     * same-file string constant by name; any other part makes the expression unknown.
     */
    public static List<String> valueKeys(Annotation a, char[] src, Map<String, String> consts) {
        List<String> out = new ArrayList<>();
        String n = simpleName(a);
        if ("Value".equals(n) && a instanceof SingleMemberAnnotation sm) {
            placeholder(sm.memberValue, consts, src, out);
        } else if ("Scheduled".equals(n) && a instanceof NormalAnnotation na) {
            for (MemberValuePair p : pairs(na)) {
                if (SCHEDULED_KEYS.contains(new String(p.name))) {
                    placeholder(p.value, consts, src, out);
                }
            }
        } else if ("ConditionalOnProperty".equals(n)) {
            conditionalKeys(a, consts, src, out);
        }
        return out;
    }

    private static MemberValuePair[] pairs(NormalAnnotation na) {
        return na.memberValuePairs == null ? new MemberValuePair[0] : na.memberValuePairs;
    }

    private static void conditionalKeys(
            Annotation a, Map<String, String> consts, char[] src, List<String> out) {
        String prefix = "";
        List<String> names = new ArrayList<>();
        if (a instanceof SingleMemberAnnotation sm) {
            strings(sm.memberValue, consts, src, names);
        } else if (a instanceof NormalAnnotation na) {
            for (MemberValuePair p : pairs(na)) {
                String pn = new String(p.name);
                if ("prefix".equals(pn)) {
                    List<String> v = new ArrayList<>();
                    strings(p.value, consts, src, v);
                    prefix = v.isEmpty() || v.get(0).isBlank() ? "" : v.get(0) + ".";
                } else if ("name".equals(pn) || "value".equals(pn)) {
                    strings(p.value, consts, src, names);
                }
            }
        }
        for (String name : names) {
            if (!name.isBlank()) {
                out.add(prefix + name.trim());
            }
        }
    }

    private static void strings(
            Expression e, Map<String, String> consts, char[] src, List<String> out) {
        if (e instanceof ArrayInitializer ai) {
            if (ai.expressions != null) {
                for (Expression x : ai.expressions) {
                    strings(x, consts, src, out);
                }
            }
            return;
        }
        String v = folded(e, consts, src);
        if (v != null) {
            out.add(v);
        }
    }

    /** A string literal, a same-file constant, or a plus of those; else null. */
    private static String folded(Expression e, Map<String, String> consts, char[] src) {
        if (e instanceof BinaryExpression b
                && (b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT == OperatorIds.PLUS) {
            String l = folded(b.left, consts, src);
            String r = folded(b.right, consts, src);
            return l == null || r == null ? null : l + r;
        }
        return pathOf(e, consts, src);
    }

    private static void placeholder(
            Expression e, Map<String, String> consts, char[] src, List<String> out) {
        String raw = folded(e, consts, src);
        if (raw == null) {
            return;
        }
        // regex: the whole folded string must be one ${key[:default]} placeholder
        Matcher m = VALUE_KEY.matcher("\"" + raw + "\"");
        // regex: the whole written string must have that shape
        if (m.matches() && !m.group(1).isBlank()) {
            out.add(m.group(1).trim());
        }
    }

    /** The literal prefix of a {@code @ConfigurationProperties} annotation, or null. */
    public static String configPrefix(Annotation a, char[] src) {
        if (!"ConfigurationProperties".equals(simpleName(a))) {
            return null;
        }
        Expression first = null;
        if (a instanceof SingleMemberAnnotation sm) {
            first = sm.memberValue;
        } else if (a instanceof NormalAnnotation na
                && na.memberValuePairs != null
                && na.memberValuePairs.length > 0
                && "prefix".equals(new String(na.memberValuePairs[0].name))) {
            first = na.memberValuePairs[0].value;
        }
        String prefix = literal(first, src);
        if (prefix == null
                || prefix.isEmpty()
                || prefix.indexOf('"') >= 0
                || prefix.indexOf('\'') >= 0) {
            return null;
        }
        prefix = prefix.trim();
        return prefix.isEmpty() ? null : prefix;
    }
}
