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
import java.util.HashSet;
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

    /** A property read or written by a mapper method. */
    public record PropertyUse(FType owner, FMember member) {}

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
        boolean ignore = false;
        for (MemberValuePair p : na.memberValuePairs) {
            String name = new String(p.name);
            if ("source".equals(name)) {
                source = Literals.concat(p.value, consts, src);
            } else if ("target".equals(name)) {
                target = Literals.concat(p.value, consts, src);
            } else if ("ignore".equals(name)) {
                ignore = p.value instanceof TrueLiteral;
            }
        }
        if (target != null || source != null) {
            out.add(new FieldMapping(source, target, ignore));
        }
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
        if (method.params.size() != 1) {
            return List.of();
        }
        Optional<Bean> source = mapper.parameter(method, 0);
        Optional<Bean> target = mapper.returned(method);
        if (source.isEmpty() || target.isEmpty()) {
            return List.of();
        }
        List<PropertyUse> out = new ArrayList<>();
        Set<String> overridden = new HashSet<>();
        for (FieldMapping mapping : method.mappings) {
            addMapping(source.orElseThrow(), target.orElseThrow(), mapping, out, overridden);
        }
        addEqualNames(source.orElseThrow(), target.orElseThrow(), overridden, out);
        return out;
    }

    private static void addMapping(
            Bean source,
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
            out.addAll(path(source, mapping.source()));
        }
        out.addAll(path(target, mapping.target()));
    }

    private static void addEqualNames(
            Bean source, Bean target, Set<String> overridden, List<PropertyUse> out) {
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
                }
            }
        }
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
