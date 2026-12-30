package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.LibrarySignatures;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Which source types a written name can mean from one place, and how they inherit. */
final class TypeScope {

    private final SourceIndex index;

    TypeScope(SourceIndex index) {
        this.index = Objects.requireNonNull(index);
    }

    private final Map<FType, List<FType>> supersMemo = new IdentityHashMap<>();

    /**
     * javaClassInScope: own file, single import, same package, on-demand import; several equally
     * near = all.
     */
    List<FType> typeInScope(String simple, FFile file, FType from) {
        List<FType> all = index.types(simple, file);
        if (all.isEmpty()) {
            return List.of();
        }
        List<FType> enclosing = memberOfEnclosing(all, from);
        if (!enclosing.isEmpty()) {
            return enclosing;
        }
        List<FType> own = all.stream().filter(t -> t.file == file && t.outer == null).toList();
        if (!own.isEmpty()) {
            return own;
        }
        String single = file.single.get(simple);
        if (single != null) {
            return Optional.ofNullable(index.type(single, file)).map(List::of).orElseGet(List::of);
        }
        List<FType> imported =
                file.staticSingles.getOrDefault(simple, Set.of()).stream()
                        .flatMap(owner -> memberOf(owner, all, file).stream())
                        .distinct()
                        .toList();
        if (!imported.isEmpty()) {
            return imported;
        }
        return samePackageOrDemand(all, file);
    }

    /** A candidate nested in an enclosing type or inherited by one. */
    private List<FType> memberOfEnclosing(List<FType> all, FType from) {
        for (FType t = from; t != null; t = t.outer) {
            List<FType> hit = memberOf(t, all);
            if (!hit.isEmpty()) {
                return hit;
            }
        }
        return List.of();
    }

    private static List<FType> nestedIn(List<FType> all, FType owner) {
        for (FType m : all) {
            if (m.outer == owner) {
                return List.of(m);
            }
        }
        return List.of();
    }

    private List<FType> samePackageOrDemand(List<FType> all, FFile file) {
        List<FType> local =
                all.stream().filter(t -> t.outer == null && t.file.pkg.equals(file.pkg)).toList();
        if (!local.isEmpty()) {
            return onePerFullName(local, file);
        }
        List<FType> demand = new ArrayList<>();
        all.stream()
                .filter(t -> t.outer == null && file.demand.contains(t.file.pkg))
                .forEach(demand::add);
        Stream.concat(file.demand.stream(), file.staticDemand.stream())
                .forEach(owner -> demand.addAll(memberOf(owner, all, file)));
        return onePerFullName(demand.stream().distinct().toList(), file);
    }

    /** A candidate nested in the type of that full name or inherited by it, as imports see it. */
    private List<FType> memberOf(String owner, List<FType> all, FFile file) {
        FType type = index.type(owner, file);
        return type == null ? List.of() : memberOf(type, all);
    }

    /** A candidate nested in the type, else in the nearest of its supertypes. */
    private List<FType> memberOf(FType owner, List<FType> all) {
        if (all.stream().allMatch(t -> t.outer == null)) {
            return List.of();
        }
        for (FType a : ancestry(owner)) {
            List<FType> hit = nestedIn(all, a);
            if (!hit.isEmpty()) {
                return hit;
            }
        }
        return List.of();
    }

    /** The nearest copy for each full name; different full names all stay. */
    private List<FType> onePerFullName(List<FType> candidates, FFile file) {
        Map<String, List<FType>> byFqn = new LinkedHashMap<>();
        for (FType t : candidates) {
            byFqn.computeIfAbsent(t.fqn, k -> new ArrayList<>()).add(t);
        }
        List<FType> out = new ArrayList<>();
        for (List<FType> group : byFqn.values()) {
            FType pick = SourceIndex.nearest(group, file);
            if (pick != null) {
                out.add(pick);
            }
        }
        return out;
    }

    /** javaSupertypesOf, resolved in the declaring file's scope. */
    List<FType> supertypes(FType t) {
        List<FType> hit = supersMemo.get(t);
        if (hit != null) {
            return hit;
        }
        supersMemo.put(t, List.of());
        List<FType> out = new ArrayList<>();
        for (int i = 0; i < t.supers.size(); i++) {
            out.addAll(superType(t, i));
        }
        supersMemo.put(t, out);
        return out;
    }

