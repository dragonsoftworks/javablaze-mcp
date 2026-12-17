package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Rule;

import java.util.ArrayList;
import java.util.List;

/** JAX-RS resources, in both the jakarta and the javax package. */
public final class Jaxrs {
    private static final List<String> PACKAGES = List.of("jakarta.ws.rs.", "javax.ws.rs.");
    private static final List<String> PATH_ARGS = List.of("value");

    public static final List<Rule> TABLE = table();

    private Jaxrs() {}

    private static List<String> fqns(String simple) {
        return PACKAGES.stream().map(p -> p + simple).toList();
    }

    private static List<Rule> table() {
        List<Rule> out = new ArrayList<>();
        for (String verb : List.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS")) {
            out.add(Rule.endpoint(fqns(verb), verb, null, null, ClientOwners.FQNS, true));
        }
        out.add(Rule.base(fqns("Path"), PATH_ARGS));
        out.add(Rule.subPath(fqns("Path"), PATH_ARGS, true));
        return List.copyOf(out);
    }
}
