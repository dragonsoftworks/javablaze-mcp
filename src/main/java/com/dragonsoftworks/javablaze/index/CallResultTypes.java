package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** What a call gives back: from the methods it can reach, else from library knowledge. */
final class CallResultTypes {

    private final WrittenTypes written;
    private final CallVariables variables;
    private final SiteResolver resolver;
    private final LibraryResultTypes library;
    private final LibraryMethods methods;
    private final TypeArguments arguments;
    private final Once<Site, List<T>> known;

    CallResultTypes(
            WrittenTypes written,
            CallVariables variables,
            LibraryResultTypes library,
            LibraryMethods methods,
            TypeArguments arguments,
            Once.Depth depth,
            SiteResolver resolver) {
        this.written = Objects.requireNonNull(written);
        this.variables = Objects.requireNonNull(variables);
        this.resolver = Objects.requireNonNull(resolver);
        this.library = Objects.requireNonNull(library);
        this.methods = Objects.requireNonNull(methods);
        this.arguments = Objects.requireNonNull(arguments);
        this.known = new Once<>(depth, List.of());
    }

    List<T> callResultType(Site site) {
        return known.of(site, this::read);
    }

    private List<T> read(Site site) {
        List<FMethod> candidates = resolver.resolve(site).candidates();
        Map<String, T> out = new LinkedHashMap<>();
        for (FMethod m : candidates) {
            if (m.ret == null) {
                continue;
            }
            for (T t : written.declared(m.ret, m.retArgs, m.ctx, variables.in(m, site))) {
                out.putIfAbsent(t.simple() + "@" + (t.decl() == null ? "" : t.decl().fqn), t);
            }
        }
        if (out.size() == 1) {
            return new ArrayList<>(out.values());
        }
        if (!out.isEmpty() || !candidates.isEmpty()) {
            return List.of();
        }
        List<T> handed = library.handedBack(site);
        if (!handed.isEmpty()) {
            return handed;
        }
        List<FMethod> called = methods.called(site);
        if (!called.isEmpty()) {
            return libraryResult(site);
        }
        List<T> copied = library.copied(site);
        return copied.isEmpty() ? library.fromClassLiteral(site) : copied;
    }

    /** What the library methods the call fits agree to give back. */
    private List<T> libraryResult(Site site) {
        List<FMethod> called = methods.called(site);
        if (called.isEmpty()) {
            return library.copied(site);
        }
        Set<List<T>> results = new HashSet<>();
        for (FMethod m : called) {
            results.add(written.declared(m.ret, m.retArgs, m.ctx, variables.in(m, site)));
        }
        List<T> only = results.size() == 1 ? results.iterator().next() : List.of();
        return WrittenTypes.allTypeVariables(only, site.ctx.file) ? List.of() : only;
    }

    /** What {@code new T<>(..)} builds, with the type arguments its own arguments tell. */
    List<T> built(Site site, List<T> bare) {
        T type = bare.size() == 1 ? bare.get(0) : null;
        if (type == null || !TypeArguments.lacksArguments(type)) {
            return bare;
        }
        List<FMethod> called =
                type.decl() == null ? methods.called(site) : resolver.resolve(site).candidates();
        Set<T> built = new HashSet<>();
        for (FMethod m : called) {
            built.add(arguments.self(type.type(), variables.in(m, site)));
        }
        return built.size() == 1 ? List.copyOf(built) : bare;
    }
}
