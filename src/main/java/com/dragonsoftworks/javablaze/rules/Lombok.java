package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FalseLiteral;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/** The members Lombok annotations and record components generate, added to a type as facts. */
public record Lombok(FFile file, IntUnaryOperator line) {

    private static final Set<String> ALL = Set.of("Data", "Value");

    private static final Set<String> CONSTRUCTORS =
            Set.of("NoArgsConstructor", "RequiredArgsConstructor", "AllArgsConstructor");

    /**
     * Adds Lombok and record members to the type; {@code line} maps a source offset to its line.
     */
    private static final Set<String> BUILDERS = Set.of("Builder", "SuperBuilder");

    /** The annotations that add a {@code log} field. */
    private static final Set<String> LOGGED =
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

    public static void synthesize(TypeDeclaration td, FType t, FFile file, IntUnaryOperator line) {
        new Lombok(file, line).run(td, t);
    }

    void run(TypeDeclaration td, FType t) {
        Set<String> taken = new HashSet<>();
        for (FMethod m : t.methods) {
            taken.add(m.name + "/" + m.params.size());
        }
        // record members and Lombok class-level methods
        record(td, t, taken);
        enumImplicit(td, t, taken);
        classLevel(td, t, taken);
        constructors(td, t);
        constructorBuilder(td, t, taken);
        if (td.fields == null) {
            return;
        }
        boolean getter = t.annotations.stream().anyMatch(ALL::contains);
        getter |= t.annotations.contains("Getter");
        boolean setter = t.annotations.contains("Data") || t.annotations.contains("Setter");
        for (FieldDeclaration f : td.fields) {
            if (f.type != null && f.name != null && !f.isStatic()) {
                field(td, t, f, getter, setter, taken);
            }
        }
    }

    /** The constructors Lombok writes, in place of the default one. */
    private void constructors(TypeDeclaration td, FType t) {
        if (TypeDeclaration.kind(td.modifiers) == TypeDeclaration.RECORD_DECL) {
            return;
        }
        boolean asked = t.annotations.stream().anyMatch(CONSTRUCTORS::contains);
        boolean written = t.methods.stream().anyMatch(m -> "<init>".equals(m.name) && !m.implicit);
        boolean byDefault = !asked && !written && t.annotations.stream().anyMatch(ALL::contains);
        if (!asked && !byDefault) {
            return;
        }
        t.methods.removeIf(m -> "<init>".equals(m.name) && m.implicit);
        if (t.annotations.contains("NoArgsConstructor")) {
            constructor(t, List.of());
        }
        if (t.annotations.contains("RequiredArgsConstructor")
                || (byDefault && !t.annotations.contains("Value"))) {
            constructor(t, fields(td, t, true));
        }
        if (t.annotations.contains("AllArgsConstructor")
                || (byDefault && t.annotations.contains("Value"))) {
            constructor(t, fields(td, t, false));
        }
    }

    /**
     * The fields a constructor takes: those without a value, and for a required one only the final
     * or non-null.
     */
    private static List<FieldDeclaration> fields(TypeDeclaration td, FType t, boolean required) {
        List<FieldDeclaration> out = new ArrayList<>();
        for (FieldDeclaration f : td.fields == null ? new FieldDeclaration[0] : td.fields) {
            if (f.type == null || f.name == null || f.isStatic()) {
                continue;
            }
            boolean fin =
                    (f.modifiers & ClassFileConstants.AccFinal) != 0
                            || t.annotations.contains("Value");
            boolean open = f.initialization == null;
            boolean must =
                    open && (fin || Names.annotationNames(f.annotations).contains("NonNull"));
            if (required ? must : open || !fin) {
                out.add(f);
            }
        }
        return out;
    }

    private void constructor(FType t, List<FieldDeclaration> from) {
        List<String> params = from.stream().map(f -> simpleType(f.type)).toList();
        if (t.methods.stream().anyMatch(m -> "<init>".equals(m.name) && m.params.equals(params))) {
            return;
        }
        FMethod m = new FMethod();
        m.owner = t;
        m.name = "<init>";
        m.params.addAll(params);
        from.forEach(f -> m.paramArgs.add(Names.typeArgs(f.type)));
        m.line = t.line;
        m.firstLine = t.line;
        m.lastLine = t.line;
        m.implicit = true;
        m.ctx = new Ctx(file, t, m);
        t.methods.add(m);
    }

    private static String simpleType(TypeReference type) {
        return Names.dimensionedName(type, false);
    }

    /** The static values() and valueOf(String) every enum has, owned by the enum type. */
    private void enumImplicit(TypeDeclaration td, FType t, Set<String> taken) {
        if (TypeDeclaration.kind(td.modifiers) != TypeDeclaration.ENUM_DECL) {
            return;
        }
        int nameLine = line.applyAsInt(td.sourceStart);
        FMethod values = synth(t, "values", List.of(), t.simple + "[]", nameLine, taken);
        FMethod valueOf = synth(t, "valueOf", List.of("String"), t.simple, nameLine, taken);
        for (FMethod m : new FMethod[] {values, valueOf}) {
            if (m != null) {
                m.isStatic = true;
                m.access = Access.PUBLIC;
            }
        }
    }

