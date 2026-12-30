package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.FieldMapping;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/** MapStruct mapper annotations: the annotations a stake and the properties a method maps. */
public final class MapStruct {

    private static final String PACKAGE = "org.mapstruct";
    private static final String MAPPER = "Mapper";
    private static final String MAPPING = "Mapping";
    private static final String MAPPINGS = "Mappings";
    private static final String ITERABLE_MAPPING = "IterableMapping";
    private static final String MAP_MAPPING = "MapMapping";
    private static final String INHERIT_INVERSE = "InheritInverseConfiguration";
    private static final String INHERIT_CONFIGURATION = "InheritConfiguration";

    static final String TARGET = "MappingTarget";

    /** Parameters with one of these are handed on or filled, not read. */
    private static final Set<String> NO_SOURCE =
            Set.of(TARGET, "Context", "TargetType", "TargetPropertyName", "SourcePropertyName");

    /** A property read or written by a mapper method. */
    public record PropertyUse(FType owner, FMember member) {}

    /** A parameter a method reads. */
    record Source(Bean mapper, FMethod method, int at) {

        String name() {
            return method.paramNames.get(at);
        }

        Optional<Bean> bean() {
            return mapper.parameter(method, at);
        }
    }

    /** A mapping method and the properties it reads and writes. */
    public record Mapped(FMethod method, List<PropertyUse> uses) {}

    private MapStruct() {}

    /** The property mappings written on a method's annotations, repeatable or wrapped. */
    public static List<FieldMapping> mappings(
            Annotation[] anns, UnaryOperator<String> consts, char[] src) {
        List<FieldMapping> out = new ArrayList<>();
        if (anns == null) {
            return out;
        }
        for (Annotation a : anns) {
            String name = Names.annotationName(a);
            if (MAPPING.equals(name)) {
                addMapping(a, consts, src, out);
            } else if (MAPPINGS.equals(name)) {
                for (Expression e : mappingValues(a)) {
                    if (e instanceof Annotation nested) {
                        addMapping(nested, consts, src, out);
                    }
                }
            }
        }
        return out;
    }

    private static List<Expression> mappingValues(Annotation a) {
        Expression value = null;
        if (a instanceof SingleMemberAnnotation sm) {
            value = sm.memberValue;
        } else if (a instanceof NormalAnnotation na && na.memberValuePairs != null) {
            for (MemberValuePair p : na.memberValuePairs) {
                if ("value".equals(new String(p.name))) {
                    value = p.value;
                }
            }
        }
        List<Expression> out = new ArrayList<>();
        if (value instanceof ArrayInitializer ai && ai.expressions != null) {
            out.addAll(List.of(ai.expressions));
        } else if (value != null) {
            out.add(value);
        }
        return out;
    }

    private static void addMapping(
            Annotation a, UnaryOperator<String> consts, char[] src, List<FieldMapping> out) {
        if (!(a instanceof NormalAnnotation na) || na.memberValuePairs == null) {
            return;
        }
        String source = null;
        String target = null;
        String expression = null;
        String qualified = null;
        String fallback = null;
        boolean ignore = false;
        for (MemberValuePair p : na.memberValuePairs) {
            String name = new String(p.name);
            if ("source".equals(name)) {
                source = Literals.concat(p.value, consts, src);
            } else if ("target".equals(name)) {
                target = Literals.concat(p.value, consts, src);
            } else if ("expression".equals(name)) {
                expression = Literals.concat(p.value, consts, src);
            } else if ("defaultExpression".equals(name)) {
                fallback = Literals.concat(p.value, consts, src);
            } else if ("qualifiedByName".equals(name)) {
                qualified = qualifier(p.value, consts, src);
            } else if ("ignore".equals(name)) {
                ignore = p.value instanceof TrueLiteral;
            }
        }
        if (target != null || source != null || expression != null) {
            out.add(new FieldMapping(source, target, ignore, expression, qualified, fallback));
        }
    }

    private static String qualifier(Expression value, UnaryOperator<String> consts, char[] src) {
        List<String> names = new ArrayList<>();
        Literals.strings(value, consts, src, names);
        return names.stream().filter(n -> !n.isBlank()).findFirst().orElse(null);
    }

