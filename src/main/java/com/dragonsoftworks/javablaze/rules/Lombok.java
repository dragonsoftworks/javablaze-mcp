package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractVariableDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FalseLiteral;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

/** The members Lombok annotations and record components generate, added to a type as facts. */
public record Lombok(FFile file, char[] src, IntUnaryOperator line) {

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

    public static void synthesize(
            TypeDeclaration td, FType t, FFile file, char[] src, IntUnaryOperator line) {
        new Lombok(file, src, line).run(td, t);
    }

    /**
     * Adds the builder methods of inherited {@code @SuperBuilder} fields to each subclass builder.
     */
    public static void inheritSuperBuilders(
            List<FFile> files, Function<FType, List<FType>> ancestry) {
        LombokBuilder.inheritSuperBuilders(files, ancestry);
    }

    void run(TypeDeclaration td, FType t) {
        Set<String> taken = new HashSet<>();
        for (FMethod m : t.methods) {
            taken.add(m.name + "/" + m.params.size());
        }
        collectSingular(td, t);
        // record members and Lombok class-level methods
        record(td, t, taken);
        enumImplicit(td, t, taken);
        classLevel(td, t, taken);
        constructors(td, t);
        LombokBuilder.constructorBuilder(td, t, taken, file, src, line);
        if (td.fields == null) {
            return;
        }
        boolean getter = t.annotations.stream().anyMatch(ALL::contains);
        getter |= t.annotations.contains("Getter");
        boolean setter = t.annotations.contains("Data") || t.annotations.contains("Setter");
        boolean withClass = t.annotations.contains("With");
        for (FieldDeclaration f : td.fields) {
            if (f.type != null && f.name != null && !f.isStatic()) {
                field(td, t, f, getter, setter, taken);
                withField(td, t, f, withClass, taken);
            }
        }
    }

    /** Records the fields that carry {@code @Singular}, with an explicit singular name if any. */
    private void collectSingular(TypeDeclaration td, FType t) {
        if (td.fields == null) {
            return;
        }
        for (FieldDeclaration f : td.fields) {
            if (f.type == null || f.name == null || f.isStatic()) {
                continue;
            }
            if (!Names.annotationNames(f.annotations).contains("Singular")) {
                continue;
            }
            String explicit = text(src, f.annotations, "Singular", "value");
            t.lombokSingular.put(new String(f.name), explicit == null ? "" : explicit);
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
            withField(td, t, rc, t.annotations.contains("With"), taken);
        }
    }

    private void classLevel(TypeDeclaration td, FType t, Set<String> taken) {
        int nameLine = line.applyAsInt(td.sourceStart);
        boolean value = t.annotations.contains("Value");
        boolean data = t.annotations.contains("Data");
        if (t.annotations.stream().anyMatch(BUILDERS::contains)) {
            LombokBuilder.classBuilder(td, t, taken, file, src, line);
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

    private int annotationLine(TypeDeclaration td, Annotation[] written, Set<String> names) {
        for (Annotation a : written) {
            if (names.contains(Names.annotationName(a))) {
                return line.applyAsInt(a.sourceStart);
            }
        }
        return line.applyAsInt(td.sourceStart);
    }

    /** The boolean an annotation writes for an attribute; null when it writes none. */
    static Boolean flag(Annotation[] written, String annotation, String attribute) {
        if (written == null) {
            return null;
        }
        for (Annotation a : written) {
            Boolean found = flag(a, annotation, attribute);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Boolean flag(Annotation a, String annotation, String attribute) {
        if (!annotation.equals(Names.annotationName(a)) || a.memberValuePairs() == null) {
            return null;
        }
        for (MemberValuePair p : a.memberValuePairs()) {
            if (attribute.equals(new String(p.name))
                    && (p.value instanceof TrueLiteral || p.value instanceof FalseLiteral)) {
                return p.value instanceof TrueLiteral;
            }
        }
        return null;
    }

    /** A string attribute of an annotation, as a literal or a same-file constant. */
    static String text(char[] src, Annotation[] written, String annotation, String attribute) {
        if (written == null) {
            return null;
        }
        for (Annotation a : written) {
            if (!annotation.equals(Names.annotationName(a))) {
                continue;
            }
            String found = text(src, a, attribute);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String text(char[] src, Annotation a, String attribute) {
        if (a instanceof SingleMemberAnnotation sm) {
            return "value".equals(attribute)
                    ? Literals.concat(sm.memberValue, k -> null, src)
                    : null;
        }
        if (!(a instanceof NormalAnnotation na) || na.memberValuePairs == null) {
            return null;
        }
        for (MemberValuePair p : na.memberValuePairs) {
            if (attribute.equals(new String(p.name))) {
                return Literals.concat(p.value, k -> null, src);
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

    private void withField(
            TypeDeclaration td,
            FType t,
            AbstractVariableDeclaration f,
            boolean withClass,
            Set<String> taken) {
        boolean asked = withClass || Names.annotationNames(f.annotations).contains("With");
        if (!asked || withNone(f.annotations)) {
            return;
        }
        String name = new String(f.name);
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        FMethod m = accessor(t, f, "with" + cap, List.of(simpleType(f.type)), t.simple, taken);
        if (m != null) {
            m.retArgs = List.copyOf(Names.typeParams(td.typeParameters).keySet());
        }
    }

    /** The annotation element that turns an inherited or field-level generation off. */
    private static boolean withNone(Annotation[] anns) {
        for (Annotation a : anns == null ? new Annotation[0] : anns) {
            if ("With".equals(Names.annotationName(a)) && withNoneValue(a)) {
                return true;
            }
        }
        return false;
    }

    private static boolean withNoneValue(Annotation a) {
        if (a instanceof SingleMemberAnnotation sm) {
            return isNone(sm.memberValue);
        }
        if (!(a instanceof NormalAnnotation na) || na.memberValuePairs == null) {
            return false;
        }
        for (MemberValuePair p : na.memberValuePairs) {
            if ("value".equals(new String(p.name)) && isNone(p.value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNone(Expression e) {
        if (e instanceof QualifiedNameReference q && q.tokens != null && q.tokens.length > 0) {
            return "NONE".equals(new String(q.tokens[q.tokens.length - 1]));
        }
        return e instanceof SingleNameReference s && "NONE".equals(new String(s.token));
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
            AbstractVariableDeclaration f,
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
        return synth(file, t, name, params, ret, line, taken);
    }

    static FMethod synth(
            FFile file,
            FType t,
            String name,
            List<String> params,
            String ret,
            int line,
            Set<String> taken) {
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