    /** A written supertype: a qualified one names its outer type first, then the nested type. */
    List<FType> superType(FType t, int i) {
        String simple = t.supers.get(i);
        String path = t.superPaths.get(i);
        if (simple != null && path != null && path.contains(".")) {
            // regex: splits a written dotted type name
            List<FType> qualified = qualified(path.split("\\."), t.file, t.outer);
            if (!qualified.isEmpty()) {
                return qualified;
            }
        }
        return typeInScope(simple, t.file, t.outer);
    }

    List<FType> qualified(String[] ids, FFile file, FType from) {
        FType whole = index.type(String.join(".", ids), file);
        if (whole != null) {
            return List.of(whole);
        }
        List<FType> cur = typeInScope(ids[0], file, from);
        int at = 1;
        if (cur.isEmpty()) {
            // behind its package, the outer type of one it inherits
            for (int k = ids.length - 1; k > 1 && cur.isEmpty(); k--) {
                FType outer = index.type(String.join(".", Arrays.copyOf(ids, k)), file);
                cur = outer == null ? List.of() : List.of(outer);
                at = k;
            }
        }
        for (int k = at; k < ids.length && !cur.isEmpty(); k++) {
            List<FType> next = new ArrayList<>();
            List<FType> all = index.types(ids[k], file);
            for (FType o : cur) {
                // the type's own, else one it inherits
                next.addAll(memberOf(o, all));
            }
            cur = next;
        }
        return cur.size() == 1 && ids.length > 1 ? cur : List.of();
    }

    /** The types a written name stands for there, dotted or not. */
    List<FType> named(String name, FFile file, FType from) {
        return name.indexOf('.') < 0
                ? typeInScope(name, file, from)
                // regex: splits a written dotted type name
                : qualified(name.split("\\."), file, from);
    }

    /**
     * The library type a written name stands for there, by the imports of the file; null when it is
     * none that is known.
     */
    @Nullable FType library(String name, FFile file) {
        if (file.library) {
            return LibraryTypes.named(name);
        }
        Map<String, @Nullable FType> known = library.computeIfAbsent(file, f -> new HashMap<>());
        if (!known.containsKey(name)) {
            known.put(name, outside(name, file));
        }
        return known.get(name);
    }

    private final Map<FFile, Map<String, @Nullable FType>> library = new IdentityHashMap<>();

    private Set<String> packages;

    /** Whether the project has a type in that package. */
    boolean hasPackage(String pkg) {
        if (packages == null) {
            Set<String> found = new HashSet<>();
            for (FFile file : index.files()) {
                if (!file.pkg.isEmpty()) {
                    found.add(file.pkg);
                }
            }
            packages = found;
        }
        return packages.contains(pkg);
    }

    private Set<String> roots;

    /** Whether a type of that full name comes from others: no package of the project is near it. */
    boolean foreign(String fullName, FFile file) {
        if (roots == null) {
            hasPackage("");
            roots = packages.stream().map(TypeScope::root).collect(Collectors.toSet());
        }
        return index.type(fullName, file) == null && !roots.contains(root(fullName));
    }

    /** The first two segments of a package, which name who writes it. */
    private static String root(String pkg) {
        int first = pkg.indexOf('.');
        int second = first < 0 ? -1 : pkg.indexOf('.', first + 1);
        return second < 0 ? pkg : pkg.substring(0, second);
    }

    private static @Nullable FType outside(String name, FFile file) {
        int dot = name.indexOf('.');
        if (dot < 0) {
            return imported(name, file);
        }
        FType outer = imported(name.substring(0, dot), file);
        return LibraryTypes.named(outer == null ? name : outer.fqn + name.substring(dot));
    }

    private static @Nullable FType imported(String simple, FFile file) {
        String single = file.single.get(simple);
        if (single != null) {
            return LibraryTypes.named(single);
        }
        for (String owner : file.staticSingles.getOrDefault(simple, Set.of())) {
            FType nested = LibraryTypes.named(owner + "." + simple);
            if (nested != null) {
                return nested;
            }
        }
        for (String from : file.demand) {
            FType found = LibraryTypes.named(from + "." + simple);
            if (found != null) {
                return found;
            }
        }
        // a file that leaves the import out still means the one type known by that name
        return LibraryTypes.named(
                LibrarySignatures.names(simple)
                        ? LibrarySignatures.fullName(simple)
                        : "java.lang." + simple);
    }

