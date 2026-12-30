package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The Java tests that reach a target: walked from its methods up through callers in main code and
 * through helpers, set-up methods and base classes in test code, one step at a time.
 */
final class JavaTests {

    private static final Set<String> TEST =
            Set.of(
                    "Test",
                    "ParameterizedTest",
                    "RepeatedTest",
                    "TestFactory",
                    "Property",
                    "ArchTest");

    private static final Set<String> SET_UP =
            Set.of(
                    "BeforeEach",
                    "BeforeAll",
                    "AfterEach",
                    "AfterAll",
                    // JUnit 4
                    "Before",
                    "BeforeClass",
                    "After",
                    "AfterClass",
                    // TestNG
                    "BeforeMethod",
                    "AfterMethod",
                    "BeforeTest",
                    "AfterTest",
                    "BeforeSuite",
                    "AfterSuite");

    /** Main methods one walk may go up from. */
    private static final int BUDGET = UsedBy.ROW_BUDGET;

    private final Lookup lookup;
    private final List<Tests.Found> found = new ArrayList<>();
    private final Set<FMethod> seen = new HashSet<>();
    private final List<Node> next = new ArrayList<>();
    private final Map<FType, List<FType>> subtypes = new HashMap<>();
    private final Map<FType, List<FType>> nested = new HashMap<>();

    /**
     * A method the walk goes up from.
     *
     * @param depth calls made in main code to get here; none for a test helper
     */
    record Node(FMethod method, boolean helper, int depth, boolean target) {}

    static boolean isTest(FMethod m) {
        return annotated(m, TEST);
    }

    JavaTests(Lookup lookup) {
        this.lookup = lookup;
        List<FType> testTypes = lookup.index.testTypes().toList();
        for (FType t : testTypes) {
            for (FType a : lookup.typing.ancestry(t)) {
                subtypes.computeIfAbsent(a, k -> new ArrayList<>()).add(t);
            }
            if (t.outer != null && t.annotations.contains("Nested")) {
                nested.computeIfAbsent(t.outer, k -> new ArrayList<>()).add(t);
            }
        }
    }

    /** The tests a concrete class runs: its own, inherited from base classes and nested. */
    List<FMethod> runs(FType type) {
        if (!concrete(type)) {
            return List.of();
        }
        List<FMethod> out = new ArrayList<>();
        collectTests(type, out);
        collectNestedTests(type, out);
        return out;
    }

    private void collectTests(FType type, List<FMethod> out) {
        List<FMethod> closer = new ArrayList<>();
        for (FType a : lookup.typing.ancestry(type)) {
            for (FMethod m : a.methods) {
                if (isTest(m) && closer.stream().noneMatch(c -> c.overrides(m))) {
                    out.add(m);
                }
            }
            closer.addAll(a.methods);
        }
    }

    private void collectNestedTests(FType outer, List<FMethod> out) {
        for (FType a : lookup.typing.ancestry(outer)) {
            for (FType n : nested.getOrDefault(a, List.of())) {
                if (concrete(n)) {
                    collectTests(n, out);
                    collectNestedTests(n, out);
                }
            }
        }
    }

    private static boolean concrete(FType type) {
        return type != null && !type.isAbstract && !type.isInterface && !type.isAnnotation;
    }

    private static FType top(FType type) {
        FType t = type;
        while (t.outer != null) {
            t = t.outer;
        }
        return t;
    }

    List<Tests.Found> of(Tests.Target target) {
        List<Node> level = new ArrayList<>();
        Stream.concat(
                        target.methods().stream(),
                        target.types().stream().flatMap(t -> t.methods.stream()))
                .filter(seen::add)
                .forEach(m -> level.add(new Node(m, false, 0, true)));
        direct(target);
        List<FMethod> users = users(target);
        for (int steps = 1; !level.isEmpty() || !users.isEmpty(); steps++) {
            Map<FMethod, Node> at = new LinkedHashMap<>();
            level.forEach(n -> at.put(n.method(), n));
            List<FType> named = steps == 1 ? target.named() : List.of();
            // the ways a test reaches a method of the level
            testCalls(at, named, steps);
            int step = steps;
            requests(r -> r.handler() != null && handledBy(r, at.keySet()), step);
            mainCallers(at, named, step);
            users.stream().filter(seen::add).forEach(m -> next.add(new Node(m, false, 1, false)));
            users = List.of();
            level.clear();
            level.addAll(next);
            next.clear();
        }
        return found;
    }

