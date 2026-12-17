package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.model.Rule;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Every rule table; one annotation name belongs to exactly one table. */
public final class Rules {
    /** All tables; checked once at class load. */
    public static final List<List<Rule>> TABLES = checked(List.of(SpringWeb.TABLE, Jaxrs.TABLE));

    private Rules() {}

    /** The rules of every table, in table order. */
    public static List<Rule> all() {
        return TABLES.stream().flatMap(List::stream).toList();
    }

    /** Fails when one FQN is in two tables. */
    public static List<List<Rule>> checked(List<List<Rule>> tables) {
        Map<String, Integer> owner = new HashMap<>();
        for (int i = 0; i < tables.size(); i++) {
            for (String fqn : fqns(tables.get(i))) {
                Integer first = owner.putIfAbsent(fqn, i);
                if (first != null && first != i) {
                    throw new IllegalStateException(fqn + " is in two rule files");
                }
            }
        }
        return tables;
    }

    private static List<String> fqns(List<Rule> table) {
        List<String> out = new ArrayList<>();
        table.forEach(r -> out.addAll(r.fqns()));
        return out;
    }
}
