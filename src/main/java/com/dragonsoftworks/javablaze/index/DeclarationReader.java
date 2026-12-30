package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.model.Wire;
import com.dragonsoftworks.javablaze.rules.Lombok;
import com.dragonsoftworks.javablaze.rules.MapStruct;
import com.dragonsoftworks.javablaze.rules.spring.BeanNames;
import com.dragonsoftworks.javablaze.rules.spring.SpringFunctional;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.AnnotationText;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.AnnotationMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.RecordComponent;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;
import org.eclipse.jdt.internal.compiler.lookup.ExtraCompilerModifiers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Reads type, field and method declarations into the model, and opens their contexts. */
final class DeclarationReader {
    private final Cursor cursor;
    private final ConfigKeys.Binder binder;
    private final Map<AbstractMethodDeclaration, FMethod> methodOf = new IdentityHashMap<>();

    DeclarationReader(Cursor cursor) {
        this.cursor = Objects.requireNonNull(cursor);
        this.binder =
                new ConfigKeys.Binder(cursor.file, cursor.src, cursor.consts::get, cursor::line);
    }

    /** Records what a call in a body names in a string: a config key or a query. */
    void stringCall(MessageSend ms) {
        if (cursor.inside()) {
            binder.call(cursor.ctx(), ms);
            WrittenUses.call(cursor.written, cursor.ctx(), ms, cursor.consts::get, cursor::line);
        }
    }

    /** Reads a type with its fields and methods, and makes it the one the walk stands in. */
    void enterType(TypeDeclaration td) {
        FType t = header(td);
        t.annotations.addAll(Names.annotationNames(td.annotations));
        addAnnotations(t.annotationLines, td.annotations);
        t.isAbstract = (td.modifiers & ClassFileConstants.AccAbstract) != 0;
        t.configPrefix = binder.prefix(td);
        cursor.consts.putAll(Literals.consts(td, cursor.src));
        binder.typeKeys(t, td);
        t.beanName = SpringRules.beanName(td.annotations, cursor.src, t.simple);
        t.markers.addAll(markers(td.annotations));
        t.channel = SpringRules.channel(td.annotations, cursor.src, cursor.consts::get);
        addFields(t, td);
        cursor.types.add(t);
        cursor.file.types.add(t);
        Ctx enclosing = cursor.contexts.isEmpty() ? null : cursor.ctx();
        cursor.contexts.add(new Ctx(cursor.file, t, null, enclosing));
        addMethods(t, td);
        keepStrings(cursor.ctx(), td.annotations, null);
        for (FieldDeclaration f : td.fields == null ? new FieldDeclaration[0] : td.fields) {
            keepStrings(cursor.ctx(), f.annotations, f.type);
        }
        Lombok.synthesize(td, t, cursor.file, cursor.src, cursor::line);
        addRecordComponentAnnotations(t, td);
    }

    /** Keeps what the annotation strings of a declaration name, for when every type is known. */
    private void keepStrings(Ctx ctx, Annotation[] anns, TypeReference declared) {
        WrittenUses.keep(cursor.written, ctx, anns, cursor.consts::get, cursor::line, declared);
        for (Annotation a : anns == null ? new Annotation[0] : anns) {
            AnnotationText.classes(
                    a, type -> cursor.file.annotationClasses.add(Names.typePath(type)));
        }
    }

    /** Adds the written annotations of a declaration, by simple and qualified written name. */
    private void addAnnotations(Map<String, Integer> lines, Annotation[] anns) {
        if (anns == null) {
            return;
        }
        for (Annotation a : anns) {
            String simple = Names.annotationName(a);
            int at = cursor.line(a.sourceStart);
            if (simple != null) {
                lines.putIfAbsent(simple, at);
            }
            String path = Names.typePath(a.type);
            if (path != null) {
                lines.putIfAbsent(path, at);
            }
        }
    }

    /** What the annotations of a field or record component ask of its bean. */
    private void addWire(FType t, String field, Annotation[] anns) {
        if (anns != null) {
            t.wires
                    .computeIfAbsent(field, k -> new ArrayList<>())
                    .add(new Wire(field, markers(anns), null));
        }
    }

    private List<Marker> markers(Annotation[] anns) {
        return BeanNames.markers(anns, cursor.src, cursor.consts::get);
    }

    private void addRecordComponentAnnotations(FType t, TypeDeclaration td) {
        if (td.recordComponents == null) {
            return;
        }
        for (RecordComponent rc : td.recordComponents) {
            if (rc.name == null) {
                continue;
            }
            FMember m = t.member(new String(rc.name));
            if (m != null) {
                addAnnotations(m.annotationLines(), rc.annotations);
                addWire(t, m.name(), rc.annotations);
                binder.boundName(t, m.name(), rc.annotations);
            }
        }
    }

