package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.rules.spring.SpringData;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Rows for fields a framework reads by name instead of calling them. */
record NamedUses(Lookup lookup) {

    static final String TAG = "by name";

    List<FMethod> users(List<Lookup.Member> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        Set<FMethod> out = new LinkedHashSet<>();
        for (SpringData.Query query :
                SpringData.queries(lookup.index.allTypes(), lookup::findTypes)) {
            if (query.steps().stream().anyMatch(s -> matches(s, targets))) {
                out.add(query.method());
            }
        }
        return Lookup.byPosition(List.copyOf(out), m -> m.owner.file.path, m -> m.line);
    }

    private static boolean matches(SpringData.Step step, List<Lookup.Member> targets) {
        return step.member() != null
                && targets.stream()
                        .anyMatch(t ->
                                t.owner() == step.owner()
                                        && t.member().name().equals(step.member().name()));
    }
}