    /** Sets the qualifiers a method's collection or map annotation names. */
    public static void elementQualifiers(
            FMethod method, Annotation[] anns, UnaryOperator<String> consts, char[] src) {
        if (anns == null) {
            return;
        }
        for (Annotation a : anns) {
            String annotation = Names.annotationName(a);
            boolean iterable = ITERABLE_MAPPING.equals(annotation);
            if ((!iterable && !MAP_MAPPING.equals(annotation))
                    || !(a instanceof NormalAnnotation na)
                    || na.memberValuePairs == null) {
                continue;
            }
            for (MemberValuePair p : na.memberValuePairs) {
                String name = new String(p.name);
                if (iterable && "qualifiedByName".equals(name)) {
                    method.elementQualifier = qualifier(p.value, consts, src);
                } else if (!iterable && "keyQualifiedByName".equals(name)) {
                    method.keyQualifier = qualifier(p.value, consts, src);
                } else if (!iterable && "valueQualifiedByName".equals(name)) {
                    method.valueQualifier = qualifier(p.value, consts, src);
                }
            }
        }
    }

    /** The Java code of each {@code java(...)} expression and default expression, in order. */
    public static List<String> javaExpressions(List<FieldMapping> mappings) {
        List<String> out = new ArrayList<>();
        for (FieldMapping mapping : mappings) {
            for (String written :
                    new String[] {mapping.expression(), mapping.defaultExpression()}) {
                String code = javaCode(written);
                if (code != null) {
                    out.add(code);
                }
            }
        }
        return out;
    }

    private static String javaCode(String expression) {
        if (expression == null) {
            return null;
        }
        String trimmed = expression.strip();
        if (!trimmed.startsWith("java(") || !trimmed.endsWith(")")) {
            return null;
        }
        return trimmed.substring(5, trimmed.length() - 1);
    }

    /** The method named by {@code @InheritInverseConfiguration}, or null when absent. */
    public static String inheritInverse(
            Annotation[] anns, UnaryOperator<String> consts, char[] src) {
        return inherited(anns, INHERIT_INVERSE, consts, src);
    }

    /** The method named by {@code @InheritConfiguration}, or null when absent. */
    public static String inheritConfiguration(
            Annotation[] anns, UnaryOperator<String> consts, char[] src) {
        return inherited(anns, INHERIT_CONFIGURATION, consts, src);
    }

    private static String inherited(
            Annotation[] anns, String annotation, UnaryOperator<String> consts, char[] src) {
        if (anns == null) {
            return null;
        }
        String name = null;
        for (Annotation a : anns) {
            if (name == null && annotation.equals(Names.annotationName(a))) {
                name = annotationName(a, consts, src);
            }
        }
        return name;
    }

    private static String annotationName(Annotation a, UnaryOperator<String> consts, char[] src) {
        if (!(a instanceof NormalAnnotation na) || na.memberValuePairs == null) {
            return "";
        }
        String name = "";
        for (MemberValuePair p : na.memberValuePairs) {
            if ("name".equals(new String(p.name))) {
                name = Literals.concat(p.value, consts, src);
            }
        }
        return name == null ? "" : name;
    }

    /** Whether the type carries MapStruct's mapper annotation, not one of that name elsewhere. */
    public static boolean mapper(FType type) {
        if (type.annotationLines.containsKey(PACKAGE + "." + MAPPER)) {
            return true;
        }
        String imported = type.file.single.get(MAPPER);
        return type.annotationLines.containsKey(MAPPER)
                && (imported == null
                        ? type.file.demand.contains(PACKAGE)
                        : (PACKAGE + "." + MAPPER).equals(imported));
    }

    /**
     * The methods MapStruct writes for a mapper, inherited ones included, with the properties each
     * reads and writes.
     */
    public static List<Mapped> methods(Bean mapper) {
        List<Mapped> out = new ArrayList<>();
        for (Bean.Declared m : mapper.methods()) {
            if (m.method().isAbstract) {
                out.add(new Mapped(m.method(), uses(m.holder(), m.method())));
            }
        }
        return out;
    }