    /** Makes a method's context the current one, its parameters declared. */
    void enterMethod(AbstractMethodDeclaration md) {
        FMethod m = methodOf.get(md);
        Ctx c =
                m != null
                        ? m.ctx
                        : new Ctx(
                                cursor.file,
                                cursor.types.get(cursor.types.size() - 1),
                                null,
                                cursor.ctx());
        if (md.arguments != null) {
            for (Argument a : md.arguments) {
                c.declare(
                        new String(a.name),
                        ExpressionReader.declaredOrArray(a.type),
                        0,
                        Integer.MAX_VALUE);
            }
        }
        cursor.contexts.add(c);
    }

    /** The type's name, place and supertypes. */
    private FType header(TypeDeclaration td) {
        FType t = new FType();
        FType outer = cursor.types.isEmpty() ? null : cursor.types.get(cursor.types.size() - 1);
        boolean anon = (td.bits & ASTNode.IsAnonymousType) != 0;
        t.simple = anon ? "<anon@" + cursor.line(td.sourceStart) + ">" : new String(td.name);
        t.outer = outer;
        t.file = cursor.file;
        t.fqn =
                outer != null
                        ? outer.fqn + "." + t.simple
                        : (cursor.file.pkg.isEmpty() ? t.simple : cursor.file.pkg + "." + t.simple);
        t.line = cursor.line(td.sourceStart);
        t.firstLine = cursor.line(td.declarationSourceStart);
        t.lastLine = cursor.line(td.declarationSourceEnd);
        t.typeParams.putAll(Names.typeParams(td.typeParameters));
        t.isInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
        t.isAnnotation = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.ANNOTATION_TYPE_DECL;
        t.isEnum = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.ENUM_DECL;
        t.isRecord = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.RECORD_DECL;
        t.isStatic =
                outer != null
                        && ((td.modifiers & ClassFileConstants.AccStatic) != 0
                                || t.isInterface
                                || t.isEnum
                                || t.isRecord);
        t.local = (td.bits & ASTNode.IsLocalType) != 0 || anon;
        t.access = access(td.modifiers, unwritten(outer));
        if (anon) {
            addAllocationSuper(t, td, outer);
        }
        if (td.superclass != null) {
            addSuper(t, td.superclass);
        }
        if (td.superInterfaces != null) {
            for (TypeReference s : td.superInterfaces) {
                addSuper(t, s);
            }
        }
        return t;
    }

    /** An anonymous type's supertype: what it was allocated from, else the enum of its body. */
    private static void addAllocationSuper(FType t, TypeDeclaration td, FType outer) {
        if (td.allocation == null) {
            return;
        }
        if (td.allocation.type != null) {
            addSuper(t, td.allocation.type);
        } else if (td.allocation.enumConstant != null && outer != null) {
            addSuper(t, outer);
        }
    }

    private static void addSuper(FType t, TypeReference ref) {
        t.supers.add(Names.typeName(ref));
        t.superPaths.add(Names.typePath(ref));
        t.superArgs.add(Names.typeArgs(ref));
    }

    private static void addSuper(FType t, FType supertype) {
        t.supers.add(supertype.simple);
        t.superPaths.add(supertype.fqn);
        t.superArgs.add(List.of());
    }

    private static void addState(FType t, FieldDeclaration f, String name) {
        if (f.isStatic()) {
            t.statics.add(name);
        }
        if (f.initialization != null) {
            t.initialized.add(name);
        }
    }

    private void captureConst(FType t, TypeDeclaration td, FieldDeclaration f, String name) {
        if (!stringConst(f, td)) {
            return;
        }
        cursor.constDefs
                .computeIfAbsent(t, k -> new HashMap<>())
                .put(name, ArgExpr.of(f.initialization, cursor.src));
    }

    /**
     * A final String field with an initializer, or an interface field, which is implicitly final.
     */
    private static boolean stringConst(FieldDeclaration f, TypeDeclaration td) {
        boolean inInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
        boolean isFinal = (f.modifiers & ClassFileConstants.AccFinal) != 0 || inInterface;
        return isFinal
                && f.initialization != null
                && f.type != null
                && f.type.dimensions() == 0
                && "String".equals(Names.typeName(f.type));
    }

    /** The access the modifiers state, else the one the language gives there. */
    private static Access access(int modifiers, Access unwritten) {
        if ((modifiers & ClassFileConstants.AccPrivate) != 0) {
            return Access.PRIVATE;
        }
        if ((modifiers & ClassFileConstants.AccProtected) != 0) {
            return Access.PROTECTED;
        }
        return (modifiers & ClassFileConstants.AccPublic) == 0 ? unwritten : Access.PUBLIC;
    }

