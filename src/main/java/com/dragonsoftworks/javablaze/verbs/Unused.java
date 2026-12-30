package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@code unused}: declarations no main or test code uses, declarations only tests use, and routes
 * no web caller in this repo reaches.
 */
final class Unused {

    private record Entry(FType owner, Reply.Row row) {}

    private record RouteRow(Route route, String owner, String pkg, Reply.Row row) {}

    private record Analysis(
            List<Entry> unused, List<Entry> tests, List<RouteRow> routes, boolean web) {}

    private record Scope(
            List<FType> mainTypes,
            List<FType> testTypes,
            Set<FType> projectTypes,
            Set<FType> allProjectTypes) {}

    private record Uses(Set<FType> main, Set<FType> test) {}

    private static final Comparator<Reply.Row> ROW_ORDER =
            Comparator.comparing(Reply.Row::file)
                    .thenComparingInt(Reply.Row::line)
                    .thenComparing(Reply.Row::text);

    private final Lookup lookup;
    private final UnusedRules rules;
    private final UnusedUse use;
    private final UnusedText text;
    private Analysis analysis;
    private Map<String, Integer> typeCounts = Map.of();

    Unused(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
        this.rules = new UnusedRules(lookup);
        this.use = new UnusedUse(lookup);
        this.text = new UnusedText(lookup);
    }

    String of(String prefix, int page) {
        Analysis a = analysis();
        String wanted = Objects.requireNonNullElse(prefix, "").strip();
        List<Reply.Row> unused = rows(a.unused(), wanted);
        List<Reply.Row> tests = rows(a.tests(), wanted);
        List<Reply.Row> routes =
                a.routes().stream()
                        .filter(r -> matches(r.owner(), r.pkg(), wanted))
                        .map(RouteRow::row)
                        .sorted(ROW_ORDER)
                        .toList();
        StringBuilder out = new StringBuilder();
        boolean any = false;
        if (!unused.isEmpty()) {
            Reply.section(out, "unused", unused, page);
            any = true;
        }
        if (!tests.isEmpty()) {
            Reply.section(out, "used only by tests", tests, page);
            any = true;
        }
        if (!routes.isEmpty()) {
            Reply.section(out, "routes with no caller in this repo", routes, page);
            any = true;
        }
        if (!any) {
            out.append("unused (0)\n");
        }
        return out.toString();
    }

    private static List<Reply.Row> rows(List<Entry> entries, String prefix) {
        return entries.stream()
                .filter(e -> matches(e.owner().display(), e.owner().file.pkg, prefix))
                .map(Entry::row)
                .sorted(ROW_ORDER)
                .toList();
    }

    private static boolean matches(String type, String pkg, String prefix) {
        if (prefix.isEmpty()) {
            return true;
        }
        boolean inPkg = pkg != null && (pkg.equals(prefix) || pkg.startsWith(prefix + "."));
        return inPkg
                || type != null
                        && (type.equals(prefix)
                                || type.startsWith(prefix)
                                || type.startsWith(prefix + ".")
                                || Names.simple(type).startsWith(prefix));
    }

    private synchronized Analysis analysis() {
        if (analysis == null) {
            analysis = build();
        }
        return analysis;
    }

    private Analysis build() {
        Set<String> blocked = new HashSet<>(text.names());
        Scope scope = scope();
        rules.findFrameworkTypes(scope.mainTypes());
        addUnresolvedTypeNames(scope, blocked);
        Uses uses = uses(scope);
        typeCounts = countTypes(scope.mainTypes());
        Set<FMethod> overrides = rules.overrides(scope.allProjectTypes());
        Set<FType> sensitive = rules.sensitiveTypes(scope.mainTypes());
        List<Entry> unused = new ArrayList<>();
        List<Entry> tests = new ArrayList<>();
        Set<FType> listedTypes = identitySet();
        collectTypeEntries(scope, blocked, uses, unused, tests, listedTypes);
        collectMemberEntries(scope, blocked, overrides, sensitive, listedTypes, unused, tests);
        return new Analysis(
                sorted(unused), sorted(tests), routeRows(), !lookup.index.webFiles().isEmpty());
    }