    List<FType> typeInScopeStatic(String simple, Ctx ctx) {
        List<FType> out = new ArrayList<>(index.types(simple, ctx.file));
        return out.size() <= 1 ? out : typeInScope(simple, ctx.file, ctx.type);
    }

    /**
     * The types a static import brings the name from: the single import, else every on-demand one.
     */
    List<FType> staticOwnersOf(String id, Ctx ctx) {
        List<FType> out = new ArrayList<>();
        for (String owner : ctx.file.staticOwners(id)) {
            FType exact = index.type(owner, ctx.file);
            if (exact != null) {
                out.add(exact);
            } else if (LibraryTypes.named(owner) == null) {
                out.addAll(typeInScopeStatic(Names.simple(owner), ctx));
            }
        }
        return out;
    }

    /** The library types a static import brings the name from. */
    List<FType> libraryOwnersOf(String id, FFile file) {
        return file.staticOwners(id).stream()
                .map(LibraryTypes::named)
                .filter(Objects::nonNull)
                .toList();
    }

    /** The nearest of the type and its source ancestors that declares the member. */
    Optional<FType> declarer(FType t, String member) {
        return ancestry(t).stream().filter(a -> a.member(member) != null).findFirst();
    }

    /** Type and all its source ancestors, nearest first. */
    List<FType> ancestry(FType t) {
        List<FType> out = new ArrayList<>();
        Deque<FType> q = new ArrayDeque<>(List.of(t));
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!q.isEmpty() && seen.size() < 40) {
            FType x = q.poll();
            if (seen.add(x)) {
                out.add(x);
                q.addAll(supertypes(x));
            }
        }
        return out;
    }

    boolean isSubtype(FType sub, FType sup) {
        return ancestry(sub).contains(sup);
    }

    /** Supertypes every class or record has, which declare no call target of the project type. */
    private static final Set<String> IMPLICIT_OUTSIDE_SUPERS =
            Set.of("Object", "Record", "Enum", "Serializable", "Cloneable");

    /**
     * True when a source type inherits from a type outside the sources (a library supertype whose
     * methods have no declaration in the checkout).
     */
    boolean hasOutsideSuper(FType t) {
        if (t == null) {
            return false;
        }
        for (FType a : ancestry(t)) {
            for (int i = 0; i < a.supers.size(); i++) {
                String s = a.supers.get(i);
                if (s != null
                        && !IMPLICIT_OUTSIDE_SUPERS.contains(s)
                        && superType(a, i).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a source type inherits from a type nothing is known of: it may be anything. */
    boolean hasUnknownSuper(@Nullable FType t) {
        return t != null
                && ancestry(t).stream()
                        .anyMatch(a ->
                                IntStream.range(0, a.supers.size())
                                        .anyMatch(i -> unknownSuper(a, i)));
    }

    /**
     * Whether a type outside the sources, known by name, may be above a source type unwritten: one
     * that the language adds, or any when a supertype is unknown.
     */
    boolean mayExtendOutside(FType t, String outside) {
        return IMPLICIT_OUTSIDE_SUPERS.contains(outside)
                || t.isEnum && "Comparable".equals(outside)
                || hasUnknownSuper(t);
    }

    private boolean unknownSuper(FType t, int at) {
        String path = t.superPaths.get(at);
        return path != null
                && !IMPLICIT_OUTSIDE_SUPERS.contains(t.supers.get(at))
                && superType(t, at).isEmpty()
                && library(path, t.file) == null;
    }

    /**
     * A call on a source type that names a method no source type of its hierarchy declares, while
     * the hierarchy inherits from a library supertype: it is a library call on the receiver type.
     */
    boolean librarySupertypeCall(FType t, String name) {
        if (t == null || !hasOutsideSuper(t)) {
            return false;
        }
        for (FType a : ancestry(t)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)) {
                    return false;
                }
            }
        }
        return true;
    }
}
