package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** What a call gives back: from the methods it can reach, else from library knowledge. */
final class CallResultTypes {

    private final WrittenTypes written;
    private final CallVariables variables;
    private final SiteResolver resolver;
    private final LibraryResultTypes library;

    CallResultTypes(
            WrittenTypes written,
            CallVariables variables,
            LibraryResultTypes library,
            SiteResolver resolver) {
        this.written = Objects.requireNonNull(written);
        this.variables = Objects.requireNonNull(variables);
        this.resolver = Objects.requireNonNull(resolver);
        this.library = Objects.requireNonNull(library);
    }

    List<T> callResultType(Site site) {
        Map<String, T> out = new LinkedHashMap<>();
        for (FMethod m : resolver.resolve(site).candidates()) {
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
        if (!out.isEmpty()) {
            return List.of();
        }
        List<T> handed = library.handedBack(site);
        return handed.isEmpty() ? library.jdkResultType(site) : handed;
    }
}
