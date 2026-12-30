package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.MapStruct;
import com.dragonsoftworks.javablaze.rules.MapStructCalls;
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
                SpringData.queries(lookup.index.allTypes().stream().map(lookup.typing::bean))) {
            if (query.steps().stream().anyMatch(s -> matches(s.owner(), s.member(), targets))) {
                out.add(query.method());
            }
        }
        for (FType type : lookup.index.allTypes()) {
            if (!MapStruct.mapper(type)) {
                continue;
            }
            for (MapStruct.Mapped mapped : MapStruct.methods(lookup.typing.bean(type))) {
                if (mapped.uses().stream().anyMatch(u -> matches(u.owner(), u.member(), targets))) {
                    out.add(mapped.method());
                }
            }
        }
        return Lookup.byPosition(List.copyOf(out), m -> m.owner.file.path, m -> m.line);
    }

    /** The mapper methods that call one of these methods as a MapStruct helper or callback. */
    List<FMethod> methodUsers(List<FMethod> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        Set<FMethod> out = new LinkedHashSet<>();
        for (FType type : lookup.index.allTypes()) {
            if (!MapStruct.mapper(type)) {
                continue;
            }
            for (MapStructCalls.Call call :
                    MapStructCalls.calls(lookup.typing.bean(type), lookup.typing)) {
                if (targets.stream().anyMatch(t -> t == call.callee())) {
                    out.add(call.caller());
                }
            }
        }
        return Lookup.byPosition(List.copyOf(out), m -> m.owner.file.path, m -> m.line);
    }

    private static boolean matches(FType owner, FMember member, List<Lookup.Member> targets) {
        return member != null
                && targets.stream()
                        .anyMatch(
                                t -> t.owner() == owner && t.member().name().equals(member.name()));
    }
}