    private static List<PropertyUse> uses(Bean mapper, FMethod method) {
        Optional<Bean> written = target(mapper, method);
        if (written.isEmpty()) {
            return List.of();
        }
        Bean target = written.orElseThrow();
        List<Source> sources = sources(mapper, method);
        List<PropertyUse> out = new ArrayList<>();
        Set<String> overridden = new HashSet<>();
        List<FMethod> methods = mapper.methods().stream().map(Bean.Declared::method).toList();
        List<FieldMapping> mappings = effectiveMappings(methods, method);
        for (FieldMapping mapping : mappings) {
            addMapping(sources, target, mapping, out, overridden);
        }
        for (Bean spread : spread(sources, mappings)) {
            overridden.addAll(addEqualNames(spread, target, overridden, out));
        }
        for (Source source : sources) {
            source.bean().ifPresent(b -> addEqualNames(b, target, overridden, out));
            // one of several parameters is itself the value of the property it is named like
            if (method.params.size() > 1 && !overridden.contains(source.name())) {
                out.addAll(path(target, source.name()));
            }
        }
        return out;
    }

    /**
     * The mappings a mapper method takes from those it names, its own ones aside.
     *
     * @param methods the methods of the mapper, nearest first
     */
    public static List<FieldMapping> inheritedMappings(List<FMethod> methods, FMethod method) {
        List<FieldMapping> all = effectiveMappings(methods, method);
        return all.subList(method.mappings.size(), all.size());
    }

