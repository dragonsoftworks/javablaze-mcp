package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** String constants of project types, resolved across files, supers and imports. */
final class TestConsts {

    record Found(boolean there, @Nullable String value) {
        static Found missing() {
            return new Found(false, null);
        }

        static Found unknown() {
            return new Found(true, null);
        }
    }

    private final SourceIndex index;
    private final Map<FType, Map<String, ArgExpr>> defs;
    private final Map<FMethod, Map<String, ArgExpr>> locals;
    private final Map<FMethod, ArgExpr> returns;
    private final Map<FType, Map<String, Found>> cache = new IdentityHashMap<>();
    private final Set<String> active = new HashSet<>();

    TestConsts(
            SourceIndex index,
            Map<FType, Map<String, ArgExpr>> defs,
            Map<FMethod, Map<String, ArgExpr>> locals,
            Map<FMethod, ArgExpr> returns) {
        this.index = Objects.requireNonNull(index);
        this.defs = Objects.requireNonNull(defs);
        this.locals = Objects.requireNonNull(locals);
        this.returns = Objects.requireNonNull(returns);
    }

    /** The one returned expression of a source method, else null. */
    @Nullable ArgExpr returned(FMethod method) {
        return returns.get(method);
    }

    /** The source method a call names, from its receiver, type or static import; else null. */
    @Nullable FMethod target(ArgExpr.Call call, FType type, @Nullable FMethod method) {
        String name = call.name();
        int argc = call.args().size();
        if (call.recv() == null) {
            FMethod own = findMethod(type, name, argc, new HashSet<>());
            if (own != null) {
                return own;
            }
            return importedMethod(type.file, name, argc);
        }
        FType owner = receiverType(call.recv(), type);
        return owner == null ? null : findMethod(owner, name, argc, new HashSet<>());
    }