    /** The test code that names a member or a type of the target. */
    private void direct(Tests.Target target) {
        requests(r -> lambda(r) && target.routes().contains(r), 1);
        for (MemberUse u : lookup.memberUses(target.members(), true)) {
            reached(u.ctx(), 1, null);
        }
        for (FType t : target.types()) {
            for (TypeUse u : lookup.typeUses(List.of(t), t.simple, true)) {
                reached(u.ctx(), 1, null);
            }
        }
    }

    /** The main methods that use the target without calling one of its methods. */
    private List<FMethod> users(Tests.Target target) {
        List<FMethod> users = new ArrayList<>(target.users());
        if (target.onward()) {
            lookup.memberUses(target.members(), false).forEach(u -> users.add(u.ctx().method));
            users.addAll(new NamedUses(lookup).users(target.members()));
        }
        for (FType t : target.types()) {
            lookup.typeUses(List.of(t), t.simple, false).forEach(u -> users.add(u.ctx().method));
        }
        users.removeIf(m -> m == null);
        return users;
    }

    private void testCalls(Map<FMethod, Node> at, List<FType> named, int steps) {
        List<FMethod> level = List.copyOf(at.keySet());
        for (Lookup.Hit h : lookup.narrowed(lookup.testCallers(level), named)) {
            // an overload left open counts: a test too many is run, none is missed
            if (!h.open() && !Lookup.sure(h.res()) && !allWalked(h, at)) {
                continue;
            }
            Node node = stepOf(h, at);
            if (node != null) {
                reached(h.site().ctx, steps, node.target() ? null : node);
            }
        }
    }

    private static boolean allWalked(Lookup.Hit h, Map<FMethod, Node> at) {
        return !h.res().how().isEmpty() && at.keySet().containsAll(h.res().candidates());
    }

    /** The node of the level the call goes to: the one it binds, else one of its name. */
    private static Node stepOf(Lookup.Hit h, Map<FMethod, Node> at) {
        for (FMethod bound : h.res().candidates()) {
            if (at.containsKey(bound)) {
                return at.get(bound);
            }
        }
        for (Node n : at.values()) {
            if (n.method().name.equals(h.site().name)) {
                return n;
            }
        }
        return null;
    }

    /** The tests that request a route over HTTP. */
    private void requests(Predicate<Route> wanted, int steps) {
        lookup.testRequests()
                .forEach((route, requests) -> {
                    if (wanted.test(route)) {
                        String via = route.verb() + " " + route.path();
                        requests.forEach(q -> reached(q.by(), steps, via));
                    }
                });
    }

    private static boolean lambda(Route route) {
        return route.handler() == null && route.functional();
    }

    private boolean handledBy(Route route, Set<FMethod> level) {
        return level.stream()
                .filter(m -> m.name.equals(route.handler()))
                .anyMatch(m -> lookup.handles(route, m, m.line));
    }

    private void mainCallers(Map<FMethod, Node> at, List<FType> named, int steps) {
        List<FMethod> level =
                at.values().stream()
                        .filter(n -> !n.helper() && n.depth() < UsedBy.DEPTH)
                        .map(Node::method)
                        .toList();
        for (Lookup.Hit h : lookup.narrowed(lookup.directCallers(level), named)) {
            FMethod by = h.site().ctx.method;
            if (by == null || !Lookup.sure(h.res())) {
                continue;
            }
            int line = h.site().line;
            requests(r -> lambda(r) && lookup.handles(r, by, line), steps + 1);
            if (seen.size() >= BUDGET || !seen.add(by)) {
                continue;
            }
            Node from = stepOf(h, at);
            next.add(new Node(by, false, from == null ? 1 : from.depth() + 1, false));
        }
        for (FMethod by : lookup.mapperCallers(level)) {
            if (seen.size() < BUDGET && seen.add(by)) {
                int depth = at.values().stream().mapToInt(Node::depth).min().orElse(0);
                next.add(new Node(by, false, depth + 1, false));
            }
        }
    }