    /** A method's own mappings, then those its named configuration or inverse give it. */
    static List<FieldMapping> effectiveMappings(List<FMethod> methods, FMethod method) {
        return effectiveMappings(
                methods, method, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static List<FieldMapping> effectiveMappings(
            List<FMethod> methods, FMethod method, Set<FMethod> seen) {
        List<FieldMapping> out = new ArrayList<>(method.mappings);
        if (!seen.add(method)) {
            return out;
        }
        if (method.inheritForward != null && !method.inheritForward.isBlank()) {
            FMethod forward = named(methods, method, method.inheritForward);
            if (forward != null) {
                addForward(effectiveMappings(methods, forward, seen), out);
            }
        }
        if (method.inheritInverse != null && !method.inheritInverse.isBlank()) {
            FMethod forward = named(methods, method, method.inheritInverse);
            if (forward != null) {
                addInverse(method, forward, out);
            }
        }
        return out;
    }

    private static FMethod named(List<FMethod> methods, FMethod method, String name) {
        return methods.stream()
                .filter(f -> f != method && f.name.equals(name))
                .findFirst()
                .orElse(null);
    }

    private static void addForward(List<FieldMapping> forward, List<FieldMapping> out) {
        Set<String> overridden = new HashSet<>();
        for (FieldMapping mapping : out) {
            if (mapping.target() != null) {
                overridden.add(mapping.target());
            }
        }
        for (FieldMapping mapping : forward) {
            if (mapping.target() != null
                    && !mapping.target().isBlank()
                    && overridden.add(mapping.target())) {
                out.add(mapping);
            }
        }
    }

    private static void addInverse(FMethod method, FMethod forward, List<FieldMapping> out) {
        Set<String> overridden = new HashSet<>();
        for (FieldMapping mapping : method.mappings) {
            if (mapping.target() != null) {
                overridden.add(mapping.target());
            }
        }
        for (FieldMapping mapping : forward.mappings) {
            if (invertible(mapping) && !overridden.contains(mapping.source())) {
                out.add(
                        new FieldMapping(
                                mapping.target(), mapping.source(), mapping.ignore(), null));
            }
        }
    }

    private static boolean invertible(FieldMapping mapping) {
        return !mapping.spreads()
                && mapping.source() != null
                && !mapping.source().isBlank()
                && mapping.target() != null;
    }

    /** What the method fills: its target parameter, else the object it returns. */
    static Optional<Bean> target(Bean mapper, FMethod method) {
        for (int i = 0; i < method.params.size(); i++) {
            if (method.paramAnnotations.get(i).containsKey(TARGET)) {
                return mapper.parameter(method, i);
            }
        }
        return mapper.returned(method);
    }

    /** Whether a parameter is mapped from: no target, context or name of what is mapped. */
    static boolean source(FMethod method, int at) {
        return Collections.disjoint(method.paramAnnotations.get(at).keySet(), NO_SOURCE);
    }

    static List<Source> sources(Bean mapper, FMethod method) {
        List<Source> out = new ArrayList<>();
        for (int i = 0; i < method.params.size(); i++) {
            if (source(method, i)) {
                out.add(new Source(mapper, method, i));
            }
        }
        return out;
    }

    /** The sources whose properties {@code target = "."} maps by name, before the parameters'. */
    static List<Bean> spread(List<Source> sources, List<FieldMapping> mappings) {
        return mappings.stream()
                .filter(FieldMapping::spreads)
                .flatMap(m -> at(sources, m.source().trim()).stream())
                .toList();
    }

    /** What a source path leads to: a parameter, or a property of one. */
    private static Optional<Bean> at(List<Source> sources, String dotted) {
        int dot = dotted.indexOf('.');
        String first = (dot < 0 ? dotted : dotted.substring(0, dot)).trim();
        for (Source source : sources) {
            if (source.name().equals(first)) {
                return dot < 0
                        ? source.bean()
                        : source.bean().flatMap(b -> below(b, dotted.substring(dot + 1)));
            }
        }
        return sources.stream()
                .flatMap(s -> s.bean().stream())
                .flatMap(b -> below(b, dotted).stream())
                .findFirst();
    }

    private static Optional<Bean> below(Bean root, String dotted) {
        Optional<Bean> current = Optional.of(root);
        // regex: splits a dotted property path
        for (String part : dotted.split("\\.")) {
            current = current.flatMap(b -> b.property(part.trim())).flatMap(Bean.Property::type);
        }
        return current;
    }

    private static void addMapping(
            List<Source> sources,
            Bean target,
            FieldMapping mapping,
            List<PropertyUse> out,
            Set<String> overridden) {
        if (mapping.target() == null || mapping.target().isBlank()) {
            return;
        }
        overridden.add(mapping.target());
        int dot = mapping.target().indexOf('.');
        if (dot > 0) {
            overridden.add(mapping.target().substring(0, dot));
        }
        if (mapping.ignore()) {
            return;
        }
        if (mapping.source() != null && !mapping.source().isBlank()) {
            out.addAll(read(sources, mapping.source()));
        }
        out.addAll(path(target, mapping.target()));
    }

    /** A source path starts at a parameter's name; that of an only source may be left out. */
    private static List<PropertyUse> read(List<Source> sources, String dotted) {
        if (sources.size() == 1) {
            List<PropertyUse> direct =
                    sources.get(0).bean().map(b -> path(b, dotted)).orElseGet(List::of);
            if (!direct.isEmpty()) {
                return direct;
            }
        }
        int dot = dotted.indexOf('.');
        if (dot < 0) {
            return List.of();
        }
        String parameter = dotted.substring(0, dot).trim();
        return sources.stream()
                .filter(s -> s.name().equals(parameter))
                .flatMap(s -> s.bean().stream())
                .flatMap(b -> path(b, dotted.substring(dot + 1)).stream())
                .toList();
    }

    /** Adds the properties both have, but for the overridden ones, and gives their names. */
    private static Set<String> addEqualNames(
            Bean source, Bean target, Set<String> overridden, List<PropertyUse> out) {
        Set<String> equal = new HashSet<>();
        List<Bean.Property> written = target.fields();
        for (Bean.Property read : source.fields()) {
            String name = read.member().name();
            if (overridden.contains(name)) {
                continue;
            }
            for (Bean.Property w : written) {
                if (w.member().name().equals(name)) {
                    out.add(new PropertyUse(read.owner(), read.member()));
                    out.add(new PropertyUse(w.owner(), w.member()));
                    equal.add(name);
                }
            }
        }
        return equal;
    }

    private static List<PropertyUse> path(Bean root, String dotted) {
        List<PropertyUse> out = new ArrayList<>();
        Optional<Bean> cur = Optional.of(root);
        // regex: splits a dotted property path
        for (String part : dotted.split("\\.")) {
            Optional<Bean.Property> found = cur.flatMap(b -> b.property(part.trim()));
            if (found.isEmpty()) {
                break;
            }
            Bean.Property property = found.orElseThrow();
            if (property.member() != null) {
                out.add(new PropertyUse(property.owner(), property.member()));
            }
            cur = property.type();
        }
        return out;
    }
}
