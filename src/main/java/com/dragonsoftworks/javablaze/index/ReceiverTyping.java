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

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** Resolves each call site to at most one target, by the receiver's written type. */
public final class ReceiverTyping {

    /**
     * A type as far as names reach: a source declaration, a library type whose signatures are
     * known, or only a simple name.
     */
    public record T(String simple, FType decl, List<T> args, FType library) {
        public T(String simple, FType decl) {
            this(simple, decl, List.of(), null);
        }

        public T(String simple, FType decl, List<T> args) {
            this(simple, decl, args, null);
        }

        /** The type with these type arguments; a library type is bare when none is known. */
        T with(List<T> known) {
            boolean bare = library != null && known.stream().allMatch(Objects::isNull);
            return new T(simple, decl, bare ? List.of() : known, library);
        }

        /** The declaration, in the sources or of the library; null when only the name is known. */
        FType type() {
            return decl == null ? library : decl;
        }
    }

    /** Candidates of a site and how they were found. */
    public record Res(List<FMethod> candidates, String how) {}

    /** Whether a site binds to the target among its overloads, and the tag that says how. */
    public record Bound(boolean binds, String tag) {}

    /** The how of a by-name guess: it carries no tag. */
    static final String GUESS = "";

    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;
    private final MemberOwners owners;
    private final CallTargets targets;
    private final Dispatch dispatch;
    private final TypedBean.Typing beans;
    private final WrittenTypes written;

    public ReceiverTyping(SourceIndex index) {
        Objects.requireNonNull(index);
        scope = new TypeScope(index);
        written = new WrittenTypes(scope);
        TypeArguments arguments = new TypeArguments(scope, written);
        fields = new FieldTypes(index, scope, written, arguments);
        beans = new TypedBean.Typing(scope, written, arguments, fields);
        Once.Depth depth = new Once.Depth();
        values =
                new ExpressionTypes(index, scope, written, fields, arguments, this::resolve, depth);
        owners = new MemberOwners(scope, values);
        MethodSearch methods = new MethodSearch(scope, fields, arguments, values);
        targets = new CallTargets(index, scope, values, methods, depth);
        dispatch = new Dispatch(index, scope, fields, values, written, methods, arguments);
    }

    /** The types a type use names; none when the written name is a value there. */
    public List<FType> typesNamed(TypeUse u) {
        Ctx ctx = u.ctx();
        int dot = u.path().indexOf('.');
        String head = dot < 0 ? u.path() : u.path().substring(0, dot);
        if (u.expression()
                && (fields.fieldOwner(head, ctx) != null
                        || ctx.file.staticSingles.containsKey(head))) {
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

    /** The types a written type name stands for inside a method. */
    public List<T> writtenTypes(String path, List<String> args, FMethod method) {
        if (path == null) {
            return List.of();
        }
        return written.declared(path, args, method.ctx, Substitution.NONE);
    }

    /** The parameter types a method declares, as written. */
    public List<T> parameterTypes(FMethod method, int at) {
        return at < 0 || at >= method.params.size()
                ? List.of()
                : written.declared(
                        method.pathOf(at), method.argsOf(at), method.ctx, Substitution.NONE);
    }

    /** The return type a method declares, as written; empty for a constructor or void. */
    public List<T> returnTypes(FMethod method) {
        return method.ret == null
                ? List.of()
                : written.declared(method.ret, method.retArgs, method.ctx, Substitution.NONE);
    }

    /** The types a property of a bean holds, resolved where the property is declared. */
    public List<T> propertyTypes(Bean.Property property) {
        if (property.member() != null) {
            String path = property.member().type();
            if (path == null) {
                return List.of();
            }
            return written.declared(
                    path,
                    property.member().args(),
                    new Ctx(property.owner().file, property.owner(), null),
                    Substitution.NONE);
        }
        FMethod accessor = property.accessor();
        if (accessor == null) {
            return List.of();
        }
        if (accessor.params.isEmpty()) {
            return returnTypes(accessor);
        }
        return parameterTypes(accessor, 0);
    }

    /** The types a written name stands for inside a type. */
    public List<FType> namedTypes(String name, FType at) {
        return scope.named(name, at.file, at);
    }

    /** Whether a value of one written type can be passed where the other is expected. */
    public boolean assignable(T from, @Nullable T to) {
        if (from == null || to == null) {
            return false;
        }
        if (boxed(from.simple()).equals(boxed(to.simple()))) {
            return true;
        }
        FType source = from.decl() != null ? from.decl() : from.library();
        FType target = to.decl() != null ? to.decl() : to.library();
        if (source != null && target != null && source.fqn.equals(target.fqn)) {
            return true;
        }
        if (source != null && target != null && !source.file.library && !target.file.library) {
            return scope.isSubtype(source, target);
        }
        return false;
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
     * The site calls through a field wired to a bean by name, and every class that writes that bean
     * name is unrelated to the target's owner: the call cannot reach the target.
     */
    public boolean wiredElsewhere(Site s, FMethod target) {
        return dispatch.wiredElsewhere(s, target);
    }

    /** True when c is a same-arity overload of target in one hierarchy. */
    public boolean overloadOf(FMethod c, FMethod target) {
        return dispatch.overloadOf(c, target);
    }

    /**
     * Which overload a site binds to, by the argument types known by name: one fitting overload is
     * decided, anything else gets no tag. Null tag: the target has no overloads at this arity.
     */
    public Bound bindOverload(Site s, FMethod target, List<FMethod> targets) {
        return dispatch.bindOverload(s, target, targets);
    }

    /** Whether the expected functional type tells the arguments a reference hands its method. */
    public boolean hasReferenceArgs(Site s) {
        return dispatch.hasReferenceArgs(s);
    }

    /**
     * False when the site's candidate is an inherited declaration above the target and the known
     * receiver types are unknown or unrelated to the target's owner: dispatch cannot be shown.
     */
    public boolean dispatchesTo(Site s, FMethod c, FMethod target) {
        return dispatch.dispatchesTo(s, c, target);
    }

    /** A candidate reaches a target: same method, or an override either way (dispatch). */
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
