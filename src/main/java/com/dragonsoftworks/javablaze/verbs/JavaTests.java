package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.ArrayList;
import java.util.Collections;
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
record JavaTests(
        Lookup lookup, List<Tests.Found> found, Set<FMethod> seen, List<JavaTests.Node> next) {

    private static final Set<String> TEST =
            Set.of(
                    "Test",
                    "ParameterizedTest",
                    "RepeatedTest",
                    "TestFactory",
                    "Property",
                    "ArchTest");

    private static final Set<String> SET_UP = Set.of("BeforeEach", "BeforeAll");

    /** Main methods one walk may go up from. */
    private static final int BUDGET = UsedBy.ROW_BUDGET;

    /**
     * A method the walk goes up from.
     *
     * @param depth calls made in main code to get here; none for a test helper
     */
    record Node(FMethod method, boolean helper, int depth, boolean target) {}

    JavaTests(Lookup lookup) {
        this(lookup, new ArrayList<>(), new HashSet<>(), new ArrayList<>());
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
            List<FMethod> bound = h.res().candidates();
            // an overload left open is sure when every one of them is walked
            boolean sure = !h.res().how().isEmpty() && at.keySet().containsAll(bound);
            if (!sure && !Lookup.sure(h.res())) {
                continue;
            }
            Node node = stepOf(h, at);
            if (node != null) {
                reached(h.site().ctx, steps, node.target() ? null : node);
            }
        }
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
            FMethod to = h.res().candidates().get(0);
            Node from = at.get(to);
            next.add(new Node(by, false, from == null ? 1 : from.depth() + 1, false));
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
            add(m.owner, m, steps, via);
        } else if (annotated(m, SET_UP)) {
            everyTest(m.owner, m.name, steps, m.name);
        } else if (seen.add(m)) {
            next.add(new Node(m, true, 0, false));
        }
    }

    private static String name(Node step, FType from) {
        FMethod m = step.method();
        if (m.name.equals(m.owner.simple)) {
            return "new " + m.owner.simple;
        }
        return step.helper() && m.owner == from ? m.name : m.owner.simple + "." + m.name;
    }

    /** Every test of a class, of its subclasses that keep the set-up, and of its nested classes. */
    private void everyTest(FType type, String setUp, int steps, String via) {
        if (type == null) {
            return;
        }
        List<FType> all = lookup.index.testTypes().toList();
        List<FType> run = new ArrayList<>();
        all.stream()
                .filter(t -> t == type || lookup.typing.isSubtype(t, type))
                .filter(t -> t == type || t.methods.stream().noneMatch(m -> m.name.equals(setUp)))
                .forEach(run::add);
        List.copyOf(run).forEach(outer -> addNested(outer, all, run));
        for (FType t : run) {
            t.methods.stream().filter(m -> annotated(m, TEST)).forEach(m -> add(t, m, steps, via));
        }
    }

    private static void addNested(FType outer, List<FType> all, List<FType> run) {
        for (FType t : all) {
            if (t.outer == outer && t.annotations.contains("Nested") && !run.contains(t)) {
                run.add(t);
                addNested(t, all, run);
            }
        }
    }

    private void add(FType type, FMethod test, int steps, String via) {
        found.add(
                new Tests.Found(type.file.path, type.display(), test.name, test.line, steps, via));
    }

    /** Whether the method is run as a test. */
    static boolean test(FMethod m) {
        return annotated(m, TEST);
    }

    private static boolean annotated(FMethod m, Set<String> any) {
        return !Collections.disjoint(m.annotations, any);
    }
}
