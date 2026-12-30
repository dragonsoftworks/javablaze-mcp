package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;
import com.dragonsoftworks.javablaze.rules.support.Singulars;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

/** The builders Lombok writes for classes, constructors, methods and super builders. */
record LombokBuilder(FFile file, char[] src, IntUnaryOperator line) {

    private static final Set<String> BUILDERS = Set.of("Builder", "SuperBuilder");

    private record FieldSpec(
            String name, String type, List<String> args, boolean singular, String explicit) {}

    static void classBuilder(
            TypeDeclaration td,
            FType t,
            Set<String> taken,
            FFile file,
            char[] src,
            IntUnaryOperator line) {
        new LombokBuilder(file, src, line).classBuilder(td, t, taken);
    }

    static void constructorBuilder(
            TypeDeclaration td,
            FType t,
            Set<String> taken,
            FFile file,
            char[] src,
            IntUnaryOperator line) {
        new LombokBuilder(file, src, line).constructorBuilder(td, t, taken);
    }

    private void classBuilder(TypeDeclaration td, FType t, Set<String> taken) {
        t.lombokSetterPrefix = setterPrefix(td.annotations);
        int nameLine = line.applyAsInt(td.sourceStart);
        FType b = builder(td, t, taken, nameLine, td.annotations, t.simple, true);
        if (b != null) {
            t.lombokBuilder = b;
            fieldMethods(td, t, b);
        }
    }

    /** A {@code @Builder} on a constructor or static method: a builder by its parameters. */
    private void constructorBuilder(TypeDeclaration td, FType t, Set<String> taken) {
        if (td.methods == null || t.annotations.stream().anyMatch(BUILDERS::contains)) {
            return;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            if (!Names.annotationNames(md.annotations).contains("Builder")) {
                continue;
            }
            buildMethodOrConstructor(td, t, md, taken);
        }
    }

    private void buildMethodOrConstructor(
            TypeDeclaration td, FType t, AbstractMethodDeclaration md, Set<String> taken) {
        int nameLine = line.applyAsInt(md.sourceStart);
        if (md instanceof ConstructorDeclaration) {
            FType b = builder(td, t, taken, nameLine, md.annotations, t.simple, true);
            if (b != null) {
                FMethod built = constructorAt(t, nameLine);
                parameterMethods(td, md, b, built, setterPrefix(md.annotations), b.outer.simple);
            }
            return;
        }
        if (md instanceof MethodDeclaration method) {
            methodBuilder(td, t, method, taken, nameLine);
        }
    }

    private void methodBuilder(
            TypeDeclaration td, FType t, MethodDeclaration md, Set<String> taken, int nameLine) {
        if (md.returnType == null || md.selector == null) {
            return;
        }
        String resultType = simpleType(md.returnType);
        FType b =
                builder(
                        td,
                        t,
                        taken,
                        nameLine,
                        md.annotations,
                        Names.simple(resultType),
                        md.isStatic());
        if (b == null) {
            return;
        }
        FMethod made = methodAt(t, new String(md.selector), nameLine);
        if (made != null) {
            parameterMethods(td, md, b, made, setterPrefix(md.annotations), resultType);
        }
    }

    private static FMethod constructorAt(FType t, int nameLine) {
        return t.methods.stream()
                .filter(m -> "<init>".equals(m.name) && m.line == nameLine)
                .findFirst()
                .orElseThrow();
    }

    private static FMethod methodAt(FType t, String name, int nameLine) {
        return t.methods.stream()
                .filter(m -> m.name.equals(name) && m.line == nameLine)
                .findFirst()
                .orElse(null);
    }

    private void parameterMethods(
            TypeDeclaration td,
            AbstractMethodDeclaration md,
            FType b,
            FMethod built,
            String prefix,
            String resultType) {
        Set<String> bt = new HashSet<>();
        // a compact constructor writes no parameters: they are the components of the record
        if (md.arguments == null && !built.params.isEmpty()) {
            componentMethods(td, b, bt);
        }
        if (md.arguments != null) {
            for (Argument a : md.arguments) {
                addParamMethods(b, a, prefix, bt);
            }
        }
        built.builtBy = Lombok.synth(file, b, "build", List.of(), resultType, b.line, bt);
    }