    private @Nullable FMethod importedMethod(FFile file, String name, int argc) {
        String owner = file.staticMembers.get(name);
        if (owner != null) {
            FType t = findStaticOwner(file, owner);
            FMethod found = findMethod(t, name, argc, new HashSet<>());
            if (found != null) {
                return found;
            }
        }
        for (String star : file.staticOwners) {
            FMethod found = findMethod(findStaticOwner(file, star), name, argc, new HashSet<>());
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private FType findStaticOwner(FFile file, String simple) {
        String path = file.staticPaths.get(simple);
        return findType(index, path != null ? path : simple, file);
    }

    private @Nullable FType receiverType(ArgExpr recv, FType from) {
        if (recv instanceof ArgExpr.Ref r) {
            FType type = findType(index, r.id(), from.file);
            return type != null ? type : fieldType(from, r.id(), new HashSet<>());
        }
        if (recv instanceof ArgExpr.Qual q) {
            FType type = findType(index, String.join(".", q.ids()), from.file);
            if (type != null) {
                return type;
            }
            return q.ids().isEmpty() ? null : fieldType(from, q.ids().get(0), new HashSet<>());
        }
        return null;
    }

    private @Nullable FType fieldType(FType type, String field, Set<FType> seen) {
        if (type == null || !seen.add(type)) {
            return null;
        }
        for (FType t = type; t != null; t = t.outer) {
            FMember m = t.member(field);
            if (m != null && m.type() != null) {
                FType found = findType(index, m.type(), t.file);
                if (found != null) {
                    return found;
                }
            }
        }
        for (String sup : type.supers) {
            FType found = fieldType(findType(index, sup, type.file), field, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private @Nullable FMethod findMethod(FType type, String name, int argc, Set<FType> seen) {
        if (type == null || !seen.add(type)) {
            return null;
        }
        for (FMethod m : type.methods) {
            if (m.name.equals(name) && m.arityFits(argc)) {
                return m;
            }
        }
        for (String sup : type.supers) {
            FMethod found = findMethod(findType(index, sup, type.file), name, argc, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The value of a local variable of that method, else missing. */
    Found local(@Nullable FMethod method, String name) {
        if (method == null) {
            return Found.missing();
        }
        Map<String, ArgExpr> map = locals.get(method);
        if (map == null || !map.containsKey(name)) {
            return Found.missing();
        }
        String value = evaluate(map.get(name), method.owner, method.owner.file, method);
        return value == null ? Found.unknown() : new Found(true, value);
    }

    Found simple(FType type, String name) {
        Found scope = inScope(type, name);
        if (scope.there()) {
            return scope;
        }
        Found imported = imported(type.file, name);
        return imported.there() ? imported : Found.missing();
    }

    Found qualified(FType type, List<String> ids) {
        if (ids.size() < 2) {
            return ids.isEmpty() ? Found.missing() : simple(type, ids.get(0));
        }
        String member = ids.get(ids.size() - 1);
        String path = String.join(".", ids.subList(0, ids.size() - 1));
        FType owner = findType(index, path, type.file);
        return owner == null ? Found.missing() : field(owner, member);
    }

    private Found imported(FFile file, String name) {
        String owner = file.staticMembers.get(name);
        if (owner != null) {
            Found f = fieldOf(owner, name, file);
            if (f.there()) {
                return f;
            }
        }
        for (String star : file.staticOwners) {
            Found f = fieldOf(star, name, file);
            if (f.there()) {
                return f;
            }
        }
        return Found.missing();
    }

    private Found fieldOf(String ownerSimple, String member, FFile from) {
        FType owner = findType(index, ownerSimple, from);
        return owner == null ? Found.missing() : field(owner, member);
    }

    static @Nullable FType findType(SourceIndex index, String name, FFile from) {
        FType exact = index.type(name, from);
        if (exact != null) {
            return exact;
        }
        String simple = Names.simple(name);
        int dot = name.indexOf('.');
        FType byImport =
                dot < 0
                        ? samePackageOrImport(index, simple, from)
                        : importedFirst(index, name, dot, from);
        if (byImport != null) {
            return byImport;
        }
        return SourceIndex.nearest(index.types(simple, from), from);
    }

    private static @Nullable FType samePackageOrImport(
            SourceIndex index, String simple, FFile from) {
        String imported = from.single.get(simple);
        if (imported != null) {
            FType t = index.type(imported, from);
            if (t != null) {
                return t;
            }
        }
        return from.pkg.isEmpty() ? null : index.type(from.pkg + "." + simple, from);
    }

    private static @Nullable FType importedFirst(
            SourceIndex index, String name, int dot, FFile from) {
        String imported = from.single.get(name.substring(0, dot));
        return imported == null ? null : index.type(imported + name.substring(dot), from);
    }

    private Found inScope(FType type, String name) {
        Set<FType> seen = new HashSet<>();
        for (FType t = type; t != null; t = t.outer) {
            Found f = hierarchy(t, name, seen);
            if (f.there()) {
                return f;
            }
        }
        return Found.missing();
    }

    private Found hierarchy(FType type, String name, Set<FType> seen) {
        if (!seen.add(type)) {
            return Found.missing();
        }
        Found own = own(type, name);
        if (own.there()) {
            return own;
        }
        for (String sup : type.supers) {
            FType t = findType(index, sup, type.file);
            if (t == null) {
                continue;
            }
            Found f = hierarchy(t, name, seen);
            if (f.there()) {
                return f;
            }
        }
        return Found.missing();
    }

    private Found own(FType type, String name) {
        Map<String, ArgExpr> map = defs.get(type);
        if (map == null || !map.containsKey(name)) {
            return type.member(name) == null ? Found.missing() : Found.unknown();
        }
        Map<String, Found> per = cache.computeIfAbsent(type, k -> new HashMap<>());
        if (per.containsKey(name)) {
            return per.get(name);
        }
        String key = type.fqn + "." + name;
        if (!active.add(key)) {
            return Found.unknown();
        }
        try {
            String value = evaluate(map.get(name), type, type.file, null);
            Found f = value == null ? Found.unknown() : new Found(true, value);
            per.put(name, f);
            return f;
        } finally {
            active.remove(key);
        }
    }

    private Found field(FType type, String member) {
        return hierarchy(type, member, new HashSet<>());
    }

    private @Nullable String evaluate(ArgExpr e, FType type, FFile file, @Nullable FMethod method) {
        if (e instanceof ArgExpr.Lit l) {
            return l.text();
        }
        if (e instanceof ArgExpr.Plus p) {
            String left = evaluate(p.left(), type, file, method);
            if (left == null) {
                return null;
            }
            String right = evaluate(p.right(), type, file, method);
            return right == null ? null : left + right;
        }
        if (e instanceof ArgExpr.Ref r) {
            return ref(r.id(), type, method);
        }
        if (e instanceof ArgExpr.Qual q) {
            Found f = qualified(type, q.ids());
            return f.there() ? f.value() : null;
        }
        return null;
    }

    private @Nullable String ref(String id, FType type, @Nullable FMethod method) {
        if (method == null) {
            return global(id, type);
        }
        Found local = local(method, id);
        return local.there() ? local.value() : global(id, type);
    }

    private @Nullable String global(String id, FType type) {
        Found f = simple(type, id);
        return f.there() ? f.value() : null;
    }
}
