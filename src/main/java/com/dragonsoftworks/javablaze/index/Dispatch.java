package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Bound;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Super;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Whether a resolved call can reach a given method: overrides, overloads and bean wiring. */
final class Dispatch {

    private final SourceIndex index;
    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;
    private final MethodSearch methods;

    Dispatch(
            SourceIndex index,
            TypeScope scope,
            FieldTypes fields,
            ExpressionTypes values,
            MethodSearch methods) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
        this.methods = Objects.requireNonNull(methods);
    }

    /**
     * The site calls through a field wired to a bean by name, and every class that writes that bean
     * name is unrelated to the target's owner: the call cannot reach the target.
     */
    boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || LocalScopes.is(s.ctx, n.id(), n.pos())) {
            return false;
        }
        FType owner = fields.fieldOwner(n.id(), s.ctx);
        if (owner == null) {
            return false;
        }
        Optional<String> wire = wireOf(owner, n.id());
        if (wire.isEmpty()) {
            return false;
        }
        List<FType> named = beansNamed(wire.orElseThrow());
        return !named.isEmpty() && named.stream().noneMatch(t -> scope.isSubtype(t, target.owner));
    }

    private Optional<String> wireOf(FType owner, String field) {
        return scope.declarer(owner, field).map(a -> a.wires.get(field));
    }

    private List<FType> beansNamed(String wire) {
        List<FType> out = new ArrayList<>();
        for (List<FType> ts : index.typesBySimple.values()) {
            for (FType t : ts) {
                if (wire.equals(t.beanName)) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /** True when c is a same-arity overload of target in one hierarchy. */
    boolean overloadOf(FMethod c, FMethod target) {
        return c != target
                && (!"<init>".equals(c.name) || c.owner == target.owner)
                && c.name.equals(target.name)
                && c.params.size() == target.params.size()
                && !c.params.equals(target.params)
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
        List<FMethod> siblings = rivals(s, target);
        if (siblings.size() < 2) {
            return new Bound(true, null);
        }
        if (s.args.isEmpty() || (s.methodRef && !target.isStatic && namesType(s))) {
            return new Bound(true, null);
        }
        List<List<String>> names = methods.argNames(s);
        boolean reference = s.methodRef;
        if (reference && names.get(0).isEmpty()) {
            return new Bound(true, null);
        }
        List<FMethod> kept =
                siblings.stream()
                        .filter(m -> !reference || m.params.size() == names.size())
                        .filter(m -> MethodSearch.fits(m, names))
                        .toList();
        // a generic declaration the target overrides is no overload of it
        if (MethodSearch.fits(target, names)
                && siblings.stream().allMatch(m -> m == target || overridden(m, List.of(target)))) {
            return new Bound(true, null);
        }
        List<FMethod> fitting = kept;
        kept = kept.stream().filter(m -> !overridden(m, fitting)).toList();
        kept = MethodSearch.exact(kept, names);
        // a method that calls its own name with several overloads calls a sibling, not itself
        boolean self = s.ctx.method == target;
        if (kept.size() != 1) {
            return new Bound(!self && mayBind(kept, target, targets), null);
        }
        boolean same = kept.get(0).params.equals(target.params);
        return new Bound(same, "overload " + kept.get(0).display());
    }

    /** The overloads that compete with the target at this site. */
    private List<FMethod> rivals(Site s, FMethod target) {
        List<FMethod> siblings = methods.methodsIn(target.owner, target.name, s.argc);
        // overloads the receiver's own ancestry adds are rivals of the target too
        for (FType r : values.receiverTypes(s)) {
            for (FMethod m : methods.methodsIn(r, target.name, s.argc)) {
                if (siblings.stream().noneMatch(x -> x.params.equals(m.params))) {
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
        boolean fitting = kept.stream().anyMatch(m -> m.params.equals(target.params));
        boolean all =
                kept.stream()
                        .allMatch(m -> targets.stream().anyMatch(t -> t.params.equals(m.params)));
        return kept.isEmpty() || (fitting && all);
    }

    /** Whether a reference is written on a type, as {@code Type::method}. */
    private boolean namesType(Site s) {
        return s.recv instanceof Named
                || (s.recv instanceof Name n
                        && !LocalScopes.is(s.ctx, n.id(), n.pos())
                        && fields.fieldOwner(n.id(), s.ctx) == null
                        && !scope.typeInScope(n.id(), s.ctx.file, s.ctx.type).isEmpty());
    }

    /**
     * False when the site's candidate is an inherited declaration above the target and the known
     * receiver types are unknown or unrelated to the target's owner: dispatch cannot be shown.
     */
    boolean dispatchesTo(Site s, FMethod c, FMethod target) {
        if (c == target || c.owner == target.owner) {
            return true;
        }
        // the receiver's own declaration is the one credited, not the ancestor it overrides
        if (scope.isSubtype(c.owner, target.owner) && values.receiverTypes(s).contains(c.owner)) {
            return false;
        }
        if (!scope.isSubtype(target.owner, c.owner)) {
            return true;
        }
        // super.m() is bound statically: it never dispatches to an override below
        if (s.recv instanceof Super) {
            return false;
        }
        List<FType> recv = values.receiverTypes(s);
        // a type variable names no source type: its bound already led to the candidate
        if (recv.isEmpty()) {
            return !values.typeOf(s.recv, s.ctx).isEmpty();
        }
        return recv.stream().anyMatch(r -> scope.isSubtype(target.owner, r));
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

    /** The methods of other types that implement the interface methods, by place. */
    List<FMethod> implementations(List<FMethod> targets) {
        return targets.stream()
                .filter(t -> t.owner.isInterface)
                .flatMap(t ->
                        index.methods(t.name).stream()
                                .filter(m -> m.owner != t.owner && reaches(m, t)))
                .distinct()
                .sorted(
                        Comparator.comparing((FMethod m) -> m.owner.file.path)
                                .thenComparingInt(m -> m.line)
                                .thenComparing(FMethod::display))
                .toList();
    }
}
