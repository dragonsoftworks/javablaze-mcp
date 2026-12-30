/*
 * NOTICE: logic ported from codegraph (MIT), name-matcher.js / import-resolver.js Java parts: javaClassInScope,
 * isJavaMethodInScope, javaSupertypesOf, javaStaticImportsOf, resolveOnJavaType, resolveMethodOnType,
 * matchDottedCallChain, matchMethodCallOn strategies 2 and 3. Re-implemented in Java, here and in the classes this one
 * delegates to.
 */
package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Resolves each call site to at most one target, by the receiver's written type. */
public final class ReceiverTyping {

    /**
     * A type as far as names reach: a source declaration, a library type whose signatures are
     * known, or only a simple name.
     *
     * @param open stands for a type variable that may be any subtype of this one, its bound
     */
    public record T(String simple, FType decl, List<T> args, FType library, boolean open) {
        public T(String simple, FType decl, List<T> args, FType library) {
            this(simple, decl, args, library, false);
        }

        public T(String simple, FType decl) {
            this(simple, decl, List.of(), null);
        }

        public T(String simple, FType decl, List<T> args) {
            this(simple, decl, args, null);
        }

        /** The type with these type arguments; a library type is bare when none is known. */
        T with(List<T> known) {
            boolean bare = library != null && known.stream().allMatch(Objects::isNull);
            return new T(simple, decl, bare ? List.of() : known, library, open);
        }

        /** The type as the bound of a type variable. */
        T asBound() {
            return new T(simple, decl, args, library, true);
        }

        /** The same type; whether it is a bound tells nothing of a value. */
        @Override
        public boolean equals(Object o) {
            return o instanceof T t
                    && Objects.equals(simple, t.simple)
                    && Objects.equals(decl, t.decl)
                    && Objects.equals(args, t.args)
                    && Objects.equals(library, t.library);
        }

        @Override
        public int hashCode() {
            return Objects.hash(simple, decl, args, library);
        }

        /** The declaration, in the sources or of the library; null when only the name is known. */
        FType type() {
            return decl == null ? library : decl;
        }
    }

    /**
     * What a site calls and how that was found.
     *
     * @param candidates the method called; none when it is not known or not of the sources
     * @param declared the declarations Java may bind the call to: several when the arguments leave
     *     the overload open, none when no overload takes that many
     */
    public record Res(List<FMethod> candidates, String how, List<FMethod> declared) {
        public Res(List<FMethod> candidates, String how) {
            this(candidates, how, candidates);
        }
    }

    /** The how of a by-name guess: it carries no tag. */
    static final String GUESS = "";

    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;
    private final MemberOwners owners;
    private final CallTargets targets;
    private final Dispatch dispatch;
    private final TypedBean.Typing beans;

    public ReceiverTyping(SourceIndex index) {
        Objects.requireNonNull(index);
        scope = new TypeScope(index);
        WrittenTypes written = new WrittenTypes(scope);
        TypeArguments arguments = new TypeArguments(scope, written);
        fields = new FieldTypes(index, scope, written, arguments);
        beans = new TypedBean.Typing(scope, written, arguments, fields);
        Once.Depth depth = new Once.Depth();
        values =
                new ExpressionTypes(index, scope, written, fields, arguments, this::resolve, depth);
        owners = new MemberOwners(scope, values);
        Overrides overrides = new Overrides(scope, written, arguments);
        MethodSearch methods = new MethodSearch(scope, fields, arguments, values, overrides);
        targets = new CallTargets(index, scope, values, methods, depth);
        dispatch = new Dispatch(index, scope, fields, values, written, overrides, arguments);
    }

    /** The types a type use names; none when the written name is a value there. */
    public List<FType> typesNamed(TypeUse u) {
        Ctx ctx = u.ctx();
        int dot = u.path().indexOf('.');
        String head = dot < 0 ? u.path() : u.path().substring(0, dot);
        if (u.expression()
                && (fields.fieldOwner(head, ctx) != null
                        || values.imported(head, ctx).isPresent())) {
            return List.of();
        }
        return dot < 0
                ? scope.typeInScope(u.simple(), ctx.file, ctx.type)
                // regex: splits a written dotted type name
                : scope.qualified(u.path().split("\\."), ctx.file, ctx.type);
    }

    /** The types a written name stands for there, dotted or not. */
    List<FType> named(String name, FFile file, FType from) {
        return scope.named(name, file, from);
    }