    /** The access of a member of that type written without a modifier; top level: null owner. */
    private static Access unwritten(FType owner) {
        boolean open = owner != null && (owner.isInterface || owner.isAnnotation);
        return open ? Access.PUBLIC : Access.PACKAGE;
    }

    private static Access methodAccess(FType owner, AbstractMethodDeclaration md) {
        boolean enumConstructor = md instanceof ConstructorDeclaration && owner.isEnum;
        return enumConstructor ? Access.PRIVATE : access(md.modifiers, unwritten(owner));
    }

    private void addFields(FType t, TypeDeclaration td) {
        if (td.fields == null) {
            return;
        }
        for (FieldDeclaration f : td.fields) {
            if (f.name == null) {
                continue;
            }
            String name = new String(f.name);
            boolean constant = f.type == null;
            t.addMember(
                    name,
                    constant ? null : Names.written(f.type),
                    cursor.line(f.sourceStart),
                    Names.typeArgs(f.type),
                    cursor.line(f.declarationSourceStart),
                    cursor.line(f.declarationSourceEnd));
            FMember member = t.member(name);
            if (member != null) {
                addAnnotations(member.annotationLines(), f.annotations);
            }
            captureConst(t, td, f, name);
            if (constant) {
                continue;
            }
            t.writtenTypes.putIfAbsent(name, f.type.toString());
            addState(t, f, name);
            binder.field(t, f);
            addWire(t, name, f.annotations);
        }
    }

    private void addMethods(FType t, TypeDeclaration td) {
        if (td.methods != null) {
            for (AbstractMethodDeclaration md : td.methods) {
                if (!md.isClinit() && !md.isDefaultConstructor()) {
                    addMethod(t, td, md);
                }
            }
        }
        int kind = TypeDeclaration.kind(td.modifiers);
        if (kind == TypeDeclaration.RECORD_DECL) {
            List<String> canonical = recordParams(td.recordComponents, null);
            boolean present =
                    t.methods.stream()
                            .anyMatch(m -> "<init>".equals(m.name) && m.params.equals(canonical));
            if (!present) {
                addImplicitConstructor(t, canonical, recordArgs(td.recordComponents));
                t.methods.get(t.methods.size() - 1).writtenParams.addAll(written(td));
            }
        } else if (kind == TypeDeclaration.CLASS_DECL
                && t.simple != null
                && !t.simple.startsWith("<anon")
                && t.methods.stream().noneMatch(m -> "<init>".equals(m.name))) {
            addImplicitConstructor(t, List.of(), List.of());
        }
    }

    private static List<String> recordParams(
            RecordComponent[] components, List<List<String>> args) {
        List<String> out = new ArrayList<>();
        if (components != null) {
            for (RecordComponent rc : components) {
                if (args != null) {
                    args.add(Names.typeArgs(rc.type));
                }
                out.add(recordType(rc));
            }
        }
        return out;
    }

    private static List<List<String>> recordArgs(RecordComponent[] components) {
        List<List<String>> out = new ArrayList<>();
        recordParams(components, out);
        return out;
    }

    private static String recordType(RecordComponent rc) {
        return Names.dimensionedName(rc.type, false);
    }

