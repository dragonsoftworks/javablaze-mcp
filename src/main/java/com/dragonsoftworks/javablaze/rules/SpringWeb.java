package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Spring web mapping annotations. */
public final class SpringWeb {
    private static final String PKG = "org.springframework.web.bind.annotation.";
    private static final List<String> PATH_ARGS = List.of("value", "path");

    public static final List<Rule> TABLE = table();

    private SpringWeb() {}

    private static List<Rule> table() {
        List<Rule> out = new ArrayList<>();
        Map.of(
                        "GetMapping", "GET",
                        "PostMapping", "POST",
                        "PutMapping", "PUT",
                        "PatchMapping", "PATCH",
                        "DeleteMapping", "DELETE")
                .forEach((name, verb) ->
                        out.add(
                                Rule.endpoint(
                                        List.of(PKG + name),
                                        verb,
                                        null,
                                        PATH_ARGS,
                                        ClientOwners.FQNS,
                                        true)));
        List<String> mapping = List.of(PKG + "RequestMapping");
        out.add(Rule.endpoint(mapping, null, "method", PATH_ARGS, ClientOwners.FQNS, true));
        out.add(Rule.base(mapping, PATH_ARGS));
        return List.copyOf(out);
    }
}