    /** The type as a framework reads it by name, its own type variables unknown. */
    public Bean bean(FType type) {
        return new TypedBean(beans, new T(type.simple, type));
    }

    /** A declared type as a value type. */
    public T type(FType type) {
        return new T(type.simple, type);
    }

    /** The types of a parameter, read through the type arguments of the bean that declares it. */
    public List<T> parameterTypes(Bean.Declared method, int at) {
        return ((TypedBean) method.holder()).types(method.method(), at);
    }

    /** The types a method returns, read through the bean that declares it; none for void. */
    public List<T> returnTypes(Bean.Declared method) {
        return ((TypedBean) method.holder()).returnTypes(method.method());
    }

    /** The types of a property, read through the bean that declares it. */
    public List<T> propertyTypes(Bean.Property property) {
        return ((TypedBean) property.holder()).types(property);
    }

    /** What an array, a collection or a map holds; empty for another type. */
    public Optional<T> element(T type) {
        return type.decl() == null && !type.args().isEmpty()
                ? Optional.ofNullable(type.args().getLast())
                : Optional.empty();
    }

    /** The types a written name stands for inside a type. */
    public List<FType> namedTypes(String name, FType at) {
        return scope.named(name, at.file, at);
    }

    /** Whether a value of one written type can be passed where the other is expected. */
    public boolean assignable(T from, T to) {
        FType source = from.type();
        FType target = to.type();
        boolean erased =
                source != null && target != null
                        ? source.fqn.equals(target.fqn) || scope.isSubtype(source, target)
                        : boxed(from.simple()).equals(boxed(to.simple()));
        if (!erased || from.args().size() != to.args().size()) {
            return erased;
        }
        for (int i = 0; i < from.args().size(); i++) {
            T a = from.args().get(i);
            T b = to.args().get(i);
            if (a != null && b != null && !assignable(a, b)) {
                return false;
            }
        }
        return true;
    }

    private static String boxed(String primitive) {
        return switch (primitive) {
            case "int" -> "Integer";
            case "long" -> "Long";
            case "boolean" -> "Boolean";
            case "double" -> "Double";
            case "float" -> "Float";
            case "short" -> "Short";
            case "byte" -> "Byte";
            case "char" -> "Character";
            default -> primitive;
        };
    }

    /** Whether the class implements a fragment of the Spring Data repository by its name. */
    public boolean fragmentOf(FType impl, FType repository) {
        return dispatch.fragmentOf(impl, repository);
    }

    /** Type and all its source ancestors, nearest first. */
    public List<FType> ancestry(FType t) {
        return scope.ancestry(t);
    }

    public boolean isSubtype(FType sub, FType sup) {
        return scope.isSubtype(sub, sup);
    }

    /**
     * A call on a source type that names a method no source type of its hierarchy declares, while
     * the hierarchy inherits from a library supertype: it is a library call on the receiver type.
     */
    public boolean librarySupertypeCall(FType t, String name) {
        return scope.librarySupertypeCall(t, name);
    }

    /** The simple names a site's receiver is typed as, library types too. */
    List<String> receiverTypeNames(Site s) {
        return values.typeOf(s.recv, s.ctx).stream().map(T::simple).toList();
    }

    /** The source types a site's receiver is statically typed as (exact declared types only). */
    public List<FType> receiverTypes(Site s) {
        return values.receiverTypes(s);
    }

    /** The types whose declared member a written name is, nearest declaration; none = silence. */
    public List<FType> memberOwners(MemberUse u) {
        return owners.memberOwners(u);
    }

    public Res resolve(Site s) {
        return targets.resolve(s);
    }

    /**
     * Whether a call that Java binds to {@code declared}, one of the declarations left at the site,
     * may run the target: the declaration itself or an override of it.
     */
    public boolean credits(Site s, FMethod declared, FMethod target) {
        return dispatch.credits(s, declared, target);
    }

    /** Whether two methods are the same, or one overrides the other. */
    public boolean reaches(FMethod c, FMethod target) {
        return dispatch.reaches(c, target);
    }

    /**
     * The methods whose bodies run for a call at {@code site} (null for a bare query) reaching
     * {@code target}: the target if it has a body, and its overrides.
     */
    public List<FMethod> runs(Site site, FMethod target) {
        return dispatch.runs(site, target);
    }

    /** The methods of other types that implement or override the targets, by place. */
    public List<FMethod> implementations(List<FMethod> targets) {
        return dispatch.implementations(targets);
    }
}
