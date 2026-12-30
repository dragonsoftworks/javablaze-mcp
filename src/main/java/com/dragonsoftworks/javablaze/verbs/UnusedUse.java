package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.rules.spring.SpringData;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The calls and written names that show a declaration is used, in main or in test code. */
final class UnusedUse {

    record MemberUseInfo(Set<FType> main, Set<FType> test, boolean unresolved) {}

    private final Lookup lookup;
    private final Map<String, MemberUseInfo> memberUseCache = new HashMap<>();
    private final Map<FMethod, Boolean> mainMethods = new IdentityHashMap<>();
    private final Map<FMethod, Boolean> testMethods = new IdentityHashMap<>();
    private final Map<FMethod, Boolean> mainDirect = new IdentityHashMap<>();
    private final Map<FMethod, Boolean> testDirect = new IdentityHashMap<>();
    private final Map<FType, List<Integer>> functionalMain = new IdentityHashMap<>();
    private final Map<FType, List<Integer>> functionalTest = new IdentityHashMap<>();

    UnusedUse(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
    }

    /** Marks the owners a call resolves to, and the constructor arities a lambda call may fit. */
    void markSite(Site s, Set<FType> used, Set<FType> project, boolean main) {
        markSiteType(s, used, project);
        markFunctionalCtor(s, main ? functionalMain : functionalTest);
    }

    private void markSiteType(Site s, Set<FType> used, Set<FType> project) {
        for (FMethod m : lookup.typing.resolve(s).candidates()) {
            if (m.owner != null && project.contains(m.owner)) {
                used.add(m.owner);
            }
        }
    }

    /** Marks the implementations a used Spring Data repository brings by naming convention. */
    void markFragmentImpls(Set<FType> project, Set<FType> main, Set<FType> test) {
        for (FType repository : project) {
            boolean inMain = main.contains(repository);
            boolean inTest = test.contains(repository);
            if ((!inMain && !inTest) || !isRepository(repository)) {
                continue;
            }
            for (FType source : lookup.typing.ancestry(repository)) {
                if (!source.isInterface) {
                    continue;
                }
                markNamedImpls(source.simple + "Impl", source, inMain, inTest, project, main, test);
                markNamedImpls(
                        repository.simple + "Impl", source, inMain, inTest, project, main, test);
            }
        }
    }

    private void markNamedImpls(
            String name,
            FType source,
            boolean inMain,
            boolean inTest,
            Set<FType> project,
            Set<FType> main,
            Set<FType> test) {
        for (FType impl : lookup.index.types(name)) {
            if (impl.isInterface
                    || !project.contains(impl)
                    || !lookup.typing.isSubtype(impl, source)) {
                continue;
            }
            if (inMain) {
                main.add(impl);
            }
            if (inTest) {
                test.add(impl);
            }
        }
    }

    private boolean isRepository(FType type) {
        return lookup.typing.ancestry(type).stream()
                .flatMap(t -> t.supers.stream())
                .anyMatch(s -> s != null && SpringData.isRepository(s));
    }

    /** A constructor called with a lambda or method reference may fit several overloads. */
    private void markFunctionalCtor(Site s, Map<FType, List<Integer>> into) {
        if (!"<init>".equals(s.name)
                || s.args.stream().noneMatch(a -> a instanceof TExpr.Function)) {
            return;
        }
        for (FType t : ctorOwners(s)) {
            into.computeIfAbsent(t, k -> new ArrayList<>()).add(s.argc);
        }
    }

    private Set<FType> ctorOwners(Site s) {
        Set<FType> owners = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FMethod m : lookup.typing.resolve(s).candidates()) {
            if (m.owner != null) {
                owners.add(m.owner);
            }
        }
        if (s.recv instanceof TExpr.Named named) {
            String simple = Names.simple(named.simple());
            for (FType t : lookup.index.types(simple)) {
                if (!t.file.test) {
                    owners.add(t);
                }
            }
        }
        return owners;
    }

    private static boolean functionalCtorUsed(FMethod m, Map<FType, List<Integer>> calls) {
        if (!"<init>".equals(m.name) || m.owner == null) {
            return false;
        }
        for (int argc : calls.getOrDefault(m.owner, List.of())) {
            if (m.arityFits(argc)) {
                return true;
            }
        }
        return false;
    }

    boolean mainMethodUsed(FMethod m) {
        Boolean hit = mainMethods.get(m);
        if (hit == null) {
            hit = mainDirect(m) || functionalCtorUsed(m, functionalMain) || siblingUsed(m, true);
            mainMethods.put(m, hit);
        }
        return hit;
    }

    boolean testMethodUsed(FMethod m) {
        Boolean hit = testMethods.get(m);
        if (hit == null) {
            hit = testDirect(m) || functionalCtorUsed(m, functionalTest) || siblingUsed(m, false);
            testMethods.put(m, hit);
        }
        return hit;
    }

    private boolean mainDirect(FMethod m) {
        return mainDirect.computeIfAbsent(m, k -> !lookup.directCallers(List.of(k)).isEmpty());
    }

    private boolean testDirect(FMethod m) {
        return testDirect.computeIfAbsent(m, k -> !lookup.testCallers(List.of(k)).isEmpty());
    }

    /**
     * A call to the same-name, same-arity overloads on the owner leaves the overload open, so it
     * may bind to this one.
     */
    private boolean siblingUsed(FMethod m, boolean main) {
        if (m.owner == null) {
            return false;
        }
        List<FMethod> overloads = new ArrayList<>();
        for (FMethod o : m.owner.methods) {
            if (o.name.equals(m.name) && o.params.size() == m.params.size()) {
                overloads.add(o);
            }
        }
        if (overloads.size() < 2) {
            return false;
        }
        if ("<init>".equals(m.name)) {
            // a constructor may take a function whose type is not known
            return overloads.stream()
                    .anyMatch(o -> o != m && (main ? mainDirect(o) : testDirect(o)));
        }
        List<Lookup.Hit> hits =
                main ? lookup.directCallers(overloads) : lookup.testCallers(overloads);
        return hits.stream().anyMatch(h -> h.tag() == null);
    }

    boolean[] memberUsed(FType owner, FMember f) {
        MemberUseInfo info = memberUseInfo(f.name());
        boolean main = info.main().contains(owner);
        boolean test = info.test().contains(owner);
        for (FMethod g : owner.lombokMethods(f.name())) {
            if (!main && mainMethodUsed(g)) {
                main = true;
            }
            if (!main && testMethodUsed(g)) {
                test = true;
            }
        }
        return new boolean[] {main, test};
    }

    MemberUseInfo memberUseInfo(String name) {
        MemberUseInfo hit = memberUseCache.get(name);
        if (hit != null) {
            return hit;
        }
        Set<FType> main = new HashSet<>();
        Set<FType> test = new HashSet<>();
        boolean unresolved = collectMemberUses(lookup.index.memberUses(name), main);
        unresolved |= collectMemberUses(lookup.index.testMemberUses(name), test);
        hit = new MemberUseInfo(main, test, unresolved);
        memberUseCache.put(name, hit);
        return hit;
    }

    private boolean collectMemberUses(List<MemberUse> uses, Set<FType> owners) {
        boolean unresolved = false;
        for (MemberUse u : uses) {
            List<FType> found = lookup.typing.memberOwners(u);
            if (found.isEmpty()) {
                unresolved = true;
            } else {
                owners.addAll(found);
            }
        }
        return unresolved;
    }
}
