/*
 * Spike: fast by-name first tier.
 * NOTICE: Spring rules ported from codegraph (https://github.com/colbymchenry/codegraph), MIT License,
 * Copyright (c) 2026 Colby Mchenry. resolution/frameworks/java.js (routes, @Value, @ConfigurationProperties,
 * detection) re-implemented on the JDT compiler AST instead of regexes over the source text.
 */
package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.IntLiteral;
import org.eclipse.jdt.internal.compiler.ast.LongLiteral;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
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

        /** The broker listener detail of each type, by owner name. */
        public final Map<String, String> channels = new HashMap<>();

        /** The listener and background annotations of each method, by key. */
        public final Map<String, List<FMethod.Run>> runs = new HashMap<>();

        /** A listener or schedule annotation names a constant not resolved yet. */
        boolean detailRef;
    }

    /**
     * What a type hands to its subtypes: its string constants, prefix and inherited method routes.
     */
    public record TypeFacts(
            Map<String, String> consts,
            List<String> prefix,
            List<String> supers,
            List<Endpoint.Inherited> methods) {}

    /** The facts of every type declared once in the project, by full name. */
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
        if (r.inheritCandidate || (r.qualifiedRef || r.constRef || r.detailRef) && !ctx.isEmpty()) {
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

    static List<String> supersOf(TypeDeclaration td) {
        List<String> out = new ArrayList<>();
        if (td.superclass != null) {
            out.add(Names.typePath(td.superclass));
        }
        if (td.superInterfaces != null) {
            for (TypeReference t : td.superInterfaces) {
                out.add(Names.typePath(t));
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

    /** CDI observer annotations: they sit on the event parameter. */
    public static final Set<String> OBSERVES = Set.of("Observes", "ObservesAsync");

    /** Listener annotations that run on their own, by simple name. */
    public static final Set<String> LISTENERS =
            union(
                    Names.words(
                            "EventListener TransactionalEventListener ApplicationModuleListener "
                                    + "KafkaListener RabbitListener "
                                    + "JmsListener SqsListener"),
                    OBSERVES);

    /** The method annotation of a class listener, to the class annotation it serves. */
    public static final Map<String, String> HANDLERS =
            Map.of("KafkaHandler", "KafkaListener", "RabbitHandler", "RabbitListener");

    /** The attributes of a broker listener that name what it consumes. */
    static final List<String> CHANNEL_ATTRS = List.of("topics", "topicPattern", "queues");

    /** The background annotation that has a timing; entry_points groups it apart. */
    public static final Set<String> SCHEDULED = Set.of("Scheduled", "Schedule");

    /**
     * Annotations that run a method on their own without an event: schedules and bean lifecycle.
     */
    public static final Set<String> BACKGROUND =
            union(SCHEDULED, Set.of("PostConstruct", "PreDestroy"));

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new HashSet<>(a);
        out.addAll(b);
        return Set.copyOf(out);
    }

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

    // regex: one ${key} or ${key:default} placeholder in a string value
    private static final Pattern VALUE_KEY = Pattern.compile("\\$\\{([^}:]+)(?::[^}]*)?\\}");

    /** Annotations that name a bean on its class. */
    public static final Set<String> BEAN_NAMERS =
            Names.words(
                    "Component Service Repository Controller RestController Configuration Named "
                            + "ManagedBean");

    /** The method annotation that declares a bean. */
    public static final Set<String> BEAN_METHODS = Set.of("Bean");

    /** The annotation that marks a bean as the primary candidate by type. */
    public static final String PRIMARY = "Primary";

    /** Annotations that pick a bean by name on an injected field. */
    public static final Set<String> WIRE_NAMERS = Set.of("Resource", "Qualifier", "Named");

    /** Annotations that ask for a bean on a field. */
    public static final Set<String> INJECTORS = Set.of("Autowired", "Inject", "Resource");

    private SpringRules() {}

    /** The explicit or default bean name of a stereotype on a class; null when it names none. */
    public static String beanName(Annotation[] anns, char[] src, String simple) {
        String written = writtenName(anns, BEAN_NAMERS, src);
        if (written != null) {
            return written;
        }
        boolean bean =
                anns != null
                        && Arrays.stream(anns)
                                .map(Names::annotationName)
                                .anyMatch(n -> n != null && BEAN_NAMERS.contains(n));
        if (!bean || simple == null || simple.isEmpty()) {
            return null;
        }
        // Spring keeps a name that starts with two capitals: URLSender
        boolean capitals = simple.length() > 1 && Character.isUpperCase(simple.charAt(1));
        return capitals && Character.isUpperCase(simple.charAt(0))
                ? simple
                : Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }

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
            IntUnaryOperator line,
            Map<String, TypeFacts> ctx,
            Endpoint endpoint) {
        Result out = new Result();
        UnitDeclarations found = UnitDeclarations.of(cu);
        List<TypeDeclaration> types = found.types;
        SpringConstants consts = new SpringConstants(cu, file, types, ctx);
        Map<TypeDeclaration, List<TypeFacts>> inherited = inheritedFacts(types, ctx, consts);
        consts.resolveAll(src);
        out.staticTypes.addAll(consts.staticTypes);
        for (TypeDeclaration td : types) {
            if (consts.pending(td, src)) {
                out.constRef = true;
            }
        }
        out.qualifiedRef =
                found.anns.stream().anyMatch(a -> QUALIFIED.matcher(text(src, a)).find());
        out.springMarker =
                found.anns.stream()
                        .map(Names::annotationName)
                        .anyMatch(n -> n != null && MARKERS.contains(n));
        Function<TypeDeclaration, Endpoint.Source> sources =
                td -> new Endpoint.Source(file, name -> consts.resolve(td, name), src, path, line);
        recordFacts(out, types, consts, sources, endpoint);
        SpringDetails.apply(out, types, src, line, consts);
        Set<String> seen = new LinkedHashSet<>();
        for (TypeDeclaration td : types) {
            Endpoint.Source source = sources.apply(td);
            List<String> prefixes =
                    endpoint.prefix(td, source)
                            .map(Endpoint.Prefix::paths)
                            .orElseGet(() -> prefixFor(inherited.get(td)));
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

    private static Map<TypeDeclaration, List<TypeFacts>> inheritedFacts(
            List<TypeDeclaration> types, Map<String, TypeFacts> ctx, SpringConstants consts) {
        Map<TypeDeclaration, List<TypeFacts>> inherited = new HashMap<>();
        for (TypeDeclaration td : types) {
            inherited.put(td, ancestors(consts.superFqns(td), ctx, new HashSet<>()));
        }
        return inherited;
    }

    private static void recordFacts(
            Result out,
            List<TypeDeclaration> types,
            SpringConstants consts,
            Function<TypeDeclaration, Endpoint.Source> sources,
            Endpoint endpoint) {
        for (TypeDeclaration td : types) {
            Endpoint.Source source = sources.apply(td);
            if (td.name != null && td.name.length > 0) {
                out.facts.put(
                        consts.fqn(td),
                        new TypeFacts(
                                consts.own.get(td),
                                endpoint.prefix(td, source)
                                        .map(Endpoint.Prefix::paths)
                                        .orElse(null),
                                consts.superFqns(td),
                                endpoint.inheritedMethods(td, source)));
            }
            if (!consts.superFqns(td).isEmpty() && endpoint.mapped(td, source.file())) {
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

    private static List<String> prefixFor(List<TypeFacts> up) {
        for (TypeFacts f : up) {
            if (f.prefix() != null) {
                return f.prefix();
            }
        }
        return List.of("");
    }

    /** The key of a method's annotation details in {@code Result.runs}. */
    public static String detailKey(String owner, String selector, int line) {
        return owner + "#" + selector + "@" + line;
    }

    static String ownerName(TypeDeclaration td) {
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
    public static List<String> valueKeys(Annotation a, char[] src, UnaryOperator<String> consts) {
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

    /** The literal of a {@code @Value} annotation, else null. */
    public static String valueLiteral(Annotation[] anns, char[] src) {
        if (anns == null) {
            return null;
        }
        for (Annotation a : anns) {
            if ("Value".equals(Names.annotationName(a))) {
                String literal = Literals.literal(valueMember(a), src);
                if (literal != null) {
                    return literal;
                }
            }
        }
        return null;
    }

    private static Expression valueMember(Annotation a) {
        if (a instanceof SingleMemberAnnotation sm) {
            return sm.memberValue;
        }
        if (a instanceof NormalAnnotation na) {
            for (MemberValuePair p : pairs(na)) {
                if ("value".equals(new String(p.name))) {
                    return p.value;
                }
            }
        }
        return null;
    }

    /**
     * The listener and background annotations as written, those inside {@code @Schedules} too. A
     * timing is the first timing attribute, {@code name=value}; null when it is no literal or
     * folded string constant.
     */
    public static List<FMethod.Run> runs(
            Annotation[] anns, char[] src, UnaryOperator<String> consts, IntUnaryOperator line) {
        List<FMethod.Run> out = new ArrayList<>();
        for (Annotation a : unpacked(anns)) {
            String name = Names.annotationName(a);
            if (LISTENERS.contains(name) || BACKGROUND.contains(name)) {
                String timing =
                        "Scheduled".equals(name) && a instanceof NormalAnnotation na
                                ? firstTiming(na, src, consts)
                                : null;
                out.add(new FMethod.Run(name, line.applyAsInt(a.sourceStart), timing));
            }
        }
        return out;
    }

    /** The annotations, each {@code @Schedules} replaced by its members. */
    private static List<Annotation> unpacked(Annotation[] anns) {
        List<Annotation> out = new ArrayList<>();
        for (Annotation a : anns == null ? new Annotation[0] : anns) {
            if ("Schedules".equals(Names.annotationName(a))) {
                for (MemberValuePair p : a.memberValuePairs()) {
                    addAnnotationValues(p.value, out);
                }
            } else {
                out.add(a);
            }
        }
        return out;
    }

    private static void addAnnotationValues(Expression e, List<Annotation> out) {
        if (e instanceof ArrayInitializer ai && ai.expressions != null) {
            for (Expression x : ai.expressions) {
                addAnnotationValues(x, out);
            }
        } else if (e instanceof Annotation a) {
            out.add(a);
        }
    }

    /** What the class-level broker listener consumes, {@code name=value}; null when unread. */
    public static String channel(Annotation[] anns, char[] src, UnaryOperator<String> consts) {
        if (anns == null) {
            return null;
        }
        for (Annotation a : anns) {
            if (HANDLERS.containsValue(Names.annotationName(a))
                    && a instanceof NormalAnnotation na) {
                return firstChannel(na, src, consts);
            }
        }
        return null;
    }

    private static String firstChannel(
            NormalAnnotation na, char[] src, UnaryOperator<String> consts) {
        for (MemberValuePair p : pairs(na)) {
            String name = new String(p.name);
            String v = CHANNEL_ATTRS.contains(name) ? joined(p.value, consts, src) : null;
            if (v != null) {
                return name + "=" + v;
            }
        }
        return null;
    }

    /** A literal or an array of literals, comma-separated; null when any part is unknown. */
    private static String joined(Expression e, UnaryOperator<String> consts, char[] src) {
        if (!(e instanceof ArrayInitializer ai)) {
            return Literals.concat(e, consts, src);
        }
        List<String> out = new ArrayList<>();
        for (Expression x : ai.expressions == null ? new Expression[0] : ai.expressions) {
            String v = Literals.concat(x, consts, src);
            if (v == null) {
                return null;
            }
            out.add(v);
        }
        return out.isEmpty() ? null : String.join(",", out);
    }

    private static String firstTiming(
            NormalAnnotation na, char[] src, UnaryOperator<String> consts) {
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

    private static String timing(Expression e, UnaryOperator<String> consts, char[] src) {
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
            Annotation a, UnaryOperator<String> consts, char[] src, List<String> out) {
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

    private static String dotted(Expression e, UnaryOperator<String> consts, char[] src) {
        List<String> v = new ArrayList<>();
        Literals.strings(e, consts, src, v);
        return v.isEmpty() || v.get(0).isBlank() ? "" : v.get(0) + ".";
    }

    private static void placeholder(
            Expression e, UnaryOperator<String> consts, char[] src, List<String> out) {
        String raw = Literals.concat(e, consts, src);
        if (raw == null) {
            return;
        }
        // regex: every ${key[:default]} placeholder in the folded string
        Matcher m = VALUE_KEY.matcher(raw);
        while (m.find()) {
            String key = m.group(1).trim();
            if (!key.isEmpty() && !out.contains(key)) {
                out.add(key);
            }
        }
    }
}