    /** Test code at that context uses the step: a test is found, anything else is walked on. */
    private void reached(Ctx ctx, int steps, Node via) {
        Ctx at = ctx;
        while (at.method != null
                && !annotated(at.method, TEST)
                && !annotated(at.method, SET_UP)
                && at.method.owner.local
                && at.enclosing != null) {
            at = at.enclosing;
        }
        if (at.method == null) {
            everyTest(at.type, null, steps, via == null ? "fields" : name(via, at.type));
        } else {
            reached(at.method, steps, via == null ? null : name(via, at.method.owner));
        }
    }

    private void reached(FMethod m, int steps, String via) {
        if (annotated(m, TEST)) {
            addTest(m, steps, via);
        } else if (annotated(m, SET_UP)) {
            everyTest(m.owner, m, steps, m.name);
        } else if (seen.add(m)) {
            next.add(new Node(m, true, 0, false));
        }
    }

    private static String name(Node step, FType from) {
        FMethod m = step.method();
        if ("<init>".equals(m.name)) {
            return "new " + m.owner.simple;
        }
        return step.helper() && m.owner == from ? m.name : m.owner.simple + "." + m.name;
    }

    /** The concrete classes whose tests run a test method. */
    private void addTest(FMethod test, int steps, String via) {
        FType owner = top(test.owner);
        if (concrete(owner)) {
            add(owner, test, steps, via);
            return;
        }
        for (FType sub : subtypes.getOrDefault(owner, List.of())) {
            if (concrete(sub) && runs(sub).contains(test)) {
                add(sub, test, steps, via);
            }
        }
    }

    /** A test of a concrete class reached through its set-up, field or a helper. */
    private void addFrom(FType runner, FMethod test, int steps, String via) {
        FType owner = top(test.owner);
        if (owner != runner && concrete(owner) && runs(owner).contains(test)) {
            return;
        }
        add(runner, test, steps, via);
    }

    /**
     * Every test that runs the class's set-up or field initializer: its own and its subclasses'
     * that keep the set-up, with their nested classes.
     */
    private void everyTest(FType type, FMethod setUp, int steps, String via) {
        if (type == null) {
            return;
        }
        List<FType> candidates = new ArrayList<>();
        if (concrete(type)) {
            candidates.add(type);
        }
        for (FType sub : subtypes.getOrDefault(type, List.of())) {
            if (sub != type && concrete(sub)) {
                candidates.add(sub);
            }
        }
        for (FType runner : candidates) {
            if (setUp != null && !keepsSetUp(runner, setUp)) {
                continue;
            }
            for (FMethod test : runs(runner)) {
                addFrom(runner, test, steps, via);
            }
        }
    }

    /** Whether a subclass still runs the base set-up: it keeps it or its override calls super. */
    private boolean keepsSetUp(FType runner, FMethod base) {
        for (FType a : lookup.typing.ancestry(runner)) {
            if (a == base.owner) {
                return true;
            }
            for (FMethod m : a.methods) {
                if (m.overrides(base) && !callsSuper(m)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether an override calls a method of the same name from its superclass. */
    private boolean callsSuper(FMethod override) {
        for (Site s : lookup.sitesOf(override)) {
            if (!s.name.equals(override.name)) {
                continue;
            }
            ReceiverTyping.Res res = lookup.typing.resolve(s);
            for (FMethod c : res.candidates()) {
                if (c.owner != override.owner
                        && c.name.equals(override.name)
                        && lookup.typing.isSubtype(override.owner, c.owner)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void add(FType runner, FMethod test, int steps, String via) {
        found.add(
                new Tests.Found(
                        test.owner.file.path,
                        runner.display(),
                        test.name,
                        test.line,
                        steps,
                        via,
                        runner.file.path));
    }

    private static boolean annotated(FMethod m, Set<String> any) {
        return !Collections.disjoint(m.annotations, any);
    }
}
