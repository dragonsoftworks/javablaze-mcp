package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Bound;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.rules.spring.SpringData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Whether a resolved call can reach a given method: overrides, overloads and bean wiring. */
final class Dispatch {

    private final SourceIndex index;
    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;
    private final MethodSearch methods;
    private final TypeArguments arguments;
    private final Beans beans;

    Dispatch(
            SourceIndex index,
            TypeScope scope,
            FieldTypes fields,
            ExpressionTypes values,
            MethodSearch methods,
            TypeArguments arguments) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
        this.methods = Objects.requireNonNull(methods);
        this.arguments = Objects.requireNonNull(arguments);
        this.beans = new Beans(index, scope, values);
    }

    /**
     * The site calls through a field that Spring fills with a bean unrelated to the target's owner.
     */
    boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || LocalScopes.is(s.ctx, n.id(), n.pos())) {
            return false;
        }
        FType owner = fields.fieldOwner(n.id(), s.ctx);
        FType declaring = owner == null ? null : scope.declarer(owner, n.id()).orElse(null);
        return declaring != null && beans.otherThan(target.owner, declaring, n.id());
    }

    /** True when c is a same-arity overload of target in one hierarchy. */
    boolean overloadOf(FMethod c, FMethod target) {
        return c != target
                && (!"<init>".equals(c.name) || c.owner == target.owner)
                && c.name.equals(target.name)
                && c.params.size() == target.params.size()
                && !FMethod.sameParams(c, target)
                && !c.isStatic
                && !target.isStatic
                && (scope.isSubtype(c.owner, target.owner)
                        || scope.isSubtype(target.owner, c.owner));
    }

    /**
     * Which overload a site binds to, by the argument types known by name: one fitting overload, or
     * the only one of the arguments' own types, is decided; anything else gets no tag. Null tag:
     * the target has no overloads at this arity.
     */
    Bound bindOverload(Site s, FMethod target, List<FMethod> targets) {
        if (!target.arityFits(s.argc)) {
            return new Bound(false, null);
        }
        List<FMethod> siblings = rivals(s, target);
        if (siblings.size() < 2) {
            return new Bound(true, null);
        }
        boolean reference = s.methodRef;
        boolean known = !reference || methods.hasReferenceArgs(s);
        List<FMethod> kept = siblings;
        if (known) {
            if (reference) {
                kept =
                        siblings.stream()
                                .filter(m -> MethodSearch.takes(m, methods.argNames(s, m)))
                                .toList();
            } else {
                List<List<String>> names = methods.argNames(s);
                kept = siblings.stream().filter(m -> MethodSearch.fits(m, names)).toList();
            }
        }
        // a generic declaration the target overrides is no overload of it
        if (known && targetOverridesAll(s, target, siblings)) {
            return new Bound(true, null);
        }
        List<FMethod> fitting = kept;
        kept = kept.stream().filter(m -> !overridden(m, fitting)).toList();
        // a method that calls its own name with several overloads calls a sibling, not itself
        boolean self = s.ctx.method == target;
        FMethod chosen = known ? kept.size() == 1 ? kept.get(0) : methods.select(kept, s) : null;
        if (chosen == null) {
            return new Bound(!self && mayBind(kept, target, targets), null);
        }
        boolean same = FMethod.sameParams(chosen, target);
        return new Bound(same, "overload " + chosen.display());
    }

    /** Whether the target fits the site while every sibling is one it overrides. */
    private boolean targetOverridesAll(Site s, FMethod target, List<FMethod> siblings) {
        List<List<String>> names = s.methodRef ? methods.argNames(s, target) : methods.argNames(s);
        return MethodSearch.fits(target, names)
                && siblings.stream().allMatch(m -> m == target || overridden(m, List.of(target)));
    }

    /** The overloads that compete with the target at this site. */
    private List<FMethod> rivals(Site s, FMethod target) {
        List<FMethod> siblings = methods.methodsIn(target.owner, target.name, s.argc);
        // overloads the receiver's own ancestry adds are rivals of the target too
        for (FType r : values.receiverTypes(s)) {
            for (FMethod m : methods.methodsIn(r, target.name, s.argc)) {
                if (siblings.stream().noneMatch(x -> FMethod.sameParams(x, m))) {
                    siblings.add(m);
                }
            }
        }
        return siblings;
    }

    /** Whether one of these, declared in a subtype of the method's owner, overrides it. */
    private boolean overridden(FMethod m, List<FMethod> by) {
        return by.stream()
                .anyMatch(x ->
                        x.owner != m.owner && x.overrides(m) && scope.isSubtype(x.owner, m.owner));
    }

    /**
     * When the types do not pick one overload: none fitting leaves the target, and among several it
     * stays only when a question about all of them is being answered.
     */
    private static boolean mayBind(List<FMethod> kept, FMethod target, List<FMethod> targets) {
        boolean fitting = kept.stream().anyMatch(m -> FMethod.sameParams(m, target));
        boolean all =
                kept.stream()
                        .allMatch(m -> targets.stream().anyMatch(t -> FMethod.sameParams(t, m)));
        return kept.isEmpty() || (fitting && all);
    }

    /**
     * False when the site's candidate is an inherited declaration above the target and the known
     * receiver types are unknown or unrelated to the target's owner: dispatch cannot be shown.
     */
    boolean dispatchesTo(Site s, FMethod c, FMethod target) {
        if (c == target || c.owner == target.owner) {
            return true;
        }
        if (!receiverFitsOwner(s, c.owner, target.owner)) {
            return false;
        }
        // the nearest declaration on the receiver's ancestry is the one credited, not the
        // ancestor it overrides
        if (scope.isSubtype(c.owner, target.owner)
                && values.receiverTypes(s).stream().anyMatch(r -> scope.isSubtype(r, c.owner))) {
            return false;
        }
        if (!scope.isSubtype(target.owner, c.owner)) {
            return true;
        }
        if (!dispatchesAt(s)) {
            return false;
        }
        List<FType> recv = values.receiverTypes(s);
        // a type variable names no source type: its bound already led to the candidate
        if (recv.isEmpty()) {
            return !values.typeOf(s.recv, s.ctx).isEmpty();
        }
        return recv.stream()
                .anyMatch(r -> scope.isSubtype(target.owner, r) || fragmentOf(target.owner, r));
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

    /** A candidate reaches a target: same method, or an override either way (dispatch). */
    boolean reaches(FMethod c, FMethod target) {
        if (c == target) {
            return true;
        }
        if (!c.overrides(target)) {
            return false;
        }
        return scope.isSubtype(c.owner, target.owner) || scope.isSubtype(target.owner, c.owner);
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
                .filter(m -> m.owner != target.owner && reaches(m, target))
                .filter(m ->
                        target.owner.isInterface
                                || target.isAbstract
                                || scope.isSubtype(m.owner, target.owner))
                .filter(m ->
                        site == null || !wiredElsewhere(site, m) && dispatchesTo(site, target, m))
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
        if (recv.size() != 1) {
            return true;
        }
        T asOwner = arguments.viewed(recv.get(0), owner);
        if (asOwner == null || asOwner.args().isEmpty()) {
            return true;
        }
        T asCandidate = arguments.viewed(arguments.self(candidate, Substitution.NONE), owner);
        if (asCandidate == null || asCandidate.args().size() != asOwner.args().size()) {
            return true;
        }
        for (int i = 0; i < asOwner.args().size(); i++) {
            if (certainlyDifferent(asOwner.args().get(i), asCandidate.args().get(i))) {
                return false;
            }
        }
        return true;
    }

    /** True only when both types are known and cannot be the same. */
    private boolean certainlyDifferent(T a, T b) {
        if (a == null || b == null) {
            return false;
        }
        if (headDifferent(a, b)) {
            return true;
        }
        if (a.args().size() != b.args().size()) {
            return false;
        }
        for (int i = 0; i < a.args().size(); i++) {
            if (certainlyDifferent(a.args().get(i), b.args().get(i))) {
                return true;
            }
        }
        return false;
    }

    private boolean headDifferent(T a, T b) {
        if (a.decl() != null && b.decl() != null) {
            return !a.decl().fqn.equals(b.decl().fqn);
        }
        if (a.decl() != null || b.decl() != null) {
            return a.decl() == null ? outsideOf(b, a) : outsideOf(a, b);
        }
        if (a.library() != null && b.library() != null) {
            return !a.library().fqn.equals(b.library().fqn);
        }
        if (a.simple() == null || b.simple() == null) {
            return false;
        }
        return !a.simple().equals(b.simple());
    }

    /**
     * Whether a type no source declares is certainly none the project type stands for: not a
     * supertype of it, which a wildcard may name.
     */
    private boolean outsideOf(T project, T other) {
        if (WrittenTypes.ARRAY.equals(other.simple())) {
            return true;
        }
        if (other.simple() == null
                || other.simple().equals(project.simple())
                || WrittenTypes.UNBOUNDED.equals(other.simple())) {
            return false;
        }
        return !scope.mayExtendOutside(project.decl(), other.simple())
                && !arguments.reached(project.decl()).contains(other.library());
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