    private Scope scope() {
        List<FType> mainTypes = new ArrayList<>();
        Set<FType> projectTypes = identitySet();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                if (standalone(t)) {
                    mainTypes.add(t);
                    projectTypes.add(t);
                }
            }
        }
        List<FType> testTypes = lookup.index.testTypes().toList();
        Set<FType> all = identitySet();
        all.addAll(projectTypes);
        for (FType t : testTypes) {
            if (standalone(t)) {
                all.add(t);
            }
        }
        return new Scope(mainTypes, testTypes, projectTypes, all);
    }

    static boolean standalone(FType t) {
        return !t.local && !t.synthetic && !t.simple.startsWith("<anon");
    }

    private void addUnresolvedTypeNames(Scope scope, Set<String> blocked) {
        for (String simple : simples(scope.mainTypes())) {
            if (hasUnresolved(lookup.index.typeUses(simple))
                    || hasUnresolved(lookup.index.testTypeUses(simple))) {
                blocked.add(simple);
            }
        }
    }

    private static Set<String> simples(List<FType> types) {
        Set<String> out = new LinkedHashSet<>();
        for (FType t : types) {
            out.add(t.simple);
        }
        return out;
    }

    private boolean hasUnresolved(List<TypeUse> uses) {
        return uses.stream().anyMatch(u -> lookup.typing.typesNamed(u).isEmpty());
    }

    private Uses uses(Scope scope) {
        Uses uses = new Uses(identitySet(), identitySet());
        for (String simple : simples(scope.mainTypes())) {
            addTypeUses(lookup.index.typeUses(simple), scope.projectTypes(), uses.main());
            addTypeUses(lookup.index.testTypeUses(simple), scope.projectTypes(), uses.test());
        }
        lookup.index
                .allSites()
                .forEach(s -> use.markSite(s, uses.main(), scope.projectTypes(), true));
        lookup.index
                .allTestSites()
                .forEach(s -> use.markSite(s, uses.test(), scope.projectTypes(), false));
        addAncestors(scope.mainTypes(), scope.projectTypes(), uses.main());
        addAncestors(scope.testTypes(), scope.projectTypes(), uses.test());
        addAnnotationUses(scope, uses);
        return uses;
    }

    private void addTypeUses(List<TypeUse> found, Set<FType> project, Set<FType> used) {
        for (TypeUse u : found) {
            for (FType t : lookup.typing.typesNamed(u)) {
                if (project.contains(t)) {
                    used.add(t);
                }
            }
        }
    }

    private void addAncestors(List<FType> types, Set<FType> project, Set<FType> used) {
        for (FType t : types) {
            List<FType> ancestry = lookup.typing.ancestry(t);
            for (FType a : ancestry.subList(1, ancestry.size())) {
                if (project.contains(a)) {
                    used.add(a);
                }
            }
        }
    }

    private void addAnnotationUses(Scope scope, Uses uses) {
        Set<String> mainAnnotations = new HashSet<>();
        Set<String> testAnnotations = new HashSet<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                rules.collectAnnotations(t, mainAnnotations);
            }
        }
        for (FType t : scope.testTypes()) {
            rules.collectAnnotations(t, testAnnotations);
        }
        for (FType t : scope.projectTypes()) {
            if (mainAnnotations.contains(t.simple)) {
                uses.main().add(t);
            }
            if (testAnnotations.contains(t.simple)) {
                uses.test().add(t);
            }
        }
    }

    private static Map<String, Integer> countTypes(List<FType> mainTypes) {
        Map<String, Integer> counts = new HashMap<>();
        for (FType t : mainTypes) {
            counts.merge(t.simple, 1, Integer::sum);
        }
        return counts;
    }

    private void collectTypeEntries(
            Scope scope,
            Set<String> blocked,
            Uses uses,
            List<Entry> unused,
            List<Entry> tests,
            Set<FType> listedTypes) {
        for (FType t : scope.mainTypes()) {
            if (rules.skipType(t, blocked)) {
                continue;
            }
            if (uses.main().contains(t) || UnusedRules.starts(t)) {
                continue;
            }
            if (uses.test().contains(t)) {
                tests.add(new Entry(t, typeRow(t)));
            } else {
                unused.add(new Entry(t, typeRow(t)));
            }
            listedTypes.add(t);
        }
    }

    private void collectMemberEntries(
            Scope scope,
            Set<String> blocked,
            Set<FMethod> overrides,
            Set<FType> sensitive,
            Set<FType> listedTypes,
            List<Entry> unused,
            List<Entry> tests) {
        for (FType t : scope.mainTypes()) {
            if (rules.skipType(t, blocked) || listedTypes.contains(t)) {
                continue;
            }
            boolean sensitiveType = sensitive.contains(t);
            collectMethods(t, blocked, overrides, sensitiveType, unused, tests);
            collectFields(t, blocked, sensitiveType, unused, tests);
        }
    }

    private void collectMethods(
            FType t,
            Set<String> blocked,
            Set<FMethod> overrides,
            boolean sensitiveType,
            List<Entry> unused,
            List<Entry> tests) {
        for (FMethod m : t.methods) {
            if (!rules.candidateMethod(t, m, blocked, overrides, sensitiveType)) {
                continue;
            }
            boolean usedMain = use.mainMethodUsed(m);
            boolean usedTest = !usedMain && use.testMethodUsed(m);
            if (usedMain) {
                continue;
            }
            if (usedTest) {
                tests.add(new Entry(t, methodRow(m)));
            } else {
                unused.add(new Entry(t, methodRow(m)));
            }
        }
    }

    private void collectFields(
            FType t,
            Set<String> blocked,
            boolean sensitiveType,
            List<Entry> unused,
            List<Entry> tests) {
        for (FMember f : t.members) {
            if (!rules.candidateMember(t, f, blocked, sensitiveType)) {
                continue;
            }
            if (use.memberUseInfo(f.name()).unresolved()) {
                continue;
            }
            boolean[] used = use.memberUsed(t, f);
            if (used[0]) {
                continue;
            }
            if (used[1]) {
                tests.add(new Entry(t, memberRow(t, f)));
            } else {
                unused.add(new Entry(t, memberRow(t, f)));
            }
        }
    }

    private static List<Entry> sorted(List<Entry> entries) {
        List<Entry> out = new ArrayList<>(entries);
        out.sort(
                Comparator.comparing((Entry e) -> e.row().file())
                        .thenComparingInt(e -> e.row().line())
                        .thenComparing(e -> e.row().text()));
        return out;
    }

    private List<RouteRow> routeRows() {
        if (lookup.index.webFiles().isEmpty()) {
            return List.of();
        }
        Set<Route> called = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Join.Edge e : lookup.webEdges()) {
            called.add(e.route());
        }
        for (PathRef p : lookup.index.pathRefs()) {
            called.add(p.route());
        }
        called.addAll(lookup.testRequests().keySet());
        for (Route r : lookup.index.routes()) {
            if (text.pathText().contains(r.path()) || linked(r.path())) {
                called.add(r);
            }
        }
        Map<String, String> packages = new HashMap<>();
        for (FFile f : lookup.index.files()) {
            packages.put(Lookup.rel(f.path), f.pkg);
        }
        List<RouteRow> out = new ArrayList<>();
        for (Route r : lookup.index.routes()) {
            if (called.contains(r)) {
                continue;
            }
            List<FMethod> handlers = lookup.handlerMethods(r);
            String owner = r.owner();
            String pkg = packages.get(Lookup.rel(r.file()));
            if (!handlers.isEmpty()) {
                FType t = handlers.get(0).owner;
                owner = t.display();
                pkg = t.file.pkg;
            }
            out.add(new RouteRow(r, owner, pkg, EntryPoints.routeRow(r)));
        }
        out.sort(
                Comparator.comparing((RouteRow r) -> r.row().file())
                        .thenComparingInt(r -> r.row().line())
                        .thenComparing(r -> r.route().verb())
                        .thenComparing(r -> r.route().path()));
        return out;
    }

    /** Whether main code writes the start of the path, to add the rest of a link to it. */
    private boolean linked(String path) {
        return text.linkStarts().stream().anyMatch(path::startsWith);
    }

    private Reply.Row typeRow(FType t) {
        String subject = typeCounts.getOrDefault(t.simple, 0) > 1 ? t.fqn : t.display();
        return Lookup.row(t.file.path, t.line, subject);
    }

    private static Reply.Row methodRow(FMethod m) {
        return Lookup.row(m.owner.file.path, m.line, m.display());
    }

    private static Reply.Row memberRow(FType owner, FMember f) {
        return Lookup.row(owner.file.path, f.line(), owner.display() + "." + f.name());
    }

    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }
}
