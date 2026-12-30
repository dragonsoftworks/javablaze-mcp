package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Bound;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.rules.spring.SpringData;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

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

    /** A bean Spring registers from a stereotype or a {@code @Bean} method. */
    private record BeanDef(FType type, String name, boolean primary) {}

    private List<BeanDef> beans;

    /**
     * The site calls through a field Spring injects with a bean unrelated to the target's owner: an
     * explicit qualifier names that bean, else a {@code @Primary} bean of the field's type wins.
     */
    boolean wiredElsewhere(Site s, FMethod target) {
        if (!(s.recv instanceof Name n) || LocalScopes.is(s.ctx, n.id(), n.pos())) {
            return false;
        }
        FType owner = fields.fieldOwner(n.id(), s.ctx);
        if (owner == null) {
            return false;
        }
        FType declaring = scope.declarer(owner, n.id()).orElse(null);
        if (declaring == null) {
            return false;
        }
        String wire = declaring.wires.get(n.id());
        if (wire != null) {
            List<BeanDef> named = beansNamed(wire);
            return !named.isEmpty() && named.stream().noneMatch(b -> mayBe(b.type(), target.owner));
        }
        FType fieldType = fieldType(declaring, n.id());
        if (fieldType == null) {
            return false;
        }
        List<BeanDef> primary =
                beans().stream()
                        .filter(b -> b.primary() && scope.isSubtype(b.type(), fieldType))
                        .toList();
        return primary.size() == 1 && !mayBe(primary.get(0).type(), target.owner);
    }

    private boolean mayBe(FType bean, FType target) {
        return scope.isSubtype(bean, target) || scope.isSubtype(target, bean);
    }

    private FType fieldType(FType declaring, String field) {
        FMember member = declaring.member(field);
        if (member == null || member.type() == null) {
            return null;
        }
        List<FType> types = scope.named(member.type(), declaring.file, declaring);
        return types.size() == 1 ? types.get(0) : null;
    }

    private List<BeanDef> beansNamed(String name) {
        return beans().stream().filter(b -> name.equals(b.name())).toList();
    }

    private List<BeanDef> beans() {
        if (beans == null) {
            beans = collectBeans();
        }
        return beans;
    }

    private List<BeanDef> collectBeans() {
        List<BeanDef> out = new ArrayList<>();
        for (List<FType> ts : index.typesBySimple.values()) {
            for (FType t : ts) {
                addBeans(t, out);
            }
        }
        return out;
    }

    private void addBeans(FType t, List<BeanDef> out) {
        if (t.beanName != null) {
            out.add(new BeanDef(t, t.beanName, t.annotations.contains(SpringRules.PRIMARY)));
        }
        for (FMethod m : t.methods) {
            addMethodBean(t, m, out);
        }
    }

    private void addMethodBean(FType owner, FMethod m, List<BeanDef> out) {
        String name = owner.beanMethods.get(m.name);
        if (name == null || m.ret == null) {
            return;
        }
        List<FType> types = scope.named(m.ret, owner.file, owner);
        if (types.size() == 1) {
            out.add(new BeanDef(types.get(0), name, m.annotations.contains(SpringRules.PRIMARY)));
        }
    }

    /** True when c is a same-arity overload of target in one hierarchy. */
    boolean overloadOf(FMethod c, FMethod target) {
        return c != target
                && (!"<init>".equals(c.name) || c.owner == target.owner)
                && c.name.equals(target.name)
                && c.params.size() == target.params.size()
                && !FMethod.sameParams(c.params, target.params)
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
        if (s.args.isEmpty() || (s.methodRef && methods.unbound(s, target))) {
            return new Bound(true, null);
        }
        List<List<String>> names = methods.argNames(s);
        boolean reference = s.methodRef;
        if (reference && names.get(0).isEmpty()) {
            return new Bound(true, null);
        }
        List<FMethod> kept =
                siblings.stream()
                        .filter(m ->
                                reference
                                        ? MethodSearch.takes(m, names)
                                        : MethodSearch.fits(m, names))
                        .toList();
        // a generic declaration the target overrides is no overload of it
        if (MethodSearch.fits(target, names)
                && siblings.stream().allMatch(m -> m == target || overridden(m, List.of(target)))) {
            return new Bound(true, null);
        }
        List<FMethod> fitting = kept;
        kept = kept.stream().filter(m -> !overridden(m, fitting)).toList();
        // a method that calls its own name with several overloads calls a sibling, not itself
        boolean self = s.ctx.method == target;
        FMethod chosen = kept.size() == 1 ? kept.get(0) : methods.select(kept, s);
        if (chosen == null) {
            return new Bound(!self && mayBind(kept, target, targets), null);
        }
        boolean same = FMethod.sameParams(chosen.params, target.params);
        return new Bound(same, "overload " + chosen.display());
    }

    /** The overloads that compete with the target at this site. */
    private List<FMethod> rivals(Site s, FMethod target) {
        List<FMethod> siblings = methods.methodsIn(target.owner, target.name, s.argc);
        // overloads the receiver's own ancestry adds are rivals of the target too
        for (FType r : values.receiverTypes(s)) {
            for (FMethod m : methods.methodsIn(r, target.name, s.argc)) {
                if (siblings.stream().noneMatch(x -> FMethod.sameParams(x.params, m.params))) {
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
        boolean fitting = kept.stream().anyMatch(m -> FMethod.sameParams(m.params, target.params));
        boolean all =
                kept.stream()
                        .allMatch(m ->
                                targets.stream()
                                        .anyMatch(t -> FMethod.sameParams(t.params, m.params)));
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
        // the nearest declaration on the receiver's ancestry is the one credited, not the
        // ancestor it overrides
        if (scope.isSubtype(c.owner, target.owner)
                && values.receiverTypes(s).stream().anyMatch(r -> scope.isSubtype(r, c.owner))) {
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
        return recv.stream()
                .anyMatch(r -> scope.isSubtype(target.owner, r) || fragmentOf(target.owner, r));
    }

    /** Whether a repository call reaches a Spring Data fragment implementation by convention. */
    private boolean fragmentOf(FType impl, FType repository) {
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