    private void record(TypeDeclaration td, FType t, Set<String> taken) {
        if (td.recordComponents == null) {
            return;
        }
        for (RecordComponent rc : td.recordComponents) {
            String name = new String(rc.name);
            String ty = Names.written(rc.type);
            int at = line.applyAsInt(rc.sourceStart);
            t.addMember(
                    name,
                    ty,
                    at,
                    Names.typeArgs(rc.type),
                    line.applyAsInt(rc.declarationSourceStart),
                    line.applyAsInt(rc.declarationSourceEnd));
            FMethod acc = synth(t, name, List.of(), ty, line.applyAsInt(rc.sourceStart), taken);
            if (acc != null) {
                acc.recordAccessor = true;
                acc.access = Access.PUBLIC;
                acc.retArgs = Names.typeArgs(rc.type);
            }
        }
    }

    private void classLevel(TypeDeclaration td, FType t, Set<String> taken) {
        int nameLine = line.applyAsInt(td.sourceStart);
        boolean value = t.annotations.contains("Value");
        boolean data = t.annotations.contains("Data");
        if (t.annotations.stream().anyMatch(BUILDERS::contains)) {
            FType b = builder(td, t, taken, nameLine, td.annotations);
            if (b != null) {
                fieldMethods(td, b);
            }
        }
        if (t.member("log") == null && t.annotations.stream().anyMatch(LOGGED::contains)) {
            int at = annotationLine(td, td.annotations, LOGGED);
            t.addMember("log", "Logger", at, List.of(), at, at);
        }
        if (data || value || t.annotations.contains("ToString")) {
            synth(t, "toString", List.of(), "String", nameLine, taken);
        }
        if (data || value || t.annotations.contains("EqualsAndHashCode")) {
            synth(t, "equals", List.of("Object"), "boolean", nameLine, taken);
            synth(t, "hashCode", List.of(), "int", nameLine, taken);
        }
    }

    /** A {@code @Builder} on a constructor: the builder has a method per parameter of it. */
    private void constructorBuilder(TypeDeclaration td, FType t, Set<String> taken) {
        if (td.methods == null || t.annotations.stream().anyMatch(BUILDERS::contains)) {
            return;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            if (md instanceof ConstructorDeclaration
                    && Names.annotationNames(md.annotations).contains("Builder")) {
                int nameLine = line.applyAsInt(md.sourceStart);
                FType b = builder(td, t, taken, nameLine, md.annotations);
                if (b != null) {
                    parameterMethods(td, md, b, constructorAt(t, nameLine));
                }
                return;
            }
        }
    }

    private static FMethod constructorAt(FType t, int nameLine) {
        return t.methods.stream()
                .filter(m -> "<init>".equals(m.name) && m.line == nameLine)
                .findFirst()
                .orElseThrow();
    }

    private void parameterMethods(
            TypeDeclaration td, AbstractMethodDeclaration md, FType b, FMethod constructor) {
        Set<String> bt = new HashSet<>();
        // a compact constructor writes no parameters: they are the components of the record
        if (md.arguments == null && !constructor.params.isEmpty()) {
            componentMethods(td, b, bt);
        }
        if (md.arguments != null) {
            for (Argument a : md.arguments) {
                builderMethod(b, new String(a.name), simpleType(a.type), bt);
            }
        }
        constructor.builtBy = synth(b, "build", List.of(), b.outer.simple, b.line, bt);
    }

    /**
     * The static builder(), and the nested XBuilder type the caller fills; null when the type
     * declares it.
     */
    private FType builder(
            TypeDeclaration td, FType t, Set<String> taken, int nameLine, Annotation[] written) {
        String bn = t.simple + "Builder";
        FMethod entry = synth(t, "builder", List.of(), bn, nameLine, taken);
        if (entry != null) {
            entry.isStatic = true;
        }
        if (td.memberTypes != null) {
            for (TypeDeclaration m : td.memberTypes) {
                if (bn.equals(new String(m.name))) {
                    return null;
                }
            }
        }
        FType b = new FType();
        b.simple = bn;
        b.synthetic = true;
        b.outer = t;
        b.file = file;
        b.fqn = t.fqn + "." + bn;
        b.line = annotationLine(td, written, BUILDERS);
        b.firstLine = t.firstLine;
        b.lastLine = t.lastLine;
        file.types.add(b);
        if (toBuilder(written)) {
            synth(t, "toBuilder", List.of(), bn, nameLine, taken);
        }
        return b;
    }

    private int annotationLine(TypeDeclaration td, Annotation[] written, Set<String> names) {
        for (Annotation a : written) {
            if (names.contains(Names.annotationName(a))) {
                return line.applyAsInt(a.sourceStart);
            }
        }
        return line.applyAsInt(td.sourceStart);
    }