    /**
     * The static builder(), and the nested XBuilder type the caller fills; null when the type
     * declares it.
     */
    private FType builder(
            TypeDeclaration td,
            FType t,
            Set<String> taken,
            int nameLine,
            Annotation[] written,
            String stem,
            boolean staticEntry) {
        String bn = builderClassName(written, stem);
        String entryName = builderMethodName(written);
        if (!entryName.isEmpty()) {
            FMethod entry = Lombok.synth(file, t, entryName, List.of(), bn, nameLine, taken);
            if (entry != null) {
                entry.isStatic = staticEntry;
            }
        }
        if (declaresBuilder(td, bn)) {
            return null;
        }
        FType b = new FType();
        b.simple = bn;
        b.synthetic = true;
        b.outer = t;
        b.file = file;
        b.fqn = t.fqn + "." + bn;
        b.line = annotationLine(td, written);
        b.firstLine = t.firstLine;
        b.lastLine = t.lastLine;
        file.types.add(b);
        if (toBuilder(written)) {
            Lombok.synth(file, t, "toBuilder", List.of(), bn, nameLine, taken);
        }
        return b;
    }

    private static boolean declaresBuilder(TypeDeclaration td, String bn) {
        if (td.memberTypes == null) {
            return false;
        }
        for (TypeDeclaration m : td.memberTypes) {
            if (bn.equals(new String(m.name))) {
                return true;
            }
        }
        return false;
    }

    private int annotationLine(TypeDeclaration td, Annotation[] written) {
        for (Annotation a : written) {
            if (BUILDERS.contains(Names.annotationName(a))) {
                return line.applyAsInt(a.sourceStart);
            }
        }
        return line.applyAsInt(td.sourceStart);
    }

    private String builderClassName(Annotation[] written, String stem) {
        String custom = builderText(written, "builderClassName");
        return custom == null || custom.isEmpty() ? stem + "Builder" : custom.replace("*", stem);
    }

    private String builderMethodName(Annotation[] written) {
        String name = builderText(written, "builderMethodName");
        return name == null ? "builder" : name;
    }

    private String setterPrefix(Annotation[] written) {
        String prefix = builderText(written, "setterPrefix");
        return prefix == null ? "" : prefix;
    }

    private String builderText(Annotation[] written, String attribute) {
        String value = Lombok.text(src, written, "Builder", attribute);
        return value != null ? value : Lombok.text(src, written, "SuperBuilder", attribute);
    }

    private void addParamMethods(FType b, Argument a, String prefix, Set<String> taken) {
        String name = new String(a.name);
        boolean singular = Names.annotationNames(a.annotations).contains("Singular");
        String explicit = singular ? Lombok.text(src, a.annotations, "Singular", "value") : null;
        FieldSpec spec =
                new FieldSpec(name, simpleType(a.type), Names.typeArgs(a.type), singular, explicit);
        addFieldMethods(b, spec, prefix, taken, null);
    }

    private void addBuilderMethod(
            FType b,
            String name,
            List<String> params,
            String field,
            Set<String> taken,
            FType related) {
        FMethod made = Lombok.synth(file, b, name, params, b.simple, b.line, taken);
        if (made == null) {
            return;
        }
        made.lombokField = field;
        if (related != null) {
            related.lombokRelated.add(made);
        }
    }

