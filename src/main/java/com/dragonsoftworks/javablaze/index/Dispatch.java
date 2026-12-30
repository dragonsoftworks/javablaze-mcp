package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.rules.spring.SpringData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Which bodies a call may run once its declaration is chosen: overrides and bean wiring. */
final class Dispatch {

    private final SourceIndex index;
    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;
    private final Overrides overrides;
    private final TypeArguments arguments;
    private final Beans beans;

    Dispatch(
            SourceIndex index,
            TypeScope scope,
            FieldTypes fields,
            ExpressionTypes values,
            WrittenTypes written,
            Overrides overrides,
            TypeArguments arguments) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
        this.overrides = Objects.requireNonNull(overrides);
        this.arguments = Objects.requireNonNull(arguments);
        this.beans = new Beans(index, scope, values, written, arguments);
    }

    /**
     * The site calls through a field that Spring fills with a bean unrelated to the target's owner.
     */
    private boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || LocalScopes.is(s.ctx, n.id(), n.pos())) {
            return false;
        }
        FType owner = fields.fieldOwner(n.id(), s.ctx);
        FType declaring = owner == null ? null : scope.declarer(owner, n.id()).orElse(null);
        return declaring != null && beans.otherThan(target.owner, declaring, n.id());
    }

    /**
     * Whether a call that Java binds to {@code declared} may run the target: that declaration
     * itself, or an override of it that the receiver can have. The arguments chose the declaration;
     * they are not asked again.
     */
    boolean credits(Site s, FMethod declared, FMethod target) {
        return !wiredElsewhere(s, target)
                && (declared == target
                        || overrides.overrides(target, declared)
                                && dispatchesTo(s, declared, target));
    }

    /** Whether the receiver of the site can be of the type that overrides the declaration. */
    private boolean dispatchesTo(Site s, FMethod declared, FMethod override) {
        if (!dispatchesAt(s) || !receiverFitsOwner(s, declared.owner, override.owner)) {
            return false;
        }
        List<FType> recv = receivers(s, declared);
        // a type variable names no source type: its bound already led to the declaration
        if (recv.isEmpty()) {
            return !values.typeOf(s.recv, s.ctx).isEmpty();
        }
        return recv.stream()
                .anyMatch(r -> scope.isSubtype(override.owner, r) || fragmentOf(override.owner, r));
    }

    /** The receiver's types; for a call without one, the type around it that has the method. */
    private List<FType> receivers(Site s, FMethod declared) {
        if (s.recv instanceof Implicit) {
            for (FType t = s.ctx.type; t != null; t = t.outer) {
                if (scope.isSubtype(t, declared.owner)) {
                    return List.of(t);
                }
            }
        }
        return values.receiverTypes(s);
    }

    /** Whether a repository call reaches a Spring Data fragment implementation by convention. */
    boolean fragmentOf(FType impl, FType repository) {
        if (impl == null || impl.isInterface || !isRepository(repository)) {
            return false;
        }
        for (FType source : scope.ancestry(impl)) {
            if (!source.isInterface) {
                continue;
            }
            boolean extendsIt = scope.isSubtype(repository, source);
            boolean named =
                    impl.simple.equals(source.simple + "Impl")
                            || impl.simple.equals(repository.simple + "Impl");
            if (extendsIt && named) {
                return true;
            }
        }
        return false;
    }

    private boolean isRepository(FType type) {
        return scope.ancestry(type).stream()
                .flatMap(t -> t.supers.stream())
                .anyMatch(s -> s != null && SpringData.isRepository(s));
    }

    /** Whether two methods are the same, or one overrides the other. */
    boolean reaches(FMethod c, FMethod target) {
        return c == target || overrides.overrides(c, target) || overrides.overrides(target, c);
    }

    /**
     * The methods whose bodies run when a call at {@code site} (null for a bare query) reaches
     * {@code target}: the target itself when it has a body, and the overrides project types write.
     */
    List<FMethod> runs(Site site, FMethod target) {
        List<FMethod> out = new ArrayList<>();
        if (!dispatchable(target)) {
            if (!target.isAbstract) {
                out.add(target);
            }
            return out;
        }
        if (site != null && !dispatchesAt(site)) {
            if (!target.isAbstract) {
                out.add(target);
            }
            return out;
        }
        if (!target.isAbstract) {
            out.add(target);
        }
        out.addAll(overrides(target, site));
        return out;
    }

    /** Whether a call to target may reach an override below it. */
    private static boolean dispatchable(FMethod target) {
        return !target.isStatic
                && !target.isFinal
                && target.access != Access.PRIVATE
                && !"<init>".equals(target.name);
    }

    /** Whether an override below may run: not for {@code super.m()} or {@code new X().m()}. */
    private static boolean dispatchesAt(Site site) {
        return !(site.recv instanceof Super) && !site.exactReceiver;
    }

    /** Project methods below the target's owner that override it, by place. */
    private List<FMethod> overrides(FMethod target, Site site) {
        return index.methods(target.name).stream()
                .filter(m ->
                        site == null
                                ? overrides.overrides(m, target)
                                : m != target && credits(site, target, m))
                .distinct()
                .sorted(
                        Comparator.comparing((FMethod m) -> m.owner.file.path)
                                .thenComparingInt(m -> m.line)
                                .thenComparing(FMethod::display))
                .toList();
    }

    /**
     * Whether the site's receiver can be an instance of {@code candidate} seen as {@code owner}:
     * false only when both side's type arguments are known and differ.
     */
    private boolean receiverFitsOwner(Site site, FType owner, FType candidate) {
        if (site == null || owner == null || candidate == null || owner == candidate) {
            return true;
        }
        if (owner.typeParams.isEmpty()) {
            return true;
        }
        List<T> recv = values.typeOf(site.recv, site.ctx);
        return recv.size() != 1 || arguments.mayBe(recv.get(0), owner, candidate);
    }

    /**
     * The methods of other types that implement a target without a body, override a default one, or
     * override a concrete one, by place.
     */
    List<FMethod> implementations(List<FMethod> targets) {
        List<FMethod> out = new ArrayList<>();
        for (FMethod t : targets) {
            for (FMethod m : runs(null, t)) {
                if (m.owner != t.owner) {
                    out.add(m);
                }
            }
        }
        return out.stream()
                .distinct()
                .sorted(
                        Comparator.comparing((FMethod m) -> m.owner.file.path)
                                .thenComparingInt(m -> m.line)
                                .thenComparing(FMethod::display))
                .toList();
    }
}
