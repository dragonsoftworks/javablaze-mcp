/*
 * Spike: fast by-name first tier.
 * NOTICE: Spring rules ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. resolution/frameworks/java.js (routes, @Value, @ConfigurationProperties,
 * detection) re-implemented on the JDT compiler AST instead of regexes over the source text.
 */
package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ImportReference;
import org.eclipse.jdt.internal.compiler.ast.IntLiteral;
import org.eclipse.jdt.internal.compiler.ast.LongLiteral;
import org.eclipse.jdt.internal.compiler.ast.MarkerAnnotation;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

        /** An annotation names a constant of another class: worth a second read with context. */
        public boolean qualifiedRef;

        /** A string constant names a constant not yet known: a later read may resolve it. */
        public boolean constRef;

        /** Types named by single static imports: a constant may come from one. */
        final Set<String> staticTypes = new HashSet<>();
    }

    /**
     * What a type hands to its subtypes: its string constants, prefix and inherited method routes.
     */
    public record TypeFacts(
            Map<String, String> consts,
            List<String> prefix,
            List<String> supers,
            List<Endpoint.Inherited> methods) {}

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

    /** Whether a first read needs a second one with the project context. */
    public static boolean needsReread(Result r, Map<String, TypeFacts> ctx) {
        if (r.inheritCandidate || (r.qualifiedRef || r.constRef) && !ctx.isEmpty()) {
            return true;
        }
        for (String type : r.staticTypes) {
            if (ctx.containsKey(type)) {
                return true;
            }
        }
        for (TypeFacts f : r.facts.values()) {
            for (TypeFacts up : ancestors(f.supers(), ctx, new HashSet<>())) {
                if (!up.methods().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> supersOf(TypeDeclaration td) {
        List<String> out = new ArrayList<>();
        if (td.superclass != null) {
            out.add(Names.typeName(td.superclass));
        }
        if (td.superInterfaces != null) {
            for (TypeReference t : td.superInterfaces) {
                out.add(Names.typeName(t));
            }
        }
        out.removeIf(Objects::isNull);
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

    /** Listener annotations that run on their own, by simple name. */
    public static final Set<String> LISTENERS =
            Names.words(
                    "EventListener TransactionalEventListener ApplicationModuleListener "
                            + "KafkaListener RabbitListener "
                            + "JmsListener SqsListener Observes ObservesAsync");

    /** CDI observer annotations: they sit on the event parameter. */
    public static final Set<String> OBSERVES = Set.of("Observes", "ObservesAsync");

    /**
     * Annotations that run a method on their own without an event: schedules and bean lifecycle.
     */
    public static final Set<String> BACKGROUND =
            Set.of("Scheduled", "Schedule", "PostConstruct", "PreDestroy");

    /** The background annotation that has a timing; entry_points groups it apart. */
    public static final Set<String> SCHEDULED = Set.of("Scheduled", "Schedule");

    /** String attributes of @Scheduled that carry a placeholder key. */
    private static final Set<String> SCHEDULED_KEYS =
            Set.of("fixedRateString", "fixedDelayString", "initialDelayString", "cron", "zone");

    /** The timing attributes of @Scheduled, in the order the first written one is shown. */
    private static final List<String> SCHEDULE_ATTRS =
            List.of("cron", "fixedRate", "fixedDelay", "fixedRateString", "fixedDelayString");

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

    // regex: reads a @Value string value, the same shape Spring accepts
    private static final Pattern VALUE_KEY =
            Pattern.compile("[\"']\\$\\{([^}:]+)(?::[^}]*)?\\}[\"']");

    /** Annotations that name a bean on its class. */
    public static final Set<String> BEAN_NAMERS =
            Names.words(
                    "Component Service Repository Controller RestController Configuration Named "
                            + "ManagedBean");

    /** Annotations that pick a bean by name on an injected field. */
    public static final Set<String> WIRE_NAMERS = Set.of("Resource", "Qualifier", "Named");

    private SpringRules() {}

    /** The written name an annotation of the given catalog carries as value/name, or null. */
    public static String writtenName(Annotation[] anns, Set<String> catalog, char[] src) {
        if (anns == null) {
            return null;
        }
        for (Annotation a : anns) {
            String name =
                    catalog.contains(String.valueOf(Names.annotationName(a)))
                            ? nameOf(a, src)
                            : null;
            if (name != null) {
                return name;
            }
        }
        return null;
    }

    private static String nameOf(Annotation a, char[] src) {
        if (a instanceof SingleMemberAnnotation sm) {
            return Literals.literal(sm.memberValue, src);
        }
        if (!(a instanceof NormalAnnotation na)) {
            return null;
        }
        for (MemberValuePair p : pairs(na)) {
            String n = new String(p.name);
            if ("value".equals(n) || "name".equals(n)) {
                return Literals.literal(p.value, src);
            }
        }
        return null;
    }

    /** Build file mentions Spring, or a file carries a Spring stereotype. */
    public static boolean buildFileMentionsSpring(Path root) {
        for (String f : List.of("pom.xml", "build.gradle", "build.gradle.kts")) {
            if (mentionsSpring(root.resolve(f))) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsSpring(Path p) {
        if (!Files.isRegularFile(p)) {
            return false;
        }
        try {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            return text.contains("spring-boot") || text.contains("springframework");
        } catch (IOException e) {
            return false; // an unreadable build file says nothing
        }
    }

    public static Result extract(
            CompilationUnitDeclaration cu,
            FFile file,
            String path,
            char[] src,
            IntUnaryOperator line) {
        return extract(cu, file, path, src, line, Map.of(), Endpoint.ALL);
    }

    public static Result extract(
            CompilationUnitDeclaration cu,
            FFile file,
            String path,
            char[] src,
            IntUnaryOperator line,
            Map<String, TypeFacts> ctx,
            Endpoint endpoint) {
        Result out = new Result();
        Collector found = collect(cu);
        List<TypeDeclaration> types = found.types;
        Map<String, String> consts = new HashMap<>();
        Map<TypeDeclaration, List<TypeFacts>> inherited = inheritConsts(types, ctx, consts);
        projectConsts(ctx, consts);
        staticConsts(cu, consts, out);
        // a constant built from another resolves on a later pass
        for (int pass = 0; pass < 3; pass++) {
            for (TypeDeclaration td : types) {
                Map<String, String> own = Literals.consts(td, src, consts);
                consts.putAll(own);
                if (td.name != null) {
                    String type = new String(td.name);
                    own.forEach((k, v) -> consts.put(type + "." + k, v));
                }
            }
        }
        for (TypeDeclaration td : types) {
            if (Literals.pending(td, src, consts)) {
                out.constRef = true;
            }
        }
        out.qualifiedRef =
                found.anns.stream().anyMatch(a -> QUALIFIED.matcher(text(src, a)).find());
        out.springMarker =
                found.anns.stream()
                        .map(Names::annotationName)
                        .anyMatch(n -> n != null && MARKERS.contains(n));
        Endpoint.Source source = new Endpoint.Source(file, consts, src, path, line);
        FilePrefix filePrefix = filePrefix(types, source, endpoint);
        recordFacts(out, types, source, consts, endpoint);
        Set<String> seen = new LinkedHashSet<>();
        for (TypeDeclaration td : types) {
            List<String> prefixes =
                    prefixFor(filePrefix.own() ? filePrefix.paths() : null, inherited.get(td));
            endpoint.routes(
                    td,
                    ownerName(td),
                    prefixes,
                    inheritedRoutes(inherited.get(td)),
                    source,
                    seen,
                    out.routes);
        }
        out.routes.addAll(SpringFunctional.extract(cu, path, line));
        out.routes.sort(
                Comparator.comparingInt(Route::line)
                        .thenComparing(Route::verb)
                        .thenComparing(Route::path));
        return out;
    }

    private static final Pattern QUALIFIED = Pattern.compile("\\b[A-Z]\\w*\\.[A-Z][A-Z0-9_]*\\b");

    private static String text(char[] src, Annotation a) {
        int end = Math.min(src.length, a.declarationSourceEnd + 1);
        return new String(src, a.sourceStart, Math.max(0, end - a.sourceStart));
    }

    /** The types of a unit by position and its annotations by position. */
    private static final class Collector extends ASTVisitor {
        final List<TypeDeclaration> types = new ArrayList<>();
        final List<Annotation> anns = new ArrayList<>();

        private boolean type(TypeDeclaration td) {
            types.add(td);
            return true;
        }

        private boolean annotation(Annotation a) {
            anns.add(a);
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
            return annotation(a);
        }

        @Override
        public boolean visit(MarkerAnnotation a, ClassScope s) {
            return annotation(a);
        }

        @Override
        public boolean visit(NormalAnnotation a, BlockScope s) {
            return annotation(a);
        }

        @Override
        public boolean visit(NormalAnnotation a, ClassScope s) {
            return annotation(a);
        }

        @Override
        public boolean visit(SingleMemberAnnotation a, BlockScope s) {
            return annotation(a);
        }

        @Override
        public boolean visit(SingleMemberAnnotation a, ClassScope s) {
            return annotation(a);
        }
    }

    private static Collector collect(CompilationUnitDeclaration cu) {
        Collector v = new Collector();
        // a unit with a recovered syntax error skips its whole traverse: walk each type instead
        if (cu.types != null) {
            for (TypeDeclaration td : cu.types) {
                td.traverse(v, cu.scope);
            }
        }
        v.types.sort(Comparator.comparingInt(t -> t.declarationSourceStart));
        addHiddenAnnotations(v);
        v.anns.sort(Comparator.comparingInt(a -> a.sourceStart));
        return v;
    }

    /** The parser hangs a declaration annotation before a primitive type on the type: missed. */
    private static void addHiddenAnnotations(Collector v) {
        Set<Annotation> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(v.anns);
        for (TypeDeclaration td : v.types) {
            addFieldAnnotations(td, known, v.anns);
            addArgumentAnnotations(td, known, v.anns);
        }
    }

    private static void addFieldAnnotations(
            TypeDeclaration td, Set<Annotation> known, List<Annotation> anns) {
        if (td.fields == null) {
            return;
        }
        for (FieldDeclaration f : td.fields) {
            addTypeAnnotations(f.annotations, f.type, known, anns);
        }
    }

    private static void addArgumentAnnotations(
            TypeDeclaration td, Set<Annotation> known, List<Annotation> anns) {
        if (td.methods == null) {
            return;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            for (Argument a : md.arguments == null ? new Argument[0] : md.arguments) {
                addTypeAnnotations(a.annotations, a.type, known, anns);
            }
        }
    }

    /** Every project type's constants, keyed {@code Type.NAME}; one owner for cross-class reads. */
    private static void projectConsts(Map<String, TypeFacts> ctx, Map<String, String> consts) {
        ctx.forEach(
                (type, f) -> f.consts().forEach((k, v) -> consts.putIfAbsent(type + "." + k, v)));
    }

    /** A bare constant imported statically resolves under its own name. */
    private static void staticConsts(
            CompilationUnitDeclaration cu, Map<String, String> consts, Result out) {
        if (cu.imports == null) {
            return;
        }
        for (ImportReference imp : cu.imports) {
            if (!imp.isStatic() || (imp.bits & ASTNode.OnDemand) != 0 || imp.tokens.length < 2) {
                continue;
            }
            int n = imp.tokens.length;
            String type = new String(imp.tokens[n - 2]);
            String member = new String(imp.tokens[n - 1]);
            out.staticTypes.add(type);
            String value = consts.get(type + "." + member);
            if (value != null) {
                consts.putIfAbsent(member, value);
            }
        }
    }

    /** Own constants win over inherited ones. */
    private static Map<TypeDeclaration, List<TypeFacts>> inheritConsts(
            List<TypeDeclaration> types, Map<String, TypeFacts> ctx, Map<String, String> consts) {
        Map<TypeDeclaration, List<TypeFacts>> inherited = new HashMap<>();
        for (TypeDeclaration td : types) {
            List<TypeFacts> up = ancestors(supersOf(td), ctx, new HashSet<>());
            inherited.put(td, up);
            for (int i = up.size() - 1; i >= 0; i--) {
                up.get(i).consts().forEach(consts::putIfAbsent);
            }
        }
        return inherited;
    }

    /** The class-level prefix written earliest in the file, and where. */
    private record FilePrefix(List<String> paths, int at) {
        boolean own() {
            return at != Integer.MAX_VALUE;
        }
    }

    private static FilePrefix filePrefix(
            List<TypeDeclaration> types, Endpoint.Source source, Endpoint endpoint) {
        FilePrefix best = new FilePrefix(List.of(""), Integer.MAX_VALUE);
        for (TypeDeclaration td : types) {
            Optional<Endpoint.Prefix> p = endpoint.prefix(td, source);
            if (p.isPresent() && p.orElseThrow().at() < best.at()) {
                best = new FilePrefix(p.orElseThrow().paths(), p.orElseThrow().at());
            }
        }
        return best;
    }

    private static void recordFacts(
            Result out,
            List<TypeDeclaration> types,
            Endpoint.Source source,
            Map<String, String> consts,
            Endpoint endpoint) {
        for (TypeDeclaration td : types) {
            if (td.name != null && td.name.length > 0) {
                out.facts.put(
                        new String(td.name),
                        new TypeFacts(
                                Literals.consts(td, source.src(), consts),
                                endpoint.prefix(td, source)
                                        .map(Endpoint.Prefix::paths)
                                        .orElse(null),
                                supersOf(td),
                                endpoint.inheritedMethods(td, source)));
            }
            if (!supersOf(td).isEmpty() && endpoint.mapped(td, source.file())) {
                out.inheritCandidate = true;
            }
        }
    }

    /** Inherited method routes by signature; the nearest supertype wins. */
    private static Map<String, List<Endpoint.Inherited>> inheritedRoutes(List<TypeFacts> up) {
        Map<String, List<Endpoint.Inherited>> out = new HashMap<>();
        if (up == null) {
            return out;
        }
        for (TypeFacts f : up) {
            Map<String, List<Endpoint.Inherited>> own = new HashMap<>();
            for (Endpoint.Inherited m : f.methods()) {
                own.computeIfAbsent(m.signature(), k -> new ArrayList<>()).add(m);
            }
            own.forEach(out::putIfAbsent);
        }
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

    private static void addTypeAnnotations(
            Annotation[] own, TypeReference type, Set<Annotation> known, List<Annotation> anns) {
        addNew(own, known, anns);
        if (type == null || type.annotations == null) {
            return;
        }
        for (Annotation[] level : type.annotations) {
            addNew(level, known, anns);
        }
    }

    private static void addNew(Annotation[] found, Set<Annotation> known, List<Annotation> anns) {
        if (found == null) {
            return;
        }
        for (Annotation a : found) {
            if (known.add(a)) {
                anns.add(a);
            }
        }
    }

    private static String ownerName(TypeDeclaration td) {
        StringBuilder b = new StringBuilder(new String(td.name));
        for (TypeDeclaration t = td.enclosingType; t != null; t = t.enclosingType) {
            b.insert(0, new String(t.name) + ".");
        }
        return b.toString();
    }

    /** The classes a listener annotation names as {@code value} or {@code classes}. */
    public static List<String> listenedClasses(Annotation[] anns) {
        List<String> out = new ArrayList<>();
        if (anns == null) {
            return out;
        }
        for (Annotation a : anns) {
            if (LISTENERS.contains(Names.annotationName(a))) {
                listened(a, out);
            }
        }
        return out;
    }

    private static void listened(Annotation a, List<String> out) {
        if (a instanceof SingleMemberAnnotation sm) {
            literals(sm.memberValue, out);
        } else if (a instanceof NormalAnnotation na) {
            for (MemberValuePair p : pairs(na)) {
                String n = new String(p.name);
                if ("value".equals(n) || "classes".equals(n)) {
                    literals(p.value, out);
                }
            }
        }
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

    /**
     * The keys of {@code @Value("${key:d}")}, the string attributes of {@code @Scheduled} and the
     * name/value/prefix of {@code @ConditionalOnProperty}. A {@code "${" + CONST + ":d}"} folds a
     * same-file string constant by name; any other part makes the expression unknown.
     */
    public static List<String> valueKeys(Annotation a, char[] src, Map<String, String> consts) {
        List<String> out = new ArrayList<>();
        String n = Names.annotationName(a);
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

    /**
     * The first timing attribute of a {@code @Scheduled} as written, {@code name=value}; null when
     * it is no literal or folded string constant, or there is no {@code @Scheduled}.
     */
    public static String schedule(Annotation[] anns, char[] src, Map<String, String> consts) {
        if (anns == null) {
            return null;
        }
        for (Annotation a : anns) {
            if ("Scheduled".equals(Names.annotationName(a))) {
                return a instanceof NormalAnnotation na ? firstTiming(na, src, consts) : null;
            }
        }
        return null;
    }

    private static String firstTiming(NormalAnnotation na, char[] src, Map<String, String> consts) {
        for (String attr : SCHEDULE_ATTRS) {
            for (MemberValuePair p : pairs(na)) {
                if (attr.equals(new String(p.name))) {
                    String v = timing(p.value, consts, src);
                    return v == null ? null : attr + "=" + v;
                }
            }
        }
        return null;
    }

    private static String timing(Expression e, Map<String, String> consts, char[] src) {
        String s = Literals.concat(e, consts, src);
        if (s != null) {
            return s;
        }
        if (e instanceof IntLiteral || e instanceof LongLiteral) {
            return new String(src, e.sourceStart, e.sourceEnd - e.sourceStart + 1);
        }
        return null;
    }

    private static MemberValuePair[] pairs(NormalAnnotation na) {
        return na.memberValuePairs == null ? new MemberValuePair[0] : na.memberValuePairs;
    }

    private static void conditionalKeys(
            Annotation a, Map<String, String> consts, char[] src, List<String> out) {
        List<String> names = new ArrayList<>();
        String prefix = "";
        if (a instanceof SingleMemberAnnotation sm) {
            Literals.strings(sm.memberValue, consts, src, names);
        } else if (a instanceof NormalAnnotation na) {
            for (MemberValuePair p : pairs(na)) {
                String pn = new String(p.name);
                if ("prefix".equals(pn)) {
                    prefix = dotted(p.value, consts, src);
                } else if ("name".equals(pn) || "value".equals(pn)) {
                    Literals.strings(p.value, consts, src, names);
                }
            }
        }
        for (String name : names) {
            if (!name.isBlank()) {
                out.add(prefix + name.trim());
            }
        }
    }

    private static String dotted(Expression e, Map<String, String> consts, char[] src) {
        List<String> v = new ArrayList<>();
        Literals.strings(e, consts, src, v);
        return v.isEmpty() || v.get(0).isBlank() ? "" : v.get(0) + ".";
    }

    private static void placeholder(
            Expression e, Map<String, String> consts, char[] src, List<String> out) {
        String raw = Literals.concat(e, consts, src);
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
}