    private static String prefixed(String prefix, String name) {
        if (prefix == null || prefix.isEmpty()) {
            return name;
        }
        return prefix + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private void addFieldMethods(
            FType b, FieldSpec spec, String prefix, Set<String> taken, FType related) {
        if (!spec.singular()) {
            addBuilderMethod(
                    b,
                    prefixed(prefix, spec.name()),
                    List.of(spec.type()),
                    spec.name(),
                    taken,
                    related);
            return;
        }
        addSingularMethods(b, spec, prefix, taken, related);
    }

    private void addSingularMethods(
            FType b, FieldSpec spec, String prefix, Set<String> taken, FType related) {
        String field = spec.name();
        String singularName =
                spec.explicit() != null && !spec.explicit().isEmpty()
                        ? spec.explicit()
                        : Singulars.singularize(field);
        if (singularName == null || singularName.isEmpty()) {
            singularName = field;
        }
        boolean map = spec.type() != null && spec.type().endsWith("Map");
        List<String> singularParams =
                map
                        ? List.of(argType(spec.args(), 0), argType(spec.args(), 1))
                        : List.of(argType(spec.args(), 0));
        addBuilderMethod(b, prefixed(prefix, singularName), singularParams, field, taken, related);
        addBuilderMethod(
                b,
                prefixed(prefix, field),
                List.of(spec.type() == null ? "Object" : spec.type()),
                field,
                taken,
                related);
    }

    private static String argType(List<String> args, int at) {
        if (at >= args.size() || args.get(at) == null) {
            return "Object";
        }
        return Names.simple(args.get(at));
    }

    private void fieldMethods(TypeDeclaration td, FType t, FType b) {
        Set<String> bt = takenOf(b);
        if (td.fields != null) {
            for (FieldDeclaration f : td.fields) {
                if (f.type == null || f.name == null || f.isStatic()) {
                    continue;
                }
                addField(f, t, b, bt);
            }
        }
        componentMethods(td, b, bt);
        Lombok.synth(file, b, "build", List.of(), b.outer.simple, b.line, bt);
    }

    private void addField(FieldDeclaration f, FType t, FType b, Set<String> taken) {
        String name = new String(f.name);
        String explicit = t.lombokSingular.get(name);
        FieldSpec spec =
                new FieldSpec(
                        name,
                        simpleType(f.type),
                        Names.typeArgs(f.type),
                        explicit != null,
                        explicit);
        addFieldMethods(b, spec, t.lombokSetterPrefix, taken, null);
    }

    private void componentMethods(TypeDeclaration td, FType b, Set<String> taken) {
        if (td.recordComponents == null) {
            return;
        }
        for (RecordComponent rc : td.recordComponents) {
            String name = new String(rc.name);
            boolean singular = Names.annotationNames(rc.annotations).contains("Singular");
            String explicit =
                    singular ? Lombok.text(src, rc.annotations, "Singular", "value") : null;
            FieldSpec spec =
                    new FieldSpec(
                            name, simpleType(rc.type), Names.typeArgs(rc.type), singular, explicit);
            addFieldMethods(
                    b, spec, b.outer == null ? "" : b.outer.lombokSetterPrefix, taken, null);
        }
    }

    private static Set<String> takenOf(FType b) {
        Set<String> taken = new HashSet<>();
        for (FMethod m : b.methods) {
            taken.add(m.name + "/" + m.params.size());
        }
        return taken;
    }

    private static boolean toBuilder(Annotation[] written) {
        Boolean toBuilder = Lombok.flag(written, "Builder", "toBuilder");
        if (toBuilder == null) {
            toBuilder = Lombok.flag(written, "SuperBuilder", "toBuilder");
        }
        return Boolean.TRUE.equals(toBuilder);
    }

    private static String simpleType(TypeReference type) {
        return Names.dimensionedName(type, false);
    }

    /**
     * Adds the builder methods of inherited {@code @SuperBuilder} fields to each subclass builder.
     */
    static void inheritSuperBuilders(List<FFile> files, Function<FType, List<FType>> ancestry) {
        for (FFile f : files) {
            for (FType t : f.types) {
                inheritFor(t, ancestry);
            }
        }
    }

    private static void inheritFor(FType t, Function<FType, List<FType>> ancestry) {
        if (!t.annotations.contains("SuperBuilder") || t.lombokBuilder == null) {
            return;
        }
        FType b = t.lombokBuilder;
        Set<String> taken = takenOf(b);
        boolean linked = false;
        for (FType up : ancestry.apply(t)) {
            if (up == t || !up.annotations.contains("SuperBuilder") || up.lombokBuilder == null) {
                continue;
            }
            if (!linked) {
                link(b, up.lombokBuilder);
                linked = true;
            }
            LombokBuilder support = new LombokBuilder(b.file, new char[0], i -> b.line);
            support.inheritFields(b, t, up, taken);
        }
    }

    private static void link(FType b, FType base) {
        b.supers.add(base.simple);
        b.superPaths.add(base.fqn);
        b.superArgs.add(List.of());
    }

    private void inheritFields(FType b, FType t, FType up, Set<String> taken) {
        for (FMember mem : up.members) {
            if (mem.type() == null || up.statics.contains(mem.name())) {
                continue;
            }
            String explicit = up.lombokSingular.get(mem.name());
            FieldSpec spec =
                    new FieldSpec(mem.name(), mem.type(), mem.args(), explicit != null, explicit);
            addFieldMethods(b, spec, t.lombokSetterPrefix, taken, up);
        }
    }
}