    private void builderMethod(FType b, String field, String type, Set<String> taken) {
        FMethod made = synth(b, field, List.of(type), b.simple, b.line, taken);
        if (made != null) {
            made.lombokField = field;
        }
    }

    private void fieldMethods(TypeDeclaration td, FType b) {
        Set<String> bt = new HashSet<>();
        if (td.fields != null) {
            for (FieldDeclaration f : td.fields) {
                if (f.type == null || f.name == null || f.isStatic()) {
                    continue;
                }
                builderMethod(b, new String(f.name), simpleType(f.type), bt);
            }
        }
        componentMethods(td, b, bt);
        synth(b, "build", List.of(), b.outer.simple, b.line, bt);
    }

    private void componentMethods(TypeDeclaration td, FType b, Set<String> taken) {
        if (td.recordComponents != null) {
            for (RecordComponent rc : td.recordComponents) {
                builderMethod(b, new String(rc.name), simpleType(rc.type), taken);
            }
        }
    }

    private static boolean toBuilder(Annotation[] written) {
        return Boolean.TRUE.equals(flag(written, "Builder", "toBuilder"));
    }

    /** The boolean an annotation writes for an attribute; null when it writes none. */
    private static Boolean flag(Annotation[] written, String annotation, String attribute) {
        if (written == null) {
            return null;
        }
        for (Annotation a : written) {
            if (!annotation.equals(Names.annotationName(a)) || a.memberValuePairs() == null) {
                continue;
            }
            for (MemberValuePair p : a.memberValuePairs()) {
                if (attribute.equals(new String(p.name))
                        && (p.value instanceof TrueLiteral || p.value instanceof FalseLiteral)) {
                    return p.value instanceof TrueLiteral;
                }
            }
        }
        return null;
    }

    private void field(
            TypeDeclaration td,
            FType t,
            FieldDeclaration f,
            boolean getter,
            boolean setter,
            Set<String> taken) {
        Set<String> fa = new LinkedHashSet<>(Names.annotationNames(f.annotations));
        String name = new String(f.name);
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        boolean bool = "boolean".equals(Names.typeName(f.type)) && f.type.dimensions() == 0;
        // regex: tests a field name for the boolean getter prefix, not code text
        boolean isStyle = bool && name.matches("is[A-Z].*");
        boolean fin = (f.modifiers & ClassFileConstants.AccFinal) != 0;
        // the field's own @Accessors stands in place of the class one
        Annotation[] style = fa.contains("Accessors") ? f.annotations : td.annotations;
        boolean fluent = Boolean.TRUE.equals(flag(style, "Accessors", "fluent"));
        if (getter || fa.contains("Getter")) {
            String get = getterName(name, cap, bool, isStyle, fluent);
            accessor(t, f, get, List.of(), Names.written(f.type), taken);
        }
        if ((setter || fa.contains("Setter")) && !fin) {
            String set = fluent ? name : "set" + (isStyle ? name.substring(2) : cap);
            setter(td, t, f, set, chained(style, fluent), taken);
        }
    }

    private static String getterName(
            String name, String cap, boolean bool, boolean isStyle, boolean fluent) {
        if (fluent) {
            return name;
        }
        if (!bool) {
            return "get" + cap;
        }
        return isStyle ? name : "is" + cap;
    }

    /** Fluent setters chain unless {@code chain = false} is written. */
    private static boolean chained(Annotation[] style, boolean fluent) {
        Boolean chain = flag(style, "Accessors", "chain");
        return chain == null ? fluent : chain;
    }

    /** A setter returns nothing, or the class it is on when chained. */
    private void setter(
            TypeDeclaration td,
            FType t,
            FieldDeclaration f,
            String mname,
            boolean chained,
            Set<String> taken) {
        FMethod m = accessor(t, f, mname, List.of(simpleType(f.type)), null, taken);
        if (m != null && chained) {
            m.ret = t.simple;
            m.retArgs = List.copyOf(Names.typeParams(td.typeParameters).keySet());
        }
    }

    /** A Lombok accessor of a field: its method, and the field it reads or writes. */
    private FMethod accessor(
            FType t,
            FieldDeclaration f,
            String mname,
            List<String> params,
            String ret,
            Set<String> taken) {
        FMethod m = synth(t, mname, params, ret, line.applyAsInt(f.sourceStart), taken);
        if (m != null) {
            m.lombokField = new String(f.name);
            if (ret != null) {
                m.retArgs = Names.typeArgs(f.type);
            }
            if (!params.isEmpty()) {
                m.paramArgs.add(Names.typeArgs(f.type));
            }
        }
        return m;
    }

    FMethod synth(
            FType t, String name, List<String> params, String ret, int line, Set<String> taken) {
        if (!taken.add(name + "/" + params.size())) {
            return null;
        }
        FMethod m = new FMethod();
        m.owner = t;
        m.name = name;
        m.params.addAll(params);
        m.ret = ret;
        m.line = line;
        m.ctx = new Ctx(file, t, m);
        t.methods.add(m);
        return m;
    }
}