    private static List<String> written(TypeDeclaration record) {
        List<String> simple = recordParams(record.recordComponents, null);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < simple.size(); i++) {
            out.add(written(record.recordComponents[i].type, simple.get(i)));
        }
        return out;
    }

    /** The short name of a parameter type with the type arguments it is written with. */
    private static String written(TypeReference type, String simple) {
        String text = String.valueOf(type);
        int end = text.lastIndexOf('>') + 1;
        // only the arguments of the last name: brackets or dots may follow them
        String after = text.substring(end);
        if (end == 0 || after.startsWith(".") && !after.startsWith("...")) {
            return simple;
        }
        int depth = 0;
        int start = end;
        do {
            start--;
            char c = text.charAt(start);
            if (c == '>') {
                depth++;
            } else if (c == '<') {
                depth--;
            }
        } while (depth > 0 && start > 0);
        int cut = simple == null ? -1 : simple.indexOf('[');
        if (cut < 0 && simple != null) {
            cut = simple.indexOf("...");
        }
        String args = text.substring(start, end).replace(", ", ",");
        return cut < 0 ? simple + args : simple.substring(0, cut) + args + simple.substring(cut);
    }

    private void addImplicitConstructor(
            FType t, List<String> params, List<List<String>> paramArgs) {
        FMethod m = new FMethod();
        m.owner = t;
        m.name = "<init>";
        m.params.addAll(params);
        m.paramArgs.addAll(paramArgs);
        m.line = t.line;
        m.firstLine = t.line;
        m.lastLine = t.line;
        m.implicit = true;
        m.access = t.access;
        m.ctx = new Ctx(cursor.file, t, m, cursor.ctx());
        t.methods.add(m);
    }

    private void addMethod(FType t, TypeDeclaration td, AbstractMethodDeclaration md) {
        FMethod m = new FMethod();
        m.owner = t;
        m.name = md instanceof ConstructorDeclaration ? "<init>" : new String(md.selector);
        if (md instanceof MethodDeclaration mdd) {
            m.ret = returnType(mdd);
            m.writtenReturn = Objects.toString(mdd.returnType, null);
            m.retArgs = m.ret == null ? List.of() : Names.typeArgs(mdd.returnType);
        }
        if (md instanceof AnnotationMethodDeclaration member && member.defaultValue != null) {
            m.defaultValue = BeanNames.values(member.defaultValue, cursor.src, cursor.consts::get);
        }
        addParams(m, md);
        if (md instanceof ConstructorDeclaration
                && td.recordComponents != null
                && md.arguments == null) {
            m.params.clear();
            m.paramArgs.clear();
            recordParams(td.recordComponents, m.paramArgs);
            m.params.addAll(recordParams(td.recordComponents, null));
            m.writtenParams.clear();
            m.writtenParams.addAll(written(td));
        }
        m.typeParams.putAll(Names.typeParams(md.typeParameters()));
        m.isStatic = md.isStatic();
        m.isFinal = (md.modifiers & ClassFileConstants.AccFinal) != 0;
        m.isAbstract =
                md instanceof MethodDeclaration
                        && (md.modifiers & ExtraCompilerModifiers.AccSemicolonBody) != 0;
        m.access = methodAccess(t, md);
        m.line = cursor.line(md.sourceStart);
        m.firstLine = cursor.line(md.declarationSourceStart);
        m.lastLine = cursor.line(md.declarationSourceEnd);
        m.annotations.addAll(Names.annotationNames(md.annotations));
        m.valueLiteral = SpringRules.valueLiteral(md.annotations, cursor.src);
        addAnnotations(m.annotationLines, md.annotations);
        m.markers.addAll(markers(md.annotations));
        if (m.annotations.contains(SpringRules.BEAN)) {
            m.configPrefix = binder.prefix(md.annotations);
        }
        m.mappings.addAll(MapStruct.mappings(md.annotations, cursor.consts::get, cursor.src));
        MapStruct.elementQualifiers(m, md.annotations, cursor.consts::get, cursor.src);
        m.inheritInverse = MapStruct.inheritInverse(md.annotations, cursor.consts::get, cursor.src);
        m.inheritForward =
                MapStruct.inheritConfiguration(md.annotations, cursor.consts::get, cursor.src);
        m.listens.addAll(SpringRules.listenedClasses(md.annotations));
        binder.methodKeys(t, md, m.name);
        m.runs.addAll(
                SpringRules.runs(md.annotations, binder.src(), binder.consts(), cursor::line));
        m.mount = m.params.isEmpty() ? SpringFunctional.returnedLiteralCall(md) : null;
        m.ctx = new Ctx(cursor.file, t, m, cursor.ctx());
        t.methods.add(m);
        methodOf.put(md, m);
        keepStrings(m.ctx, md.annotations, md instanceof MethodDeclaration r ? r.returnType : null);
        for (Argument a : md.arguments == null ? new Argument[0] : md.arguments) {
            keepStrings(m.ctx, a.annotations, null);
        }
    }

    private static String returnType(MethodDeclaration mdd) {
        return Names.written(mdd.returnType);
    }

    private void addParams(FMethod m, AbstractMethodDeclaration md) {
        if (md.arguments == null) {
            return;
        }
        for (Argument a : md.arguments) {
            m.params.add(Names.dimensionedName(a.type, a.isVarArgs()));
            m.paramPaths.add(Names.written(a.type));
            m.paramNames.add(new String(a.name));
            m.paramArgs.add(Names.typeArgs(a.type));
            m.writtenParams.add(written(a.type, m.params.get(m.params.size() - 1)));
            Map<String, Integer> annotations = new HashMap<>();
            addAnnotations(annotations, a.annotations);
            m.paramAnnotations.add(annotations);
            if (a.annotations != null) {
                m.paramMarkers.put(new String(a.name), markers(a.annotations));
            }
            observed(m, a);
            if ("<init>".equals(m.name)) {
                binder.boundName(m.owner, new String(a.name), a.annotations);
            }
        }
        m.varargs = md.arguments[md.arguments.length - 1].isVarArgs();
    }

    /** A CDI observer marks its parameter, not the method: the method then listens to that type. */
    private void observed(FMethod m, Argument a) {
        for (String name : Names.annotationNames(a.annotations)) {
            if (SpringRules.OBSERVES.contains(name)) {
                m.annotations.add(name);
                m.annotationLines.putIfAbsent(name, cursor.line(a.sourceStart));
                m.listens.add(Names.typeName(a.type));
            }
        }
    }
}
