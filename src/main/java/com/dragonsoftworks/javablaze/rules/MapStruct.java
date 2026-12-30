package com.dragonsoftworks.javablaze.rules;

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
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** MapStruct mapper annotations: the annotations a stake and the properties a method maps. */
public final class MapStruct {

    private static final String MAPPER = "Mapper";
    private static final String MAPPING = "Mapping";
    private static final String MAPPINGS = "Mappings";

    /** A property read or written by a mapper method. */
    public record PropertyUse(FType owner, FMember member) {}

    private record Prop(FMember member, String type) {}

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

    /** Whether the type carries the mapper annotation. */
    public static boolean mapper(FType type) {
        if (type == null) {
            return false;
        }
        if (type.annotations.contains(MAPPER)) {
            return true;
        }
        for (String name : type.annotationLines.keySet()) {
            if (MAPPER.equals(Names.simple(name))) {
                return true;
            }
        }
        return false;
    }

    /** The properties the mapper's method read and write, by its annotations. */
    public static List<PropertyUse> uses(
            FType mapper, FMethod method, Function<String, List<FType>> types) {
        if (!mapper(mapper)
                || method.params.size() != 1
                || method.ret == null
                || "void".equals(method.ret)) {
            return List.of();
        }
        FType source = typeOf(method.params.get(0), types);
        FType target = typeOf(method.ret, types);
        if (source == null || target == null) {
            return List.of();
        }
        List<PropertyUse> out = new ArrayList<>();
        Set<String> overridden = new HashSet<>();
        for (FieldMapping mapping : method.mappings) {
            addMapping(source, target, mapping, types, out, overridden);
        }
        addEqualNames(source, target, overridden, out);
        return out;
    }

    private static void addMapping(
            FType source,
            FType target,
            FieldMapping mapping,
            Function<String, List<FType>> types,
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
            out.addAll(path(source, mapping.source(), types));
        }
        out.addAll(path(target, mapping.target(), types));
    }

    private static void addEqualNames(
            FType source, FType target, Set<String> overridden, List<PropertyUse> out) {
        for (FMember sm : source.members) {
            if (source.statics.contains(sm.name()) || overridden.contains(sm.name())) {
                continue;
            }
            FMember tm = member(target, sm.name());
            if (tm != null && !target.statics.contains(tm.name())) {
                out.add(new PropertyUse(source, sm));
                out.add(new PropertyUse(target, tm));
            }
        }
    }

    private static FMember member(FType type, String name) {
        for (FMember m : type.members) {
            if (m.name().equals(name)) {
                return m;
            }
        }
        return null;
    }

    private static List<PropertyUse> path(
            FType root, String dotted, Function<String, List<FType>> types) {
        List<PropertyUse> out = new ArrayList<>();
        FType cur = root;
        for (String part : dotted.split("\\.")) {
            if (cur == null || part.isBlank()) {
                break;
            }
            Prop prop = property(cur, part.trim());
            if (prop == null) {
                break;
            }
            if (prop.member != null) {
                out.add(new PropertyUse(cur, prop.member));
            }
            cur = typeOf(prop.type, types);
        }
        return out;
    }

    private static FType typeOf(String written, Function<String, List<FType>> types) {
        if (written == null) {
            return null;
        }
        String clean = written.trim();
        int bracket = clean.indexOf('[');
        if (bracket >= 0) {
            clean = clean.substring(0, bracket);
        }
        int angle = clean.indexOf('<');
        if (angle >= 0) {
            clean = clean.substring(0, angle);
        }
        if (clean.isEmpty()) {
            return null;
        }
        List<FType> found = types.apply(clean);
        if (found.isEmpty() && clean.contains(".")) {
            found = types.apply(Names.simple(clean));
        }
        return found.isEmpty() ? null : found.get(0);
    }

    private static Prop property(FType type, String name) {
        for (FMember m : type.members) {
            if (m.name().equals(name)) {
                return new Prop(m, m.type());
            }
        }
        String cap = cap(name);
        for (FMethod m : type.methods) {
            if (m.params.isEmpty() && m.name.equals("get" + cap) && m.ret != null) {
                return new Prop(null, m.ret);
            }
            if (m.params.size() == 1 && m.name.equals("set" + cap)) {
                return new Prop(null, m.params.get(0));
            }
        }
        return null;
    }

    private static String cap(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
